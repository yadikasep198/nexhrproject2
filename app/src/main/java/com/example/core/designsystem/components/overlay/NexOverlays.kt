package com.example.core.designsystem.components.overlay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.shape.NexRadius

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NexBottomSheet(
  onDismissRequest: () -> Unit,
  modifier: Modifier = Modifier,
  sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
  content: @Composable ColumnScope.() -> Unit,
) {
  ModalBottomSheet(
    onDismissRequest = onDismissRequest,
    sheetState = sheetState,
    containerColor = NexColors.Surface,
    shape = RoundedCornerShape(topStart = NexRadius.ExtraLarge, topEnd = NexRadius.ExtraLarge),
    dragHandle = {
      Box(
        modifier =
          Modifier.padding(top = 12.dp, bottom = 6.dp)
            .width(38.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(NexRadius.Pill))
            .background(NexColors.BorderStrong)
      )
    },
    modifier = modifier,
    content = content,
  )
}

@Composable
fun NexDialog(
  title: String,
  onDismissRequest: () -> Unit,
  content: @Composable ColumnScope.() -> Unit,
  confirmButton: @Composable () -> Unit,
  dismissButton: @Composable (() -> Unit)? = null,
) {
  AlertDialog(
    onDismissRequest = onDismissRequest,
    containerColor = NexColors.Surface,
    shape = RoundedCornerShape(NexRadius.Large),
    title = { Text(title, style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary) },
    text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content) },
    confirmButton = confirmButton,
    dismissButton = dismissButton,
  )
}

@Composable
fun NexConfirmationDialog(
  title: String,
  message: String,
  confirmText: String,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  cancelText: String = "Batal",
  isDestructive: Boolean = false,
) {
  NexDialog(
    title = title,
    onDismissRequest = onDismiss,
    content = {
      Text(message, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
    },
    confirmButton = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexSecondaryButton(
          text = cancelText,
          onClick = onDismiss,
          modifier = Modifier.weight(1f),
        )
        NexPrimaryButton(
          text = confirmText,
          onClick = onConfirm,
          containerColor = if (isDestructive) NexColors.Error else NexColors.Primary,
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(1.2f),
        )
      }
    },
  )
}

@Composable
fun NexSnackbar(data: SnackbarData, modifier: Modifier = Modifier) {
  Snackbar(
    snackbarData = data,
    modifier = modifier,
    containerColor = NexColors.NavyPreview,
    contentColor = NexColors.OnPrimary,
    actionColor = NexColors.TealGlow,
    shape = RoundedCornerShape(14.dp),
  )
}
