package com.example

import com.example.data.remote.ApiClientProvider
import com.sun.net.httpserver.HttpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], manifest = Config.NONE)
class NativeServerLogoutTest {
    @Test
    fun capturedLogoutUsesOnlyThePreviousSessionAndDoesNotFollowRedirects() {
        val calls = ConcurrentLinkedQueue<LogoutCall>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val headers = exchange.requestHeaders
            calls.add(LogoutCall(
                exchange.requestURI.path, exchange.requestMethod, headers.getFirst("Authorization"),
                headers.getFirst("X-SCS360-Organization-Id"), exchange.requestBody.use { it.readBytes().size },
            ))
            if (exchange.requestURI.path == "/old/api/auth/logout") {
                exchange.responseHeaders.set("Location", "/elsewhere")
                exchange.sendResponseHeaders(307, -1)
            } else {
                exchange.sendResponseHeaders(200, -1)
            }
            exchange.close()
        }
        server.start()
        val originalBase = ApiClientProvider.activeBaseUrl
        val interceptor = ApiClientProvider.interceptor
        val originalToken = interceptor.authToken
        val originalTenant = interceptor.tenantId
        val originalBranch = interceptor.branchId
        val originalWorkspace = interceptor.workspaceOrganizationId
        try {
            val origin = "http://127.0.0.1:${server.address.port}"
            ApiClientProvider.createService("$origin/old/api/")
            assertNull(ApiClientProvider.captureServerLogout())
            interceptor.setSession("previous-token", workspace = "previous-workspace")
            val captured = requireNotNull(ApiClientProvider.captureServerLogout())

            interceptor.setSession(null)
            ApiClientProvider.createService("$origin/current/api/")
            interceptor.setSession("current-token", workspace = "current-workspace")

            captured.newCall().execute().use { assertEquals(307, it.code) }
            assertEquals(listOf(LogoutCall("/old/api/auth/logout", "POST", "Bearer previous-token", null, 0)), calls.toList())
            assertEquals("current-token", interceptor.authToken)
            assertEquals("current-workspace", interceptor.workspaceOrganizationId)
        } finally {
            server.stop(0)
            ApiClientProvider.createService(originalBase)
            interceptor.setSession(originalToken, originalTenant, originalBranch, originalWorkspace)
        }
    }

    private data class LogoutCall(
        val path: String,
        val method: String,
        val token: String?,
        val workspace: String?,
        val bodyBytes: Int,
    )
}
