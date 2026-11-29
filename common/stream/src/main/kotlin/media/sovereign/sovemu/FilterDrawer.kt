package media.sovereign.sovemu

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import media.sovereign.sovemu.core.DisplayFilter
import org.webrtc.GlShader
import org.webrtc.GlTextureFrameBuffer
import org.webrtc.GlUtil
import org.webrtc.Logging
import org.webrtc.RendererCommon

/**
 * Draws the game's picture through its system's display filter (SovEmu's
 * docs/DISPLAY_FILTERS.md): sharp pixels, smooth, scanlines, a CRT, a handheld's LCD or a
 * composite signal, with the reference shader every client draws (`assets/display-filters.glsl`,
 * a byte-for-byte copy of SovEmu's docs/display-filters.glsl).
 *
 * WebRTC's own drawer ([org.webrtc.GlRectDrawer]) samples bilinearly, which spreads every edge
 * over a whole console pixel: 7–14 screen pixels on a 1080p TV (measured on a Fire TV Stick for
 * SovEmu#263). The default, [DisplayFilter.SHARP], is "sharp bilinear": each console pixel a
 * solid block of the same width at any scale, blended only in the last screen pixel before an
 * edge.
 *
 * A hardware decoder's image (OES) or an RGB texture is filtered straight onto the screen, one
 * read of the texture for each read of the frame. A software decoder's Y, U and V planes would
 * cost three reads for each (CRT 9 a screen pixel, Composite 15), so they are first converted to
 * RGB once, at the frame's own size ([YuvToRgb]: 512×448 is 11% of a 1080p screen's pixels, a
 * third of a read each), and that texture filtered like any other.
 *
 * A program for each filter and kind of texture, compiled on the GL thread the first time it is
 * drawn and kept until [release], so a frame costs only its uniforms and nothing is allocated.
 * [filter] may change at any time, from any thread; the next frame is drawn with it.
 */
