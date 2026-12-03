package com.example.ui.hooks

import com.example.ui.viewmodel.Okul360UiState

internal data class DashboardAttendance(
    val present: Int,
    val absent: Int,
    val late: Int,
    val excused: Int,
    val halfDay: Int
) {
    val total = present + absent + late + excused + halfDay
    val participationPercent = if (total == 0) null else {
        ((present + (late + halfDay) * 0.5) * 100 / total).toInt().coerceIn(0, 100)
    }
}

internal fun Okul360UiState.dashboardAttendance(): DashboardAttendance {
    val summary = dashboardSummary
    val rows = attendanceRecords.filterNot { it.status.equals("UNRECORDED", ignoreCase = true) }
    if (summary?.attendance_total_today == null && rows.isNotEmpty()) {
        return DashboardAttendance(
            present = rows.count { it.status.equals("PRESENT", ignoreCase = true) },
            absent = rows.count { it.status.equals("ABSENT", ignoreCase = true) },
            late = rows.count { it.status.equals("LATE", ignoreCase = true) },
            excused = rows.count { it.status.equals("EXCUSED", ignoreCase = true) },
            halfDay = rows.count { it.status.equals("HALF_DAY", ignoreCase = true) }
        )
    }
    return DashboardAttendance(
        present = summary?.resolvedPresentToday ?: 0,
        absent = summary?.resolvedAbsentToday ?: 0,
        late = summary?.late_today ?: summary?.late_today_count ?: 0,
        excused = summary?.excused_today ?: 0,
        halfDay = summary?.half_day_today ?: 0
    )
}
