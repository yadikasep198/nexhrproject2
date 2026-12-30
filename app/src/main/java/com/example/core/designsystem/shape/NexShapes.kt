package com.example.core.designsystem.shape

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/** Radius tokens [Estimated] from PHASE UI-01A. */
object NexRadius {
  val Small = 10.dp
  val Medium = 16.dp
  val Large = 22.dp
  val ExtraLarge = 28.dp
  val Pill = 999.dp
}

val NexShapes: Shapes =
  Shapes(
    small = RoundedCornerShape(NexRadius.Small),
    medium = RoundedCornerShape(NexRadius.Medium),
    large = RoundedCornerShape(NexRadius.Large),
    extraLarge = RoundedCornerShape(NexRadius.ExtraLarge),
  )