class FilterDrawer(
    /** The reference shader's source, read once, on the GL thread, when the first is compiled. */
    source: () -> String,
) : RendererCommon.GlDrawer {
    /** The filter the next frame is drawn with. */
    @Volatile var filter: DisplayFilter = DisplayFilter.DEFAULT

    /**
     * The size, in pixels, to draw the frame at, as though the view were that big, centred on
     * the view, whose edges then cut it: a preview shows the middle of the picture at the scale
     * the game is drawn at full screen, where a filter's scanlines and masks look as they will.
     * Zero for the view's own size.
     */
    @Volatile var drawnSize: Long = 0L

    /** [drawnSize] from a width and a height. */
    fun drawAt(width: Int, height: Int) {
        drawnSize = if (width > 0 && height > 0) (width.toLong() shl 32) or height.toLong() else 0L
    }

    /** The viewport a frame is drawn into: [drawnSize] centred on the view's, or the view's. */
    private val viewport = IntArray(4)

    private fun viewport(x: Int, y: Int, width: Int, height: Int): IntArray {
        val size = drawnSize
        val w = if (size == 0L) width else (size ushr 32).toInt()
        val h = if (size == 0L) height else (size and 0xFFFFFFFFL).toInt()
        viewport[0] = x + (width - w) / 2
        viewport[1] = y + (height - h) / 2
        viewport[2] = w
        viewport[3] = h
        return viewport
    }

    private val reference by lazy(LazyThreadSafetyMode.NONE, source)

    /**
     * A program and its uniforms' locations. A filter that does not use one (Smooth has no use
     * for `outputSize`) has it compiled out: its location is -1, which GL's `glUniform*` ignore,
     * where [GlShader.getUniformLocation] would throw.
     */
    private class Program(val shader: GlShader, private val id: Int) {
        fun at(name: String) = GLES20.glGetUniformLocation(id, name)
        val texMat = at("tex_mat")
        val sourceSize = at("sourceSize")
        val outputSize = at("outputSize")
    }

    /** Compiled so far, at `kind.ordinal * filters + filter.ordinal`. */
    private val programs = arrayOfNulls<Program>(Kind.entries.size * DisplayFilter.entries.size)

    /** Programs that would not compile here, as [programs]. */
    private val failed = BooleanArray(programs.size)

    private val yuv = YuvToRgb()

    /** One texture, for [drawOes] and [drawRgb], so a frame allocates nothing. */
    private val single = IntArray(1)

    override fun drawOes(
        oesTextureId: Int,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ) {
        val v = viewport(viewportX, viewportY, viewportWidth, viewportHeight)
        prepare(Kind.Oes, texMatrix, frameWidth, frameHeight, v[2], v[3])
        single[0] = oesTextureId
        draw(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, single, v[0], v[1], v[2], v[3])
    }

    override fun drawRgb(
        textureId: Int,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ) {
        val v = viewport(viewportX, viewportY, viewportWidth, viewportHeight)
        prepare(Kind.Rgb, texMatrix, frameWidth, frameHeight, v[2], v[3])
        single[0] = textureId
        draw(GLES20.GL_TEXTURE_2D, single, v[0], v[1], v[2], v[3])
    }

    /** Converted to RGB at the frame's size ([YuvToRgb]), then filtered as an RGB texture. */
    override fun drawYuv(
        yuvTextures: IntArray,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportX: Int,
        viewportY: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ) {
        val rgb = yuv.convert(yuvTextures, texMatrix, frameWidth, frameHeight)
        drawRgb(
            rgb,
            YuvToRgb.UPRIGHT,
            frameWidth,
            frameHeight,
            viewportX,
            viewportY,
            viewportWidth,
            viewportHeight,
        )
    }

    override fun release() {
        for (i in programs.indices) {
            programs[i]?.shader?.release()
            programs[i] = null
        }
        yuv.release()
    }

    private fun prepare(
        kind: Kind,
        texMatrix: FloatArray,
        frameWidth: Int,
        frameHeight: Int,
        viewportWidth: Int,
        viewportHeight: Int,
    ) {
        val program = program(kind, filter)
        val shader = program.shader
        shader.useProgram()
        shader.setVertexAttribArray("in_pos", 2, FULL_RECTANGLE)
        shader.setVertexAttribArray("in_tc", 2, FULL_RECTANGLE_TEXTURE)
        GLES20.glUniformMatrix4fv(program.texMat, 1, false, texMatrix, 0)
        GLES20.glUniform2f(program.sourceSize, frameWidth.toFloat(), frameHeight.toFloat())
        GLES20.glUniform2f(program.outputSize, viewportWidth.toFloat(), viewportHeight.toFloat())
    }

    /**
     * [filter]'s program for [kind], compiled the first time. One a GPU will not compile is
     * logged once and drawn as [DisplayFilter.DEFAULT] from then on (whose shader is the one
     * this drawer has always drawn), rather than leaving the game without a picture.
     */
    private fun program(kind: Kind, filter: DisplayFilter): Program {
        val at = kind.ordinal * DisplayFilter.entries.size + filter.ordinal
        programs[at]?.let { return it }
        if (filter != DisplayFilter.DEFAULT && !failed[at]) {
            try {
                return compile(kind, filter).also { programs[at] = it }
            } catch (e: RuntimeException) {
                failed[at] = true
                Logging.e(TAG, "$kind $filter did not compile; drawing ${DisplayFilter.DEFAULT}", e)
            }
        }
        return if (filter == DisplayFilter.DEFAULT) {
            compile(kind, filter).also { programs[at] = it }
        } else {
            program(kind, DisplayFilter.DEFAULT)
        }
    }

    private fun compile(kind: Kind, filter: DisplayFilter): Program {
        val shader = GlShader(FilterShaders.VERTEX, FilterShaders.fragment(kind, filter, reference))
        val program = Program(shader, useAndGetId(shader))
        GLES20.glUniform1i(program.at("tex"), 0)
        GlUtil.checkNoGLES2Error("FilterDrawer: $kind $filter")
        return program
    }

    private companion object {
        const val TAG = "FilterDrawer"
    }
}

/** A texture the filters read: an external image (a hardware decoder's) or an RGB texture. */
internal enum class Kind { Oes, Rgb }

/**
 * A software decoder's Y, U and V planes as one RGB texture of the frame's own size, upright
 * (its row 0 the frame's bottom, as GL's are), LINEAR and clamped to the edge, which the filters
 * then read as any RGB texture ([UPRIGHT] is its texture matrix). One pass of three reads a
 * frame pixel into a target made once and made again only when the frame's size changes.
 *
 * Each pixel of the target is one of luma's, so luma is read at its texels' centres, and chroma
 * as SharpDrawer read it, on its own sharp grid (its texels two of the target's pixels each way):
 * every luma pixel gets its own pair's colour, never a blend of two pairs, so Sharp pixels stay
 * solid in colour too. Converted as WebRTC's own drawer converts: BT.601, limited range.
 */
internal class YuvToRgb {
    private var shader: GlShader? = null
    private var texMat = -1
    private var chromaGrid = -1
    private var target: GlTextureFrameBuffer? = null

    /** The framebuffer bound before, given back after: a frame listener draws into its own. */
    private val bound = IntArray(1)

    /** The chroma grid last worked out, and what from. */
    private var chroma: TextureGrid? = null
    private var chromaScaleX = 1f
    private var chromaScaleY = 1f
    private val gridFrom = FloatArray(6)

