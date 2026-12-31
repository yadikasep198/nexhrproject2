package com.example.feature.analytics.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.feature.analytics.AttendanceTrendPoint
import com.example.feature.analytics.LabeledCount

@Composable
fun AnalyticsHorizontalBarChart(
  items: List<LabeledCount>,
  unitLabel: String = "orang",
  accentColor: Color = NexColors.Primary,
  modifier: Modifier = Modifier,
) {
  if (items.isEmpty()) {
    Text(
      "Data tidak cukup untuk menampilkan grafik.",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
      modifier = modifier,
    )
    return
  }
  val maxVal = items.maxOf { it.count }.coerceAtLeast(1).toFloat()
  Column(
    modifier = modifier.fillMaxWidth().semantics {
      contentDescription = "Grafik batang horizontal dengan ${items.size} kategori."
    },
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items.forEach { item ->
      val ratio = (item.count.toFloat() / maxVal).coerceIn(0f, 1f)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(item.label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          Text("${item.count} $unitLabel", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = NexColors.TextPrimary)
        }
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(10.dp)
            .background(NexColors.SurfaceVariant, RoundedCornerShape(999.dp)),
        ) {
          Box(
            modifier = Modifier
              .fillMaxWidth(ratio)
              .height(10.dp)
              .background(accentColor, RoundedCornerShape(999.dp)),
          )
        }
      }
    }
  }
}

@Composable
fun AnalyticsTrendLineChart(
  points: List<AttendanceTrendPoint>,
  modifier: Modifier = Modifier,
) {
  if (points.size < 2) {
    Text(
      "Data tren memerlukan minimal 2 titik periode aktual dari Supabase.",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
      modifier = modifier,
    )
    return
  }
  val lineColor = NexColors.Primary
  val lateColor = NexColors.Warning
  val absentColor = NexColors.Error
  val gridColor = NexColors.Border
  val maxY = points.maxOf { maxOf(it.presentCount, it.lateCount, it.absentCount) }.coerceAtLeast(1).toFloat()

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(140.dp)
        .semantics {
          contentDescription = "Grafik tren kehadiran ${points.size} hari."
        },
    ) {
      val w = size.width
      val h = size.height
      val stepX = w / (points.size - 1).toFloat()

      for (g in 0..2) {
        val gy = h * (g / 2f)
        drawLine(color = gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
      }

      fun drawSeries(values: List<Int>, color: Color) {
        val path = Path()
        values.forEachIndexed { idx, v ->
          val x = idx * stepX
          val y = h - (v / maxY) * (h - 12f) - 6f
          if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path = path, color = color, style = Stroke(width = 4f, cap = StrokeCap.Round))
      }

      drawSeries(points.map { it.presentCount }, lineColor)
      drawSeries(points.map { it.lateCount }, lateColor)
      drawSeries(points.map { it.absentCount }, absentColor)
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(points.first().dateLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
      Text(points.last().dateLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
      LegendDot(lineColor, "Hadir")
      LegendDot(lateColor, "Terlambat")
      LegendDot(absentColor, "Absen")
    }
  }
}

@Composable
fun AnalyticsDonutChart(
  segments: List<Pair<String, Int>>,
  colors: List<Color> = listOf(NexColors.Primary, NexColors.Warning, NexColors.Error, NexColors.TextSecondary),
  modifier: Modifier = Modifier,
) {
  val total = segments.sumOf { it.second }
  if (total <= 0) {
    Text(
      "Belum ada data distribusi untuk grafik donat.",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
      modifier = modifier,
    )
    return
  }
  Row(
    modifier = modifier.fillMaxWidth().semantics {
      contentDescription = "Grafik donat total $total."
    },
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Canvas(modifier = Modifier.size(100.dp)) {
      val strokeWidth = 20f
      val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
      val topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
      var startAngle = -90f
      segments.forEachIndexed { idx, (_, value) ->
        if (value > 0) {
          val sweep = (value.toFloat() / total.toFloat()) * 360f
          drawArc(
            color = colors[idx % colors.size],
            startAngle = startAngle,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
          )
          startAngle += sweep
        }
      }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
      segments.forEachIndexed { idx, (label, value) ->
        val pct = ((value.toDouble() / total) * 1000).toInt() / 10.0
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(modifier = Modifier.size(10.dp).background(colors[idx % colors.size], CircleShape))
          Spacer(Modifier.width(8.dp))
          Text("$label: $value ($pct%)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        }
      }
    }
  }
}

@Composable
private fun LegendDot(color: Color, label: String) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
  }
}
