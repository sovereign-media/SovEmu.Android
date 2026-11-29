package media.sovereign.sovemu

import android.opengl.GLES11Ext
import android.opengl.GLES20
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import media.sovereign.sovemu.core.DisplayFilter
import org.webrtc.GlShader
import org.webrtc.GlUtil
import org.webrtc.Logging
import org.webrtc.RendererCommon

/**
 * Draws the game's picture through its system's display filter (SovEmu's
 * docs/DISPLAY_FILTERS.md): sharp pixels, smooth, scanlines, a CRT, a handheld's LCD or a
 * composite signal, each one pass straight from the decoded frame, with the reference shader
 * every client draws (`assets/display-filters.glsl`, a byte-for-byte copy of SovEmu's
 * docs/display-filters.glsl).
 *
 * WebRTC's own drawer ([org.webrtc.GlRectDrawer]) samples bilinearly, which spreads every edge
 * over a whole console pixel: 7–14 screen pixels on a 1080p TV (measured on a Fire TV Stick for
 * SovEmu#263). The default, [DisplayFilter.SHARP], is "sharp bilinear": each console pixel a
 * solid block of the same width at any scale, blended only in the last screen pixel before an
 * edge.
 *
 * A program for each decoder output ([Kind]) and filter, compiled on the GL thread the first
 * time it is drawn and kept until [release], so a frame costs only its uniforms: no render
 * target, no copy of the frame, nothing allocated. [filter] may change at any time, from any
 * thread; the next frame is drawn with it.
 */
class FilterDrawer(
    /** The reference shader's source, read once, on the GL thread, when the first is compiled. */
    source: () -> String,
) : RendererCommon.GlDrawer {
    /** The filter the next frame is drawn with. */
    @Volatile var filter: DisplayFilter = DisplayFilter.DEFAULT

    private val reference by lazy(LazyThreadSafetyMode.NONE, source)

    /**
     * A program and its uniforms' locations. A filter that does not use one (Smooth has no use
     * for `outputSize`) has it compiled out: its location is -1, which GL's `glUniform*` ignore,
     * where [GlShader.getUniformLocation] would throw.
     */
    private class Program(val shader: GlShader, private val id: Int) {
        private fun at(name: String) = GLES20.glGetUniformLocation(id, name)
        val texMat = at("tex_mat")
        val sourceSize = at("sourceSize")
        val outputSize = at("outputSize")
        val texSize = at("tex_size")
        val chromaSize = at("chroma_size")
    }

    /** Compiled so far, at `kind.ordinal * filters + filter.ordinal`. */
    private val programs = arrayOfNulls<Program>(Kind.entries.size * DisplayFilter.entries.size)

    private val current = IntArray(1)

    /** Programs that would not compile here, as [programs]. */
    private val failed = BooleanArray(programs.size)

    /** One texture, for [drawOes] and [drawRgb], so a frame allocates nothing. */
    private val single = IntArray(1)

    /**
     * The luma texture's grid last worked out (a software decoder's planes), and what from: the
     * same for every frame until the stream's size changes.
     */
    private var grid: TextureGrid? = null
    private var chroma: TextureGrid? = null
    private val gridFrom = FloatArray(6)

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
        prepare(Kind.Oes, texMatrix, frameWidth, frameHeight, viewportWidth, viewportHeight)
        single[0] = oesTextureId
        draw(
            GLES11Ext.GL_TEXTURE_EXTERNAL_OES,
            single,
            viewportX,
            viewportY,
            viewportWidth,
            viewportHeight,
        )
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
        prepare(Kind.Rgb, texMatrix, frameWidth, frameHeight, viewportWidth, viewportHeight)
        single[0] = textureId
        draw(GLES20.GL_TEXTURE_2D, single, viewportX, viewportY, viewportWidth, viewportHeight)
    }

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
        prepare(Kind.Yuv, texMatrix, frameWidth, frameHeight, viewportWidth, viewportHeight)
        draw(GLES20.GL_TEXTURE_2D, yuvTextures, viewportX, viewportY, viewportWidth, viewportHeight)
    }

    override fun release() {
        for (i in programs.indices) {
            programs[i]?.shader?.release()
            programs[i] = null
        }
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
        if (kind == Kind.Yuv) {
            val luma = grid(texMatrix, frameWidth, frameHeight)
            val chroma = chroma ?: luma.chroma().also { chroma = it }
            GLES20.glUniform2f(program.texSize, luma.width, luma.height)
            GLES20.glUniform2f(program.chromaSize, chroma.width, chroma.height)
        }
    }

    private fun grid(texMatrix: FloatArray, frameWidth: Int, frameHeight: Int): TextureGrid {
        val from = gridFrom
        val known = grid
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
        chroma = null
        return TextureGrid.of(texMatrix, frameWidth, frameHeight).also { grid = it }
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
        shader.useProgram()
        // GlShader keeps its program's id to itself; it is the one in use now.
        GLES20.glGetIntegerv(GLES20.GL_CURRENT_PROGRAM, current, 0)
        val program = Program(shader, current[0])
        val samplers = if (kind == Kind.Yuv) listOf("y_tex", "u_tex", "v_tex") else listOf("tex")
        for ((unit, name) in samplers.withIndex()) {
            GLES20.glUniform1i(GLES20.glGetUniformLocation(current[0], name), unit)
        }
        GlUtil.checkNoGLES2Error("FilterDrawer: $kind $filter")
        return program
    }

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

    private companion object {
        const val TAG = "FilterDrawer"
        val FULL_RECTANGLE: FloatBuffer =
            GlUtil.createFloatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        val FULL_RECTANGLE_TEXTURE: FloatBuffer =
            GlUtil.createFloatBuffer(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
    }
}

