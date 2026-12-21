package io.github.bropines.birdsocks.ui

import android.content.res.Configuration
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import io.github.bropines.birdsocks.core.ExitDecision
import io.github.bropines.birdsocks.core.ExitDecisionReason
import io.github.bropines.birdsocks.ui.settings.ExitDecisionSheet

private val demoDecisions = ExitDecisionReason.entries.mapIndexed { index, reason ->
    ExitDecision(1_750_000_000_000L - index * 120_000L, reason)
}

@PreviewTest
@Preview(name = "ru", device = "spec:width=360dp,height=780dp,dpi=420", locale = "ru", fontScale = 1.2f)
@Preview(name = "tv", device = "spec:width=960dp,height=540dp,dpi=240", locale = "en", uiMode = Configuration.UI_MODE_TYPE_TELEVISION)
@Composable
fun ExitHistory() = Showcase {
    Surface { ExitDecisionSheet(demoDecisions, close = {}, clear = {}) }
}

@PreviewTest
@Preview(name = "empty", device = "spec:width=360dp,height=780dp,dpi=420", locale = "en")
@Composable
fun EmptyExitHistory() = Showcase(light = true) {
    Surface { ExitDecisionSheet(emptyList(), close = {}, clear = {}) }
}
