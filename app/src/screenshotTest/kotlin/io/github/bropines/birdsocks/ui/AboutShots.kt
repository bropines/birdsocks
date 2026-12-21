package io.github.bropines.birdsocks.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.android.tools.screenshot.PreviewTest

@PreviewTest
@Preview(name = "ja", widthDp = 340, locale = "ja", fontScale = 1.15f)
@Preview(name = "ru", widthDp = 340, locale = "ru", fontScale = 1.15f)
@Preview(name = "en", widthDp = 392, locale = "en")
@Composable
fun AboutCredits() = Showcase {
    Surface {
        Box(Modifier.padding(16.dp)) { Credits() }
    }
}
