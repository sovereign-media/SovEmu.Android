package media.sovereign.sovemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import media.sovereign.sovemu.core.ConnectionResult
import media.sovereign.sovemu.core.ConnectionTestText
import media.sovereign.sovemu.core.Protocol
import media.sovereign.sovemu.core.TestReport
import media.sovereign.sovemu.core.reportRows

// What both surfaces' connection test screens show between the title and the button (SovEmu#395),
// as SovEmu.Web's components/ConnectionTest.tsx: the hint before a run, how a run is getting on,
// then the server's verdict and the result's rows, or why it did not finish. Read, never focused.

/** The connection test's content for [state]. */
@Composable
fun ConnectionTestContent(state: ConnectionTestState, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val progress = state.progress
        when {
            state.running && progress != null -> Text(
                if (progress.measuring) {
                    ConnectionTestText.measuring(progress.link?.estimateKbps ?: 0)
                } else {
                    ConnectionTestText.CONNECTING
                },
                color = Sov.Slate300,
                style = SovType.Body,
            )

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

/** The width of a result row's label: "TURN server", the longest, with room. */
private val ROW_LABEL = 120.dp
