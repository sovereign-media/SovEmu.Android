package media.sovereign.sovemu.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import media.sovereign.sovemu.core.ConnectionResult
import media.sovereign.sovemu.core.ConnectionTestText
import media.sovereign.sovemu.core.Protocol
import media.sovereign.sovemu.core.TestProgress
import media.sovereign.sovemu.core.TestReport
import media.sovereign.sovemu.core.reportRows

// What both surfaces' connection test screens show between the title and the button (SovEmu#395),
// as SovEmu.Web's components/ConnectionTest.tsx: the hint before a run, how a run is getting on
// (with a bar that fills as it goes), then the server's verdict and the result's rows, or why it
// did not finish. Read, never focused.

/** The connection test's content for [state]. */
@Composable
fun ConnectionTestContent(state: ConnectionTestState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val progress = state.progress
        when {
            state.running && progress != null -> Running(progress)

            state.result is ConnectionResult.Ok -> Report(state.result.report)

            state.result is ConnectionResult.Failed -> Line(
                Lucide.CircleAlert,
                Sov.Amber500,
                state.result.reason,
            )

            else -> Text(ConnectionTestText.HINT, color = Sov.Slate400, style = SovType.Body)
        }
    }
}

/** How a run is getting on: the phase, with the estimate so far, over a bar that fills as it goes. */
@Composable
private fun Running(progress: TestProgress) {
    Text(
        if (progress.measuring) {
            ConnectionTestText.measuring(progress.link?.estimateKbps ?: 0)
        } else {
            ConnectionTestText.CONNECTING
        },
        color = Sov.Slate300,
        style = SovType.Body,
    )
    // Reports come five times a second: eased between them, so the bar moves smoothly.
    val fraction by animateFloatAsState(progress.fraction, tween(BAR_EASE_MS), label = "test")
    LinearProgressIndicator(
        progress = { fraction },
        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
        color = Sov.Accent,
        trackColor = Sov.Edge,
        drawStopIndicator = {},
    )
}

@Composable
private fun Report(report: TestReport) {
    report.verdict?.let { Verdict(it) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((label, value) in reportRows(report)) {
            Row {
                Text(label, Modifier.width(ROW_LABEL), color = Sov.Slate400, style = SovType.Body)
                Text(value, color = Color.White, style = SovType.Body)
            }
        }
    }
}

/** The server's sentence, as it words it; its level picks the icon, and an unknown one [Info]. */
@Composable
private fun Verdict(verdict: Protocol.TestResult) {
    val (icon, tint) = when (verdict.level) {
        "good" -> Lucide.CircleCheck to Sov.Emerald400
        "limited" -> Lucide.CircleAlert to Sov.Amber500
        "slow" -> Lucide.WifiAlert to Sov.Red400
        else -> Lucide.Info to Sov.Slate400
    }
    Line(
        icon,
        tint,
        verdict.line,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Sov.FocusFill)
            .padding(12.dp),
    )
}

@Composable
private fun Line(icon: ImageVector, tint: Color, text: String, modifier: Modifier = Modifier) {
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        LucideIcon(icon, tint = tint, size = 20.dp)
        Text(text, color = Color.White, style = SovType.Body)
    }
}

/** How long the bar eases to each new report (they come every 200 ms). */
private const val BAR_EASE_MS = 250

/** The width of a result row's label: "TURN server", the longest, with room. */
private val ROW_LABEL = 120.dp
