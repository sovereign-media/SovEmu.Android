package media.sovereign.sovemu.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import media.sovereign.sovemu.core.LatencyHistory
import media.sovereign.sovemu.core.StatsColumnText
import media.sovereign.sovemu.core.statsColumns

// The stats overlay: the stream's readings, and the latency graph, drawn over the game.

internal const val STATS_TAG = "SovEmu.Stats"

/** The colour of each graphed value's line, by its row's label: the graph's key. */
private val GRAPH_KEY = mapOf(
    "Measured button→frame" to Sov.Accent,
    "Estimated button→pixel" to Sov.Slate400,
    "Audio delay" to Sov.Amber200,
)

/** The stats panel's rows: 10 sp monospace on a 12 sp line, with no extra padding around it. */
private val STATS_TEXT = TextStyle(
    fontSize = 10.sp,
    lineHeight = 12.sp,
    fontFamily = FontFamily.Monospace,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** Where stats are turned on, and on the overlay: they cost a little every second. */
internal const val STATS_WARNING = "Showing stats can affect game performance."

/**
 * Latency and stream health over the game, as the web client's: a panel in the top-left corner,
 * its rows in two columns (the first filled top to bottom, then the second) above a graph of the
 * last minute's latency. It never takes focus, so the game keeps its controllers. Nothing while
 * [rows] is null (the overlay is off, or has no sample yet).
 *
 * It refreshes once a second over a game, so a refresh is kept cheap: [rows] is read here, not
 * by the player, so only this recomposes; each column's labels and values are one text each
 * ([statsColumns]), so a refresh lays out one text per column, and the labels' text is
 * unchanged; the panel is as wide as its columns and the warning, measured once each (no
 * intrinsic pass), the graph given that width; and the panel is a layer of its own, so its
 * redraw touches nothing else.
 */
@Composable
internal fun StatsOverlay(
    rows: () -> List<Pair<String, String>>?,
    history: LatencyHistory,
    /** Samples so far: read only by the graph's draw, which it redraws on each. */
    samples: () -> Int,
    modifier: Modifier = Modifier,
) {
    val now = rows() ?: return
    val columns = remember(now) { statsColumns(now) }
    Layout(
        content = {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                for (column in columns) StatsColumn(column)
            }
            LatencyGraph(
                history,
                samples,
                Modifier.padding(top = 6.dp).fillMaxWidth().height(48.dp),
            )
            Text(
                STATS_WARNING,
                Modifier.padding(top = 3.dp),
                color = Sov.Slate400,
                fontSize = 9.sp,
                lineHeight = 11.sp,
            )
        },
        modifier = modifier
            .graphicsLayer()
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.7f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val table = measurables[0].measure(loose)
        val warning = measurables[2].measure(loose)
        val width = maxOf(table.width, warning.width)
        val graph = measurables[1].measure(
            Constraints.fixedWidth(width).copy(maxHeight = loose.maxHeight),
        )
        layout(width, table.height + graph.height + warning.height) {
            table.place(0, 0)
            graph.place(0, table.height)
            warning.place(0, table.height + graph.height)
        }
    }
}

/**
 * One column of label and value lines: labels muted on the left, values right-aligned, each one
 * text; the graph's key (a jewel in its line's colour) between them, on the lines it marks.
 */
@Composable
private fun StatsColumn(column: StatsColumnText, modifier: Modifier = Modifier) {
    // Small and tight: the panel sits over the game, so it should cover as little as it can.
    val keys = remember(column.lines) { column.lines.map { GRAPH_KEY[it] } }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(column.labels, color = Sov.Slate400, style = STATS_TEXT)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (keys.any { it != null }) GraphKey(keys)
            Text(
                column.values,
                color = Color.White,
                style = STATS_TEXT,
                textAlign = TextAlign.End,
            )
        }
    }
}

/** The graph's key: a jewel on each line that has a colour, one [STATS_TEXT] line apiece. */
@Composable
private fun GraphKey(keys: List<Color?>) {
    val height = with(LocalDensity.current) { (STATS_TEXT.lineHeight * keys.size).toDp() }
    Canvas(Modifier.size(6.dp, height)) {
        val line = size.height / keys.size
        val radius = size.width / 2
        keys.forEachIndexed { i, colour ->
            if (colour != null) drawCircle(colour, radius, Offset(radius, line * (i + 0.5f)))
        }
    }
}

