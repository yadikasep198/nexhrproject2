package com.example.feature.leave.data.local

import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveCalendarEntry
import com.example.feature.leave.domain.model.LeaveRequest
import java.util.concurrent.ConcurrentHashMap

/**
 * Offline cache contract for Leave Management (swap with Room DAOs in Phase UI-02).
 * Caches balances, history, calendar entries, and local Drafts.
 * Offline submissions are strictly marked Pending Sync / Draft — never assumed server-accepted.
 */
class LeaveLocalCache {
  private val balanceCache = ConcurrentHashMap<String, List<LeaveBalance>>()
  private val requestCache = ConcurrentHashMap<String, List<LeaveRequest>>()
  private val calendarCache = ConcurrentHashMap<String, List<LeaveCalendarEntry>>()

  fun saveBalances(cacheKey: String, balances: List<LeaveBalance>) {
    balanceCache[cacheKey] = balances
  }

  fun getBalances(cacheKey: String): List<LeaveBalance>? = balanceCache[cacheKey]

  fun saveRequests(cacheKey: String, requests: List<LeaveRequest>) {
    requestCache[cacheKey] = requests
  }

  fun getRequests(cacheKey: String): List<LeaveRequest>? = requestCache[cacheKey]

  fun saveCalendarEntries(yearMonthKey: String, entries: List<LeaveCalendarEntry>) {
    calendarCache[yearMonthKey] = entries
  }

  fun getCalendarEntries(yearMonthKey: String): List<LeaveCalendarEntry>? = calendarCache[yearMonthKey]
}
