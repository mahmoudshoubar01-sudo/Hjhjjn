package com.example.core.privacy

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

data class NetworkActivityEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestamp: Long = System.currentTimeMillis(),
    val target: String,
    val purpose: String,
    val allowed: Boolean,
    val detail: String,
)

/**
 * Enforces CodeForge IDE's strict local-first privacy policy:
 * offline mode is respected, zero hidden telemetry or background uploads occur,
 * and every optional network request is recorded for user inspection.
 */
class NetworkPrivacyMonitor(private val context: Context) {

    private val _offlineMode = MutableStateFlow(true)
    val offlineMode: StateFlow<Boolean> = _offlineMode.asStateFlow()

    private val _events = MutableStateFlow<List<NetworkActivityEntry>>(emptyList())
    val events: StateFlow<List<NetworkActivityEntry>> = _events.asStateFlow()

    fun setOfflineMode(enabled: Boolean) {
        _offlineMode.value = enabled
        record(
            target = "local-policy",
            purpose = if (enabled) "Offline Mode enabled" else "Optional network access allowed",
            allowed = true,
            detail = if (enabled) "All outbound connections blocked by policy." else "Only explicit user-triggered downloads/API calls permitted.",
        )
    }

    fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun checkAndRecordOutbound(target: String, purpose: String): Boolean {
        val allowed = !_offlineMode.value
        record(
            target = target,
            purpose = purpose,
            allowed = allowed,
            detail = if (allowed) "Permitted by user." else "Blocked: Offline Mode is active.",
        )
        return allowed
    }

    private fun record(target: String, purpose: String, allowed: Boolean, detail: String) {
        _events.update {
            (listOf(NetworkActivityEntry(target = target, purpose = purpose, allowed = allowed, detail = detail)) + it).take(50)
        }
    }

    fun clearEvents() {
        _events.value = emptyList()
    }
}