/**
 * Text laid out for drawing, kept by its text and style: the graph's marks and latest value
 * change seldom, and only a changed one is measured again.
 */
private class TextCache(private val measurer: TextMeasurer) {
    private val kept = HashMap<Pair<String, TextStyle>, TextLayoutResult>()

    fun measure(text: String, style: TextStyle): TextLayoutResult {
        val key = text to style
        kept[key]?.let { return it }
        // A minute of changing values at most: forgotten now and then rather than kept growing.
        if (kept.size >= MAX) kept.clear()
        return measurer.measure(text, style).also { kept[key] = it }
    }

    private companion object {
        const val MAX = 64
    }
}

/**
 * The last minute of "Measured button→frame" (solid, accent), "Estimated button→pixel" (thin,
 * muted) from 0 to [LatencyHistory.scaleMaxMs], and "Audio delay" (thin, amber) from 0 to its own
 * [LatencyHistory.audioScaleMaxMs], with the two scales' marks on the gridlines and the latest
 * measurement at the right. Each line's colour is the jewel beside its
 * value in the rows above ([GRAPH_KEY]). Everything is read while drawing, so a new sample only
 * redraws.
 */
@Composable
private fun LatencyGraph(
    history: LatencyHistory,
    samples: () -> Int,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val texts = remember(measurer) { TextCache(measurer) }
    val label = remember {
        TextStyle(color = Sov.Slate500, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }
    val audioLabel = remember {
        TextStyle(color = Sov.Amber200, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
    }
    val latest = remember {
        TextStyle(
            color = Sov.Accent,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
        )
    }
    val measuredPath = remember { Path() }
    val estimatedPath = remember { Path() }
    val audioPath = remember { Path() }
    Canvas(modifier) {
        samples()
        val top = history.scaleMaxMs()
        val latestText = history.latestMeasured?.let {
            texts.measure("${it.roundToInt()} ms", latest)
        }
        val right = size.width - (latestText?.size?.width ?: 0) - 4.dp.toPx()
        fun y(ms: Double) = (size.height * (1 - ms / top)).toFloat()
        // The audio's delay has a scale of its own (it runs several times the button's): its
        // marks sit beside the button scale's on the same two gridlines, in the audio's colour.
        val audioTop = history.audioScaleMaxMs()
        for (share in doubleArrayOf(1.0, 0.5)) {
            val ms = top * share
            drawLine(Sov.Edge, Offset(0f, y(ms)), Offset(right, y(ms)), strokeWidth = 1f)
            val mark = texts.measure("${ms.roundToInt()}", label)
            drawText(mark, topLeft = Offset(0f, y(ms)))
            audioTop?.let {
                val audioMark = texts.measure("${(it * share).roundToInt()}", audioLabel)
                drawText(audioMark, topLeft = Offset(mark.size.width + 4.dp.toPx(), y(ms)))
            }
        }
        val step = right / (history.capacity - 1)
        // Newest at the right edge; a minute's worth fills the width.
        val first = history.capacity - history.size
        fun Path.trace(value: (Int) -> Double) {
            reset()
            var pen = false
            for (i in 0 until history.size) {
                val v = value(i)
                if (v.isNaN()) {
                    pen = false
                    continue
                }
                val x = (first + i) * step
                if (pen) lineTo(x, y(v)) else moveTo(x, y(v))
                pen = true
            }
        }
        if (audioTop != null) {
            // Traced on the audio's scale, then drawn like the others.
            audioPath.trace { i -> history.audio(i) * top / audioTop }
            drawPath(audioPath, Sov.Amber200, style = Stroke(width = 1.dp.toPx()))
        }
        estimatedPath.trace(history::estimated)
        drawPath(estimatedPath, Sov.Slate400, style = Stroke(width = 1.dp.toPx()))
        measuredPath.trace(history::measured)
        drawPath(measuredPath, Sov.Accent, style = Stroke(width = 2.dp.toPx()))
        latestText?.let {
            val v = history.latestMeasured ?: 0.0
            val at = (y(v) - it.size.height / 2).coerceIn(0f, size.height - it.size.height)
            drawText(it, topLeft = Offset(size.width - it.size.width, at))
        }
    }
}
