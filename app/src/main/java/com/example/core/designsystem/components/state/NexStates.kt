package com.example.core.designsystem.components.state

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexPrimaryButton

@Composable
fun NexLoadingState(
  message: String = "Memuat data karyawan...",
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth().padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    CircularProgressIndicator(color = NexColors.Primary, strokeWidth = 3.dp)
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = NexColors.TextSecondary,
      textAlign = TextAlign.Center,
    )
  }
}

@Composable
fun NexEmptyState(
  title: String,
  message: String,
  modifier: Modifier = Modifier,
  icon: ImageVector = Icons.Rounded.Inbox,
  actionText: String? = null,
  onAction: (() -> Unit)? = null,
) {
  Column(
    modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Box(
      modifier = Modifier.size(56.dp).clip(CircleShape).background(NexColors.PrimaryContainer),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = NexColors.Primary,
        modifier = Modifier.size(28.dp),
      )
    }
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
      textAlign = TextAlign.Center,
    )
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = NexColors.TextMuted,
      textAlign = TextAlign.Center,
    )
    if (actionText != null && onAction != null) {
      Spacer(modifier = Modifier.height(6.dp))
      NexPrimaryButton(text = actionText, onClick = onAction)
    }
  }
}

@Composable
fun NexErrorState(
  title: String = "Gagal memuat data",
  message: String,
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Box(
      modifier = Modifier.size(56.dp).clip(CircleShape).background(NexColors.ErrorContainer),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.ErrorOutline,
        contentDescription = null,
        tint = NexColors.Error,
        modifier = Modifier.size(28.dp),
      )
    }
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
      textAlign = TextAlign.Center,
    )
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = NexColors.TextMuted,
      textAlign = TextAlign.Center,
    )
    Spacer(modifier = Modifier.height(6.dp))
    NexPrimaryButton(text = "Coba Lagi", onClick = onRetry)
  }
}

@Composable
fun NexSuccessState(
  title: String,
  message: String,
  modifier: Modifier = Modifier,
  actionText: String? = null,
  onAction: (() -> Unit)? = null,
) {
  Column(
    modifier = modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 36.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Box(
      modifier = Modifier.size(56.dp).clip(CircleShape).background(NexColors.SuccessContainer),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = Icons.Rounded.CheckCircleOutline,
        contentDescription = null,
        tint = NexColors.Success,
        modifier = Modifier.size(28.dp),
      )
    }
    Text(
      text = title,
      style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
      textAlign = TextAlign.Center,
    )
    Text(
      text = message,
      style = MaterialTheme.typography.bodyMedium,
      color = NexColors.TextMuted,
      textAlign = TextAlign.Center,
    )
    if (actionText != null && onAction != null) {
      Spacer(modifier = Modifier.height(6.dp))
      NexPrimaryButton(text = actionText, onClick = onAction)
    }
  }
}
