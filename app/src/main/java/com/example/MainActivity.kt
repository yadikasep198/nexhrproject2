package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.designsystem.theme.NexLayoutSpec
import com.example.core.designsystem.theme.NexWindowTier
import com.example.core.navigation.NexAppRoot

class MainActivity : ComponentActivity() {
  private var deepLinkUriState by mutableStateOf<String?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    deepLinkUriState = intent?.dataString
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
      navigationBarStyle = SystemBarStyle.light(Color.WHITE, Color.WHITE),
    )
    setContent {
      BoxWithConstraints {
        val tier =
          when {
            maxWidth >= 840.dp -> NexWindowTier.EXPANDED
            maxWidth >= 600.dp -> NexWindowTier.MEDIUM
            else -> NexWindowTier.COMPACT
          }
        val spec =
          NexLayoutSpec(
            tier = tier,
            horizontalPadding = if (tier == NexWindowTier.COMPACT) 16.dp else 24.dp,
            maxContentWidth =
              if (tier == NexWindowTier.EXPANDED) NexDimensions.MaxContentWidthTablet else maxWidth,
          )
        NexHRTheme(darkTheme = false, layoutSpec = spec) {
          NexAppRoot(initialDeepLinkUri = deepLinkUriState)
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    deepLinkUriState = intent.dataString
  }
}