    /** Converts the planes; returns the RGB texture, `frameWidth` × `frameHeight`. */
    fun convert(planes: IntArray, texMatrix: FloatArray, frameWidth: Int, frameHeight: Int): Int {
        val shader = shader ?: compile()
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, bound, 0)
        val target = target ?: GlTextureFrameBuffer(GLES20.GL_RGBA).also { target = it }
        // Allocates only when the size changes.
        target.setSize(frameWidth, frameHeight)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target.frameBufferId)
        shader.useProgram()
        shader.setVertexAttribArray("in_pos", 2, FULL_RECTANGLE)
        shader.setVertexAttribArray("in_tc", 2, FULL_RECTANGLE_TEXTURE)
        GLES20.glUniformMatrix4fv(texMat, 1, false, texMatrix, 0)
        val grid = chromaGrid(texMatrix, frameWidth, frameHeight)
        GLES20.glUniform4f(chromaGrid, grid.width, grid.height, chromaScaleX, chromaScaleY)
        for (unit in planes.indices) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, planes[unit])
        }
        GLES20.glViewport(0, 0, frameWidth, frameHeight)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        for (unit in planes.indices.reversed()) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, bound[0])
        return target.textureId
    }

    private fun chromaGrid(texMatrix: FloatArray, frameWidth: Int, frameHeight: Int): TextureGrid {
        val from = gridFrom
        val known = chroma
        if (known != null && from[0] == texMatrix[0] && from[1] == texMatrix[1] &&
            from[2] == texMatrix[4] && from[3] == texMatrix[5] &&
            from[4] == frameWidth.toFloat() && from[5] == frameHeight.toFloat()
        ) {
            return known
        }
        from[0] = texMatrix[0]
        from[1] = texMatrix[1]
        from[2] = texMatrix[4]
        from[3] = texMatrix[5]
        from[4] = frameWidth.toFloat()
        from[5] = frameHeight.toFloat()
        val luma = TextureGrid.of(texMatrix, frameWidth, frameHeight)
        val grid = luma.chroma()
        // The target's pixels are luma's, so a chroma texel covers this many of them.
        chromaScaleX = luma.width / grid.width
        chromaScaleY = luma.height / grid.height
        return grid.also { chroma = it }
    }

    private fun compile(): GlShader {
        val shader = GlShader(FilterShaders.VERTEX, FilterShaders.YUV_TO_RGB)
        val id = useAndGetId(shader)
        texMat = GLES20.glGetUniformLocation(id, "tex_mat")
        chromaGrid = GLES20.glGetUniformLocation(id, "chroma_grid")
        for ((unit, name) in listOf("y_tex", "u_tex", "v_tex").withIndex()) {
            GLES20.glUniform1i(GLES20.glGetUniformLocation(id, name), unit)
        }
        GlUtil.checkNoGLES2Error("FilterDrawer: Y, U and V to RGB")
        this.shader = shader
        return shader
    }

    fun release() {
        shader?.release()
        shader = null
        target?.release()
        target = null
        chroma = null
    }

    companion object {
        /**
         * The converted texture's matrix: none. Its row 0 is the frame's bottom, as the quad's
         * texture coordinates (and so `frame()`) expect of a texture that is not flipped.
         */
        val UPRIGHT = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)
    }
}

/** Puts [shader]'s program in use and returns its id, which [GlShader] keeps to itself. */
private fun useAndGetId(shader: GlShader): Int {
    shader.useProgram()
    val id = IntArray(1)
    GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, id, 0)
    return id[0]
}

private val FULL_RECTANGLE: FloatBuffer =
    GlUtil.createFloatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
private val FULL_RECTANGLE_TEXTURE: FloatBuffer =
    GlUtil.createFloatBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))

private fun draw(target: Int, textures: IntArray, x: Int, y: Int, width: Int, height: Int) {
    for (unit in textures.indices) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(target, textures[unit])
    }
    GLES20.glViewport(x, y, width, height)
    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    for (unit in textures.indices.reversed()) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(target, 0)
    }
}

/**
 * The drawer's programs, put together as the reference asks (display-filters.glsl's header): a
 * precision line, `#define FILTER n`, the `sourceSize` and `outputSize` uniforms and the `uv`
 * varying, then the texture's `frame()`, the reference as it is, and `main`.
 */
internal object FilterShaders {
    /**
     * `uv` is the frame's own space, (0,0) its top left. The quad's texture coordinates have
     * (0,0) at the bottom left of the view (GL's y points up), which WebRTC's texture matrix
     * maps into the texture; `frame()` turns `uv` back into those before the matrix.
     */
    const val VERTEX = """
attribute vec4 in_pos;
attribute vec4 in_tc;
varying vec2 uv;
void main() {
  gl_Position = in_pos;
  uv = vec2(in_tc.x, 1.0 - in_tc.y);
}
"""