/** What a decoder hands the drawer: an external image, an RGB texture, or Y, U and V planes. */
internal enum class Kind { Oes, Rgb, Yuv }

/**
 * The drawer's programs, put together as the reference asks (display-filters.glsl's header): a
 * precision line, `#define FILTER n`, the `sourceSize` and `outputSize` uniforms and the `uv`
 * varying, then this decoder output's `frame()`, the reference as it is, and `main`.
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
    private const val TO_TEXTURE = """uniform mat4 tex_mat;
vec2 frameToTexture(vec2 p) {
  vec2 edge = 0.5 / sourceSize;
  p = clamp(p, edge, 1.0 - edge);
  return (tex_mat * vec4(p.x, 1.0 - p.y, 0.0, 1.0)).xy;
}
"""

    private const val ONE_TEXTURE = """vec3 frame(vec2 p) {
  return texture2D(tex, frameToTexture(p)).rgb;
}
"""

    /**
     * Y, U and V, converted as WebRTC's own drawer converts (BT.601, limited range). Chroma is a
     * quarter of the frame (each sample two luma pixels each way), so it is read where it reads
     * as an RGB frame would: each luma pixel's centre gets its own pair's chroma, and between two
     * pairs it blends over one luma pixel. Sharp pixels then stay solid in colour too (read
     * where luma is, each colour would blend into its neighbour's).
     */
    private const val YUV = """uniform sampler2D y_tex;
uniform sampler2D u_tex;
uniform sampler2D v_tex;
uniform vec2 tex_size;
uniform vec2 chroma_size;
vec3 frame(vec2 p) {
  vec2 t = frameToTexture(p);
  vec2 m = (t * tex_size - 0.5) * 0.5;
  vec2 c = (floor(m) + 0.5 + clamp(2.0 * fract(m) - 1.0, 0.0, 1.0)) / chroma_size;
  float y = texture2D(y_tex, t).r * 1.16438;
  float u = texture2D(u_tex, c).r;
  float v = texture2D(v_tex, c).r;
  return vec3(y + 1.59603 * v - 0.874202,
    y - 0.391762 * u - 0.812968 * v + 0.531668,
    y + 2.01723 * u - 1.08563);
}
"""

    private const val MAIN = """
void main() {
  gl_FragColor = vec4(clamp(filtered(), 0.0, 1.0), 1.0);
}
"""

    fun fragment(kind: Kind, filter: DisplayFilter, reference: String): String = buildString {
        // An extension directive comes before anything else.
        if (kind == Kind.Oes) append("#extension GL_OES_EGL_image_external : require\n")
        append(PRECISION)
        append("#define FILTER ").append(filter.ordinal).append('\n')
        append(INPUTS)
        append(TO_TEXTURE)
        when (kind) {
            Kind.Oes -> append("uniform samplerExternalOES tex;\n").append(ONE_TEXTURE)
            Kind.Rgb -> append("uniform sampler2D tex;\n").append(ONE_TEXTURE)
            Kind.Yuv -> append(YUV)
        }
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
