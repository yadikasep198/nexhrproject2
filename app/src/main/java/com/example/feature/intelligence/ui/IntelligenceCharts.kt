package com.example.feature.intelligence.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.card.NexCard
import com.example.feature.intelligence.ForecastPoint
import com.example.feature.intelligence.MonthlyTrendPoint
import java.text.NumberFormat
import java.util.Locale

internal fun formatIdr(amount: Double?): String {
  if (amount == null) return "Disembunyikan"
  val nf = NumberFormat.getCurrencyInstance(Locale("in", "ID"))
  nf.maximumFractionDigits = 0
  return nf.format(amount)
}

internal fun formatPct(value: Double?, suppressed: Boolean = false): String {
  if (suppressed) return "Disembunyikan (<5)"
  if (value == null) return "Belum tersedia"
  return String.format(Locale.US, "%.1f%%", value)
}

@Composable
fun IntelligenceKpiTile(
  label: String,
  value: String,
  subtitle: String? = null,
  accentColor: Color = NexColors.Primary,
  modifier: Modifier = Modifier,
) {
  NexCard(modifier = modifier) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
      Text(label, style = MaterialTheme.typography.labelMedium, color = NexColors.TextSecondary)
      Text(
        value,
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold,
        color = accentColor,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}

@Composable
fun IntelligenceMetricRow(
  label: String,
  value: String,
  valueColor: Color = NexColors.TextPrimary,
) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary, modifier = Modifier.weight(1f))
    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
  }
}

@Composable
fun IntelligenceHorizontalBars(
  items: List<Pair<String, Double>>,
  valueFormatter: (Double) -> String = { "${it.toInt()} orang" },
  accentColor: Color = NexColors.Primary,
  emptyMessage: String = "Belum ada data agregat untuk ditampilkan.",
  modifier: Modifier = Modifier,
) {
  if (items.isEmpty()) {
    Text(emptyMessage, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary, modifier = modifier)
    return
  }
  val maxVal = items.maxOf { it.second }.coerceAtLeast(1.0)
  Column(
    modifier = modifier.fillMaxWidth().semantics {
      contentDescription = "Grafik batang horizontal ${items.size} kategori."
    },
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items.forEach { (label, value) ->
      val ratio = (value / maxVal).toFloat().coerceIn(0f, 1f)
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          Text(valueFormatter(value), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = NexColors.TextPrimary)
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
fun IntelligenceMonthlyTrendChart(
  points: List<MonthlyTrendPoint>,
  modifier: Modifier = Modifier,
) {
  if (points.size < 2) {
    Text(
      "Grafik tren bulanan memerlukan minimal 2 titik snapshot bulanan di Supabase.",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
      modifier = modifier,
    )
    return
  }
  val maxY = points.maxOf { maxOf(it.activeHeadcount, it.newHires, it.exitsCount ?: 0) }.coerceAtLeast(1).toFloat()
  val gridColor = NexColors.Border
  val activeColor = NexColors.Primary
  val hireColor = NexColors.Secondary
  val exitColor = NexColors.Warning

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(144.dp)
        .semantics { contentDescription = "Grafik tren tenaga kerja ${points.size} bulan." },
    ) {
      val w = size.width
      val h = size.height
      val stepX = w / (points.size - 1).toFloat()

      for (g in 0..2) {
        val gy = h * (g / 2f)
        drawLine(color = gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
      }

      fun drawLineSeries(vals: List<Float>, color: Color) {
        val path = Path()
        vals.forEachIndexed { idx, v ->
          val x = idx * stepX
          val y = h - (v / maxY) * (h - 14f) - 7f
          if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
          drawCircle(color = color, radius = 4f, center = Offset(x, y))
        }
        drawPath(path = path, color = color, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
      }

      drawLineSeries(points.map { it.activeHeadcount.toFloat() }, activeColor)
      drawLineSeries(points.map { it.newHires.toFloat() }, hireColor)
      if (points.any { it.exitsCount != null }) {
        drawLineSeries(points.map { (it.exitsCount ?: 0).toFloat() }, exitColor)
      }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(points.first().periodLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
      Text(points.last().periodLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
      ChartLegendDot(activeColor, "Aktif")
      ChartLegendDot(hireColor, "Rekrutmen")
      ChartLegendDot(exitColor, "Keluar")
    }
  }
}

@Composable
fun IntelligenceForecastBandChart(
  points: List<ForecastPoint>,
  modifier: Modifier = Modifier,
) {
  if (points.size < 2) {
    Text(
      "Minimal 2 titik hasil proyeksi diperlukan untuk menampilkan kurva ketidakpastian.",
      style = MaterialTheme.typography.bodySmall,
      color = NexColors.TextSecondary,
      modifier = modifier,
    )
    return
  }
  val minVal = points.minOf { minOf(it.lowerBound, it.predictedValue) }.coerceAtLeast(0.0)
  val maxVal = points.maxOf { maxOf(it.upperBound, it.predictedValue) }.coerceAtLeast(minVal + 1.0)
  val span = (maxVal - minVal).toFloat().coerceAtLeast(1f)
  val lineColor = NexColors.Primary
  val bandColor = NexColors.Primary.copy(alpha = 0.16f)
  val gridColor = NexColors.Border

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Canvas(
      modifier = Modifier
        .fillMaxWidth()
        .height(152.dp)
        .semantics { contentDescription = "Grafik proyeksi dengan rentang ketidakpastian ${points.size} bulan." },
    ) {
      val w = size.width
      val h = size.height
      val stepX = w / (points.size - 1).toFloat()

      for (g in 0..2) {
        val gy = h * (g / 2f)
        drawLine(color = gridColor, start = Offset(0f, gy), end = Offset(w, gy), strokeWidth = 1f)
      }

      fun mapY(v: Double): Float = h - (((v - minVal).toFloat() / span) * (h - 16f)) - 8f

      val bandPath = Path()
      points.forEachIndexed { idx, p ->
        val x = idx * stepX
        val y = mapY(p.upperBound)
        if (idx == 0) bandPath.moveTo(x, y) else bandPath.lineTo(x, y)
      }
      for (idx in points.indices.reversed()) {
        val x = idx * stepX
        val y = mapY(points[idx].lowerBound)
        bandPath.lineTo(x, y)
      }
      bandPath.close()
      drawPath(path = bandPath, color = bandColor, style = Fill)

      val midPath = Path()
      points.forEachIndexed { idx, p ->
        val x = idx * stepX
        val y = mapY(p.predictedValue)
        if (idx == 0) midPath.moveTo(x, y) else midPath.lineTo(x, y)
        drawCircle(color = lineColor, radius = 4.5f, center = Offset(x, y))
      }
      drawPath(path = midPath, color = lineColor, style = Stroke(width = 3.5f, cap = StrokeCap.Round))
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
      Text(points.first().targetPeriodLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
      Text(points.last().targetPeriodLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
      ChartLegendDot(lineColor, "Nilai Proyeksi")
      ChartLegendDot(NexColors.Primary.copy(alpha = 0.4f), "Rentang Ketidakpastian (±1.28 SE)")
    }
  }
}

@Composable
private fun ChartLegendDot(color: Color, label: String) {
  Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(modifier = Modifier.size(8.dp).background(color, CircleShape))
    Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
  }
}