    /**
     * Frame coordinates reach the hundreds of texels, beyond what `mediump` tells apart, so the
     * programs ask for `highp`, which every GPU these apps run on has in fragment shaders.
     */
    private const val PRECISION = """#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
"""

    private const val INPUTS = """uniform vec2 sourceSize;
uniform vec2 outputSize;
varying vec2 uv;
"""

    /**
     * A point of the frame in the texture: kept to the centres of the frame's edge pixels (a
     * hardware decoder pads its output, and a read past the frame would blend in the padding),
     * then through WebRTC's matrix, which crops, flips and turns.
     */
    private const val FRAME = """uniform mat4 tex_mat;
vec3 frame(vec2 p) {
  vec2 edge = 0.5 / sourceSize;
  p = clamp(p, edge, 1.0 - edge);
  return texture2D(tex, (tex_mat * vec4(p.x, 1.0 - p.y, 0.0, 1.0)).xy).rgb;
}
"""

    private const val MAIN = """
void main() {
  gl_FragColor = vec4(clamp(filtered(), 0.0, 1.0), 1.0);
}
"""

    /**
     * [YuvToRgb]'s pass: each fragment one luma texel's centre. `chroma_grid` is the chroma
     * planes' size in texels (xy) and the target's pixels each covers (zw); `sharp` is
     * SharpDrawer's, so chroma is read where it read it.
     */
    val YUV_TO_RGB = PRECISION + """varying vec2 uv;
uniform mat4 tex_mat;
uniform vec4 chroma_grid;
uniform sampler2D y_tex;
uniform sampler2D u_tex;
uniform sampler2D v_tex;
vec2 sharp(vec2 p, vec4 g) {
  vec2 texel = p * g.xy;
  vec2 base = floor(texel);
  vec2 d = texel - base - 0.5;
  vec2 scale = max(g.zw, 1.0);
  vec2 inside = 0.5 - 0.5 / scale;
  return (base + (d - clamp(d, -inside, inside)) * scale + 0.5) / g.xy;
}
void main() {
  vec2 t = (tex_mat * vec4(uv.x, 1.0 - uv.y, 0.0, 1.0)).xy;
  float y = texture2D(y_tex, t).r * 1.16438;
  vec2 c = sharp(t, chroma_grid);
  float u = texture2D(u_tex, c).r;
  float v = texture2D(v_tex, c).r;
  gl_FragColor = vec4(y + 1.59603 * v - 0.874202,
    y - 0.391762 * u - 0.812968 * v + 0.531668,
    y + 2.01723 * u - 1.08563, 1.0);
}
"""

    fun fragment(kind: Kind, filter: DisplayFilter, reference: String): String = buildString {
        // An extension directive comes before anything else.
        if (kind == Kind.Oes) append("#extension GL_OES_EGL_image_external : require\n")
        append(PRECISION)
        append("#define FILTER ").append(filter.ordinal).append('\n')
        append(INPUTS)
        when (kind) {
            Kind.Oes -> append("uniform samplerExternalOES tex;\n")
            Kind.Rgb -> append("uniform sampler2D tex;\n")
        }
        append(FRAME)
        append(reference)
        append(MAIN)
    }
}

/**
 * A texture's size in texels along its own x and y, worked out from the frame's size and
 * WebRTC's texture matrix.
 *
 * The frame is not always the whole texture: a hardware decoder's output is padded (to 16 rows,
 * say) and the matrix crops it, so the texture's size is the frame's divided by the share of the
 * texture the matrix spans. A matrix that turns the frame a quarter swaps which of the frame's
 * sides runs along the texture's x.
 */
data class TextureGrid(val width: Float, val height: Float) {
    /** The chroma planes of 4:2:0: half the size, rounded up. */
    fun chroma(): TextureGrid = TextureGrid(ceil(round(width) / 2), ceil(round(height) / 2))

    companion object {
        /** [texMatrix] is column-major, as WebRTC hands it to a drawer. */
        fun of(texMatrix: FloatArray, frameWidth: Int, frameHeight: Int): TextureGrid {
            // How far along the texture's x and y the frame's width (column 0) and height
            // (column 1) run.
            val wx = abs(texMatrix[0])
            val wy = abs(texMatrix[1])
            val hx = abs(texMatrix[4])
            val hy = abs(texMatrix[5])
            val turned = wy > wx
            val alongX = if (turned) frameHeight else frameWidth
            val alongY = if (turned) frameWidth else frameHeight
            val spanX = (if (turned) hx else wx).coerceAtLeast(1e-6f)
            val spanY = (if (turned) wy else hy).coerceAtLeast(1e-6f)
            return TextureGrid(alongX / spanX, alongY / spanY)
        }
    }
}
