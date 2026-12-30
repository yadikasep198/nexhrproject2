package com.example.feature.attendance.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.database.InMemoryOfflineSyncQueue
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.data.PreviewAttendanceHistoryRepository
import com.example.feature.attendance.domain.AttendanceHistoryItem
import com.example.feature.attendance.domain.AttendanceHistoryRepository
import com.example.feature.attendance.domain.OfflineSyncQueueRepository
import com.example.feature.attendance.domain.PendingOperation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
sealed interface AttendanceHistoryUiState {
  data object Loading : AttendanceHistoryUiState
  data object Empty : AttendanceHistoryUiState
  data class Error(val message: String) : AttendanceHistoryUiState
  data class Success(
    val recentSevenDays: List<AttendanceHistoryItem>,
    val allHistory: List<AttendanceHistoryItem>,
    val pendingOperations: List<PendingOperation>,
    val isPreviewData: Boolean = true,
  ) : AttendanceHistoryUiState
}

class AttendanceViewModel(
  private val historyRepository: AttendanceHistoryRepository = PreviewAttendanceHistoryRepository(),
  private val syncQueue: OfflineSyncQueueRepository = InMemoryOfflineSyncQueue(),
) : ViewModel() {

  private val _historyState = MutableStateFlow<AttendanceHistoryUiState>(AttendanceHistoryUiState.Loading)
  val historyState: StateFlow<AttendanceHistoryUiState> = _historyState.asStateFlow()

  private val _showAllHistorySheet = MutableStateFlow(false)
  val showAllHistorySheet: StateFlow<Boolean> = _showAllHistorySheet.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _historyState.value = AttendanceHistoryUiState.Loading
      val recentResult = historyRepository.getRecentHistory(limit = 7)
      val monthResult =
        historyRepository.getHistoryForMonth(
          year = AttendancePreviewSeed.DEFAULT_TODAY.year,
          month = AttendancePreviewSeed.DEFAULT_TODAY.month,
        )
      val pending = syncQueue.getPendingOperations()
      recentResult
        .onSuccess { recent ->
          val all = monthResult.getOrDefault(recent)
          _historyState.value =
            if (recent.isEmpty()) AttendanceHistoryUiState.Empty
            else
              AttendanceHistoryUiState.Success(
                recentSevenDays = recent,
                allHistory = all,
                pendingOperations = pending,
                isPreviewData = recent.any { it.isPreviewData },
              )
        }
        .onFailure { error ->
          _historyState.value =
            AttendanceHistoryUiState.Error(
              error.localizedMessage ?: "Gagal memuat riwayat absensi."
            )
        }
    }
  }

  fun refreshPendingCount() {
    viewModelScope.launch {
      val pending = syncQueue.getPendingOperations()
      _historyState.update { state ->
        if (state is AttendanceHistoryUiState.Success) state.copy(pendingOperations = pending)
        else state
      }
    }
  }

  fun openAllHistorySheet() {
    _showAllHistorySheet.value = true
  }

  fun closeAllHistorySheet() {
    _showAllHistorySheet.value = false
  }
}
