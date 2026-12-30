package com.example.core.designsystem.components.input

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.dimension.NexDimensions

@Composable
fun NexTextField(
  value: String,
  onValueChange: (String) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  placeholder: String = "",
  singleLine: Boolean = true,
  maxLines: Int = if (singleLine) 1 else 4,
  leadingIcon: ImageVector? = null,
  trailingIcon: @Composable (() -> Unit)? = null,
  enabled: Boolean = true,
  readOnly: Boolean = false,
  isError: Boolean = false,
  supportingText: String? = null,
  onClick: (() -> Unit)? = null,
) {
  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    if (label.isNotBlank()) {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        color = if (enabled) NexColors.TextPrimary else NexColors.TextDisabled,
      )
    }
    OutlinedTextField(
      value = value,
      onValueChange = onValueChange,
      placeholder = { Text(placeholder, color = NexColors.TextDisabled) },
      singleLine = singleLine,
      maxLines = maxLines,
      enabled = enabled,
      readOnly = readOnly,
      isError = isError,
      supportingText = supportingText?.let { msg -> { Text(msg) } },
      leadingIcon =
        leadingIcon?.let { icon ->
          {
            Icon(
              imageVector = icon,
              contentDescription = null,
              tint = NexColors.TextMuted,
              modifier = Modifier.size(20.dp),
            )
          }
        },
      trailingIcon = trailingIcon,
      shape = RoundedCornerShape(14.dp),
      colors =
        OutlinedTextFieldDefaults.colors(
          focusedBorderColor = NexColors.Primary,
          unfocusedBorderColor = NexColors.Border,
          errorBorderColor = NexColors.Error,
          focusedContainerColor = NexColors.Surface,
          unfocusedContainerColor = NexColors.Surface,
          cursorColor = NexColors.Primary,
        ),
      modifier =
        Modifier.fillMaxWidth()
          .heightIn(min = NexDimensions.InputHeight)
          .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    )
  }
}

@Composable
fun NexSearchField(
  query: String,
  onQueryChange: (String) -> Unit,
  modifier: Modifier = Modifier,
  placeholder: String = "Cari...",
) {
  NexTextField(
    value = query,
    onValueChange = onQueryChange,
    label = "",
    placeholder = placeholder,
    leadingIcon = Icons.Rounded.Search,
    trailingIcon =
      if (query.isNotEmpty()) {
        {
          IconButton(onClick = { onQueryChange("") }) {
            Icon(Icons.Rounded.Close, contentDescription = "Hapus pencarian", tint = NexColors.TextMuted)
          }
        }
      } else null,
    modifier = modifier,
  )
}

@Composable
fun NexDateField(
  value: String,
  label: String,
  onPickDate: () -> Unit,
  modifier: Modifier = Modifier,
  placeholder: String = "Pilih tanggal",
) {
  NexTextField(
    value = value,
    onValueChange = {},
    label = label,
    placeholder = placeholder,
    readOnly = true,
    leadingIcon = Icons.Outlined.CalendarMonth,
    onClick = onPickDate,
    modifier = modifier,
  )
}

@Composable
fun NexDropdownField(
  label: String,
  selectedOption: String,
  options: List<String>,
  onSelectOption: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var expanded by remember { mutableStateOf(false) }
  Box(modifier = modifier.fillMaxWidth()) {
    NexTextField(
      value = selectedOption,
      onValueChange = {},
      label = label,
      readOnly = true,
      trailingIcon = {
        IconButton(onClick = { expanded = !expanded }) {
          Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Buka pilihan $label", tint = NexColors.TextSecondary)
        }
      },
      onClick = { expanded = true },
    )
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      options.forEach { option ->
        DropdownMenuItem(
          text = { Text(option, style = MaterialTheme.typography.bodyLarge) },
          onClick = {
            onSelectOption(option)
            expanded = false
          },
        )
      }
    }
  }
}

@Composable
fun NexCheckbox(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = NexDimensions.MinTouchTarget)
        .clickable(enabled = enabled, role = Role.Checkbox) { onCheckedChange(!checked) }
        .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Checkbox(
      checked = checked,
      onCheckedChange = null,
      enabled = enabled,
      colors =
        CheckboxDefaults.colors(
          checkedColor = NexColors.Primary,
          uncheckedColor = NexColors.BorderStrong,
        ),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.bodyLarge,
      color = if (enabled) NexColors.TextPrimary else NexColors.TextDisabled,
    )
  }
}

@Composable
fun NexRadioButton(
  selected: Boolean,
  onClick: () -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = NexDimensions.MinTouchTarget)
        .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    RadioButton(
      selected = selected,
      onClick = null,
      enabled = enabled,
      colors =
        RadioButtonDefaults.colors(
          selectedColor = NexColors.Primary,
          unselectedColor = NexColors.BorderStrong,
        ),
    )
    Text(
      text = label,
      style = MaterialTheme.typography.bodyLarge,
      color = if (enabled) NexColors.TextPrimary else NexColors.TextDisabled,
    )
  }
}

@Composable
fun NexSwitch(
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  label: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  enabled: Boolean = true,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = NexDimensions.MinTouchTarget)
        .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
        .padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = if (enabled) NexColors.TextPrimary else NexColors.TextDisabled,
      )
      if (subtitle != null) {
        Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      }
    }
    Switch(
      checked = checked,
      onCheckedChange = null,
      enabled = enabled,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = NexColors.OnPrimary,
          checkedTrackColor = NexColors.Primary,
          uncheckedTrackColor = NexColors.SurfaceVariant,
          uncheckedBorderColor = NexColors.BorderStrong,
        ),
    )
  }
}
