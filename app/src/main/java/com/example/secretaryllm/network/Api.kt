package com.stilted.secretaryllm.network

import com.stilted.secretaryllm.BuildConfig
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import okhttp3.Interceptor
import okhttp3.Authenticator
import okhttp3.Route
import kotlinx.coroutines.runBlocking

import okhttp3.ResponseBody

// ---- Models ----

data class EventDto(
    val id: Int,
    val title: String,
    val description: String?,
    val start: String, // ISO local date-time e.g., 2025-09-24T10:00:00
    val end: String,
    val location: String?
)

data class EventCreateDto(
    val title: String,
    val description: String?,
    val start: String,
    val end: String,
    val location: String?
)

data class EventUpdateDto(
    val title: String,
    val description: String?,
    val start: String,
    val end: String,
    val location: String?
)

data class AssistantRequest(
    val message: String,
    val autoCommit: Boolean = false,
    val defaultDurationMinutes: Int = 60,
    val timeZone: String? = null
)

data class AssistantResponse(
    val summary: String,
    val title: String?,
    val executed: Boolean,
    val created: EventDto?,
    val conflicts: List<EventDto>?,
    val proposedStart: String?,
    val proposedEnd: String?
)

// ---- Conversational assistant (session-based) ----

data class DraftEvent(
    val title: String?,
    val start: String?,
    val end: String?,
    val location: String?,
    val description: String?
)

data class SessionMessageRequest(
    val sessionId: String? = null,
    val message: String,
    val autoCommit: Boolean = false,
    val defaultDurationMinutes: Int = 60,
    val timeZone: String? = null
)

data class SessionMessageResponse(
    val sessionId: String,
    val reply: String,
    val executed: Boolean,
    val created: EventDto?,
    val conflicts: List<EventDto>?,
    val proposedStart: String?,
    val proposedEnd: String?,
    val draft: DraftEvent
)

data class SpeakRequest(
    val text: String,
    val voice: String? = null
)



// ---- Retrofit API ----

interface ApiService {
    @GET("api/Events")
    suspend fun getEventsByDate(@Query("date") date: String): List<EventDto>

    @GET("api/Events")
    suspend fun getEventsInRange(
        @Query("from") from: String,
        @Query("to") to: String,
    ): List<EventDto>

    @GET("api/Events/{id}")
    suspend fun getEventById(@Path("id") id: Int): EventDto

    @POST("api/Events")
    suspend fun createEvent(@Body dto: EventCreateDto): EventDto

    @PUT("api/Events/{id}")
    suspend fun updateEvent(@Path("id") id: Int, @Body dto: EventUpdateDto): EventDto

    @DELETE("api/Events/{id}")
    suspend fun deleteEvent(@Path("id") id: Int)

    // Using Response to inspect HTTP 409 and parse the error body
    @POST("api/Assistant")
    suspend fun assistant(@Body req: AssistantRequest): Response<AssistantResponse>

    // Session-based assistant endpoints
    @POST("api/AssistantSession/message")
    suspend fun assistantSessionMessage(@Body req: SessionMessageRequest): Response<SessionMessageResponse>

    @POST("api/AssistantSession/commit")
    suspend fun assistantSessionCommit(@Body req: SessionMessageRequest): SessionMessageResponse

    @POST("api/Tts/speak")
    @Streaming
    suspend fun ttsSpeak(@Body req: SpeakRequest): Response<ResponseBody>
}

// ---- Auth API ----

interface AuthService {
    @POST("api/Auth/register")
    suspend fun register(@Body req: RegisterRequest): AuthResponse

    @POST("api/Auth/login")
    suspend fun login(@Body req: LoginRequest): AuthResponse

    @POST("api/Auth/refresh")
    suspend fun refresh(@Body req: RefreshRequest): AuthResponse

    @GET("api/Auth/me")
    suspend fun me(): UserDto

    // Debug endpoints
    @POST("api/Auth/validate-token")
    suspend fun validateToken(@Body req: ValidateTokenRequest): ValidateTokenResponse

    @GET("api/Auth/debug-headers")
    suspend fun debugHeaders(): DebugHeadersResponse
}

