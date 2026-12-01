package com.example.data.remote

import com.example.BuildConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** The request owns the old credential and its endpoint independently of the active session. */
internal class NativeServerLogout private constructor(private val request: Request) {
    fun newCall(): Call = http.newCall(request)

    fun enqueue() {
        newCall().enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = Unit
            override fun onResponse(call: Call, response: Response) = response.close()
        })
    }

    companion object {
        private val http by lazy {
            OkHttpClient.Builder()
                .callTimeout(4, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .retryOnConnectionFailure(false)
                .build()
        }

        fun capture(baseUrl: String, token: String?): NativeServerLogout? {
            if (token.isNullOrBlank() || token.any { it !in '!'..'~' }) return null
            val base = baseUrl.toHttpUrlOrNull() ?: return null
            if (base.username.isNotEmpty() || base.password.isNotEmpty() || base.query != null || base.fragment != null) return null
            if (!base.isHttps && !BuildConfig.DEBUG) return null
            if (!base.encodedPath.endsWith("/api/")) return null
            val endpoint = base.resolve("auth/logout") ?: return null
            return NativeServerLogout(
                Request.Builder().url(endpoint)
                    .header("Authorization", "Bearer $token")
                    .post(ByteArray(0).toRequestBody())
                    .build()
            )
        }
    }
}
