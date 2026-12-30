package com.example.feature.attendance.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.data.PreviewAttendanceHistoryRepository
import com.example.feature.attendance.data.PreviewShiftRepository
import com.example.feature.attendance.domain.AttendanceCalendarDay
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceHistoryRepository
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.ShiftRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class AttendanceCalendarUiState(
  val year: Int = AttendancePreviewSeed.DEFAULT_TODAY.year,
  val month: Int = AttendancePreviewSeed.DEFAULT_TODAY.month,
  val today: AttendanceDate = AttendancePreviewSeed.DEFAULT_TODAY,
  val days: List<AttendanceCalendarDay> = emptyList(),
  val selectedDay: AttendanceCalendarDay? = null,
  val showDetailSheet: Boolean = false,
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val isPreviewData: Boolean = true,
) {
  val monthTitle: String
    get() = "${AttendanceTimeCalculator.monthNameId(month)} $year"
}

class AttendanceCalendarViewModel(
  private val shiftRepository: ShiftRepository = PreviewShiftRepository(),
  private val historyRepository: AttendanceHistoryRepository = PreviewAttendanceHistoryRepository(),
  private val today: AttendanceDate = AttendancePreviewSeed.DEFAULT_TODAY,
  private val isPreviewData: Boolean = true,
) : ViewModel() {

  private val _uiState =
    MutableStateFlow(
      AttendanceCalendarUiState(
        year = today.year,
        month = today.month,
        today = today,
      )
    )
  val uiState: StateFlow<AttendanceCalendarUiState> = _uiState.asStateFlow()

  init {
    loadMonth(today.year, today.month)
  }

  fun goToPreviousMonth() {
    val (prevYear, prevMonth) =
      AttendanceTimeCalculator.previousMonth(_uiState.value.year, _uiState.value.month)
    loadMonth(prevYear, prevMonth)
  }

  fun goToNextMonth() {
    val (nextYear, nextMonth) =
      AttendanceTimeCalculator.nextMonth(_uiState.value.year, _uiState.value.month)
    loadMonth(nextYear, nextMonth)
  }

  fun refresh() = loadMonth(_uiState.value.year, _uiState.value.month)

  fun selectDay(day: AttendanceCalendarDay, openSheet: Boolean = true) {
    _uiState.update { it.copy(selectedDay = day, showDetailSheet = openSheet) }
  }

  fun dismissDetailSheet() {
    _uiState.update { it.copy(showDetailSheet = false) }
  }

  private fun loadMonth(year: Int, month: Int) {
    viewModelScope.launch {
      _uiState.update { it.copy(year = year, month = month, isLoading = true, errorMessage = null) }
      val assignments = shiftRepository.getShiftAssignmentsForMonth(year, month).getOrElse { error ->
        _uiState.update {
          it.copy(
            isLoading = false,
            errorMessage = error.localizedMessage ?: "Gagal memuat jadwal shift dari server.",
          )
        }
        return@launch
      }
      val history = historyRepository.getHistoryForMonth(year, month).getOrElse { error ->
        _uiState.update {
          it.copy(
            isLoading = false,
            errorMessage = error.localizedMessage ?: "Gagal memuat riwayat absensi dari server.",
          )
        }
        return@launch
      }
      val grid =
        AttendanceTimeCalculator.buildCalendarMonthGrid(
          year = year,
          month = month,
          today = today,
          assignments = assignments,
          history = history,
        )
      val defaultSelected =
        grid.firstOrNull { it.isToday }
          ?: grid.firstOrNull { it.inCurrentMonth && it.date.day == 1 }
      _uiState.update {
        it.copy(
          days = grid,
          selectedDay = defaultSelected,
          isLoading = false,
          errorMessage = null,
          isPreviewData = isPreviewData,
        )
      }
    }
  }
}
