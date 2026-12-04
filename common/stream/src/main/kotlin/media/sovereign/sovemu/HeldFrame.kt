package media.sovereign.sovemu

import android.graphics.Bitmap
import kotlin.math.roundToInt
import org.webrtc.JavaI420Buffer
import org.webrtc.VideoFrame

/**
 * A still of the game's picture, kept in memory as Y, U and V planes: what [StreamView.hold]
 * keeps while the game is paused, drawn again (by the stream, and by a [FilterPreview]) as any
 * frame a software decoder gives. Converted as [YuvToRgb] converts back (BT.601, limited range),
 * so the picture comes back as it went.
 */
internal object HeldFrame {
    /** A frame of [bitmap]'s pixels (ARGB, upright), cut to an even size, as the planes need. */
    fun of(bitmap: Bitmap): VideoFrame {
        val width = bitmap.width and 1.inv()
        val height = bitmap.height and 1.inv()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val buffer = JavaI420Buffer.allocate(width, height)
        fill(pixels, bitmap.width, width, height, buffer)
        return VideoFrame(buffer, 0, System.nanoTime())
    }

    /** Fills [out]'s planes from ARGB [pixels], `stride` to a row. */
    fun fill(pixels: IntArray, stride: Int, width: Int, height: Int, out: VideoFrame.I420Buffer) {
        val y = out.dataY
        val u = out.dataU
        val v = out.dataV
        for (row in 0 until height) {
            for (col in 0 until width) {
                val p = pixels[row * stride + col]
                val luma = luma((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
                y.put(row * out.strideY + col, luma.toByte())
            }
        }
        // Each chroma sample the mean of its two by two pixels.
        for (row in 0 until height / 2) {
            for (col in 0 until width / 2) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val p = pixels[(row * 2 + dy) * stride + col * 2 + dx]
                        r += (p shr 16) and 0xFF
                        g += (p shr 8) and 0xFF
                        b += p and 0xFF
                    }
                }
                // Two ints, not a Pair: boxed, it was one allocation per 2x2 block.
                val fr = r / 4f
                val fg = g / 4f
                val fb = b / 4f
                u.put(row * out.strideU + col, chromaU(fr, fg, fb).toByte())
                v.put(row * out.strideV + col, chromaV(fr, fg, fb).toByte())
            }
        }
    }

    /** BT.601, limited range: 16 (black) to 235 (white). */
    fun luma(r: Int, g: Int, b: Int): Int =
        (16 + 0.257f * r + 0.504f * g + 0.098f * b).roundToInt().coerceIn(0, 255)

    /** BT.601, limited range: 16 to 240, 128 for grey. */
    fun chroma(r: Float, g: Float, b: Float): Pair<Int, Int> =
        Pair(chromaU(r, g, b), chromaV(r, g, b))

    fun chromaU(r: Float, g: Float, b: Float): Int =
        (128 - 0.148f * r - 0.291f * g + 0.439f * b).roundToInt().coerceIn(0, 255)

    fun chromaV(r: Float, g: Float, b: Float): Int =
        (128 + 0.439f * r - 0.368f * g - 0.071f * b).roundToInt().coerceIn(0, 255)
}
