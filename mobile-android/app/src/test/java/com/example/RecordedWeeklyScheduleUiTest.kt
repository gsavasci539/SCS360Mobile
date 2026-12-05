package com.example

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import com.example.data.model.ClassGroup
import com.example.data.model.User
import com.example.data.remote.ApiClientProvider
import com.example.ui.screens.WeeklyScheduleScreen
import com.example.ui.theme.Okul360Theme
import com.example.ui.viewmodel.Okul360UiState
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h480dp-mdpi")
class RecordedWeeklyScheduleUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun scheduleShowsOnlyScopedRecordedDataAndDistinguishesEmptyAndFailedReplies() {
        val emptyClass = ClassGroup(id = UUID(21, 1).toString(), name = "İlk test sınıfı", branch_id = "branch-a")
        val recordedClass = ClassGroup(id = UUID(21, 2).toString(), name = "İkinci test sınıfı", branch_id = "branch-a")
        val failedClass = ClassGroup(id = UUID(21, 3).toString(), name = "Üçüncü test sınıfı", branch_id = "branch-a")
        val otherBranchClass = ClassGroup(id = UUID(21, 4).toString(), name = "Diğer şube", branch_id = "branch-b")
        val workspace = UUID(21, 5).toString()
        val classes = mutableStateOf(listOf(otherBranchClass))
        val requests = ConcurrentLinkedQueue<Pair<String, String?>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/classes/") { exchange ->
            requests.add(exchange.requestURI.path to exchange.requestHeaders.getFirst("X-SCS360-Organization-Id"))
            val (status, body) = when (exchange.requestURI.path) {
                "/api/classes/${emptyClass.id}/schedule" -> 200 to """{"success":true,"data":[]}"""
                "/api/classes/${recordedClass.id}/schedule" -> 200 to
                    """{"success":true,"data":[{"day":"Pazartesi","periods":[{"subject":"Kayıtlı bilim dersi","time":"09:00","room_number":"Test salonu"}]}]}"""
                else -> 503 to """{"success":false}"""
            }
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        val base = ApiClientProvider.activeBaseUrl
        val interceptor = ApiClientProvider.interceptor
        val originalSession = listOf(interceptor.authToken, interceptor.tenantId, interceptor.branchId, interceptor.workspaceOrganizationId)
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/api/"
            ApiClientProvider.createService(url)
            interceptor.setSession("synthetic-weekly-schedule", branch = "branch-a", workspace = workspace)
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.3f)) {
                    Okul360Theme {
                        WeeklyScheduleScreen(Okul360UiState(
                            isLoggedIn = true,
                            currentUser = User(id = "fixture"),
                            classes = classes.value,
                            selectedBranchId = "branch-a",
                            workspaceOrganizationId = workspace
                        ))
                    }
                }
            }
            awaitText("Bu kapsamda görüntülenebilir sınıf bulunamadı.")
            assertEquals(emptyList<Pair<String, String?>>(), requests.toList())
            compose.onNodeWithText("8-A Sınıfı").assertDoesNotExist()
            compose.onNodeWithContentDescription("Ders programını paylaş").assertDoesNotExist()

            compose.runOnIdle { classes.value = listOf(emptyClass) }
            awaitText("Bu sınıf için kayıtlı ders programı yok.")
            compose.onNodeWithContentDescription("Ders programını paylaş").assertDoesNotExist()

            compose.runOnIdle { classes.value = listOf(recordedClass) }
            awaitText("Kayıtlı bilim dersi")
            compose.onNodeWithText("Test salonu").assertExists()
            compose.onNodeWithContentDescription("Ders programını paylaş").assertExists()

            compose.runOnIdle { classes.value = listOf(failedClass) }
            awaitText("Ders programı yüklenemedi.")
            compose.onNodeWithText("Kayıtlı bilim dersi").assertDoesNotExist()
            compose.onNodeWithContentDescription("Ders programını paylaş").assertDoesNotExist()
            assertEquals(listOf(emptyClass, recordedClass, failedClass).map { "/api/classes/${it.id}/schedule" to workspace },
                requests.toList())
        } finally {
            server.stop(0)
            ApiClientProvider.createService(base)
            interceptor.setSession(originalSession[0], originalSession[1], originalSession[2], originalSession[3])
        }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
