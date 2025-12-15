package com.stilted.secretaryllm.network

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicReference

object SessionManager {
    private const val TAG = "SessionManager"
    private lateinit var store: TokenStore
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accessRef = AtomicReference("")
    private val refreshRef = AtomicReference("")
    @Volatile private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        store = TokenStore(context.applicationContext)
        
        // Block until initial tokens are loaded to avoid race condition
        runBlocking {
            val initial = store.tokensFlow.first()
            accessRef.set(initial.access)
            refreshRef.set(initial.refresh)
            Log.d(TAG, "Initial tokens loaded - access length: ${initial.access.length}, refresh length: ${initial.refresh.length}")
            if (initial.access.isNotBlank()) {
                Log.d(TAG, "Access token preview: ${initial.access.take(20)}...")
            }
        }
        
        // Continue listening for changes
        scope.launch {
            store.tokensFlow.collect { t ->
                accessRef.set(t.access)
                refreshRef.set(t.refresh)
                Log.d(TAG, "Tokens updated - access length: ${t.access.length}")
            }
        }
        initialized = true
    }

    fun accessToken(): String {
        val token = accessRef.get()
        Log.d(TAG, "accessToken() called - length: ${token.length}, blank: ${token.isBlank()}")
        return token
    }
    
    fun refreshToken(): String {
        val token = refreshRef.get()
        Log.d(TAG, "refreshToken() called - length: ${token.length}")
        return token
    }

    val tokensFlow: Flow<Tokens> get() = store.tokensFlow

    suspend fun saveTokens(access: String, refresh: String) {
        Log.d(TAG, "saveTokens() - access length: ${access.length}, refresh length: ${refresh.length}")
        // Also update in-memory refs immediately
        accessRef.set(access)
        refreshRef.set(refresh)
        store.saveTokens(access, refresh)
    }

    suspend fun clear() {
        Log.d(TAG, "clear() - clearing all tokens")
        accessRef.set("")
        refreshRef.set("")
        store.clear()
    }
}