// ---- OkHttp JWT Interceptor & Authenticator ----

private class TokenInterceptor : Interceptor {
    companion object {
        private const val TAG = "TokenInterceptor"
        // Custom header name - some hosts strip "Authorization" header
        const val AUTH_HEADER = "X-Auth-Token"
    }
    
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val original = chain.request()
        val token = SessionManager.accessToken()
        android.util.Log.d(TAG, "Request to: ${original.url}")
        android.util.Log.d(TAG, "Token available: ${token.isNotBlank()}, length: ${token.length}")
        
        val req = if (token.isNotBlank()) {
            android.util.Log.d(TAG, "Adding auth headers with token: ${token.take(20)}...")
            original.newBuilder()
                // Send both headers - standard and custom
                .header("Authorization", "Bearer $token")
                .header(AUTH_HEADER, token)
                .build()
        } else {
            android.util.Log.w(TAG, "No token available, sending request without Authorization header")
            original
        }
        
        val response = chain.proceed(req)
        android.util.Log.d(TAG, "Response code: ${response.code} for ${original.url}")
        
        if (response.code == 401) {
            android.util.Log.e(TAG, "401 Unauthorized received! Token was: ${if (token.isNotBlank()) token.take(30) + "..." else "EMPTY"}")
        }
        
        return response
    }
}

private class TokenAuthenticator : Authenticator {
    companion object {
        private const val TAG = "TokenAuthenticator"
    }
    
    override fun authenticate(route: Route?, response: okhttp3.Response): okhttp3.Request? {
        android.util.Log.d(TAG, "authenticate() called for: ${response.request.url}")
        
        // Avoid infinite loops
        if (responseCount(response) >= 2) {
            android.util.Log.w(TAG, "Too many auth retries, giving up")
            return null
        }

        val refresh = SessionManager.refreshToken()
        if (refresh.isBlank()) {
            android.util.Log.w(TAG, "No refresh token available")
            return null
        }

        android.util.Log.d(TAG, "Attempting token refresh...")

        // Create a plain client without authenticator to perform refresh
        val logging = HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }
        val client = OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor(logging)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(BuildConfig.BASE_URL)
            .addConverterFactory(GsonConverterFactory.create())
            .client(client)
            .build()
        val authApi = retrofit.create(AuthService::class.java)

        return try {
            val authResp = runBlocking { authApi.refresh(RefreshRequest(refresh)) }
            android.util.Log.d(TAG, "Token refresh successful! New token length: ${authResp.accessToken.length}")
            // Save new tokens
            runBlocking { SessionManager.saveTokens(authResp.accessToken, authResp.refreshToken) }
            // Retry original request with new access token
            response.request.newBuilder()
                .header("Authorization", "Bearer ${authResp.accessToken}")
                .build()
        } catch (e: Exception) {
            android.util.Log.e(TAG, "Token refresh failed: ${e.message}")
            // Refresh failed -> clear tokens, require login
            runBlocking { SessionManager.clear() }
            null
        }
    }

    private fun responseCount(response: okhttp3.Response): Int {
        var result = 1
        var r = response.priorResponse
        while (r != null) {
            result++
            r = r.priorResponse
        }
        return result
    }
}

object ApiClient {
    private val gson = Gson()

    private val logging = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BODY
    }

    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
        .addInterceptor(logging)
        .addInterceptor(TokenInterceptor())
        .authenticator(TokenAuthenticator())
        .build()

    private val retrofit: Retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.BASE_URL)
        .addConverterFactory(GsonConverterFactory.create())
        .client(okHttp)
        .build()

    val service: ApiService by lazy { retrofit.create(ApiService::class.java) }
    val auth: AuthService by lazy { retrofit.create(AuthService::class.java) }

    fun parseError(body: String?): AssistantResponse? {
        return try { gson.fromJson(body, AssistantResponse::class.java) } catch (_: Exception) { null }
    }

    fun parseSessionError(body: String?): SessionMessageResponse? {
        return try { gson.fromJson(body, SessionMessageResponse::class.java) } catch (_: Exception) { null }
    }
}
