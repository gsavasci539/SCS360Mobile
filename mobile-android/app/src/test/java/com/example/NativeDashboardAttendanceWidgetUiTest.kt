package com.example

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.data.model.AttendanceRecord
import com.example.data.model.DashboardSummary
import com.example.ui.components.TodayAttendanceInteractiveWidget
import com.example.ui.theme.Okul360Theme
import com.example.ui.viewmodel.Okul360UiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp-port-mdpi")
class NativeDashboardAttendanceWidgetUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun onlyRecordedAttendanceDisplaysMetrics() {
        val state = mutableStateOf(Okul360UiState())
        compose.setContent {
            Okul360Theme {
                TodayAttendanceInteractiveWidget(state.value, {}, {}, { _, _ -> })
            }
        }

        assertEmptyCard()

        compose.runOnIdle {
            state.value = state.value.copy(
                dashboardSummary = DashboardSummary(present_today_count = 2, absent_today_count = 1),
                attendanceRecords = listOf(AttendanceRecord(student_id = "unmarked"))
            )
        }
        compose.onNodeWithText("3 Kayıt • %66 Katılım", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("today_attendance_pie_chart_container").assertIsDisplayed()

        compose.runOnIdle {
            state.value = state.value.copy(
                dashboardSummary = DashboardSummary(),
                attendanceRecords = listOf(
                    AttendanceRecord(id = "recorded", student_id = "recorded-student", status = "PRESENT"),
                    AttendanceRecord(student_id = "unmarked")
                )
            )
        }
        compose.onNodeWithText("1 Kayıt • %100 Katılım", substring = true).assertIsDisplayed()

        compose.runOnIdle {
            state.value = state.value.copy(
                dashboardSummary = DashboardSummary(
                    present_today = 1, absent_today = 1, late_today = 1,
                    excused_today = 1, half_day_today = 1, attendance_total_today = 5
                )
            )
        }
        compose.onNodeWithText("5 Kayıt • %40 Katılım", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Yarım Gün", substring = true).assertExists()

        compose.runOnIdle {
            state.value = state.value.copy(dashboardSummary = DashboardSummary(attendance_total_today = 0))
        }
        assertEmptyCard()

        compose.runOnIdle {
            state.value = state.value.copy(attendanceRecords = listOf(AttendanceRecord(student_id = "unmarked")))
        }
        assertEmptyCard()
    }

    private fun assertEmptyCard() {
        compose.onNodeWithText("Bugün yoklama kaydı yok.").assertIsDisplayed()
        compose.onNodeWithTag("today_attendance_pie_chart_container").assertDoesNotExist()
        compose.onNodeWithText("Pasta Grafik").assertDoesNotExist()
        compose.onNodeWithTag("widget_btn_quick_attendance").assertIsDisplayed()
    }
}
