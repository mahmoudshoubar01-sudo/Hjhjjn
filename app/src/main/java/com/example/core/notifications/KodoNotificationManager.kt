package com.example.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

enum class KodoNotificationCategory(val channelId: String, val label: String) {
    BUILD("kodo_builds", "Builds & Tests"),
    AGENT("kodo_agent", "Agent & Tasks"),
    DOWNLOAD("kodo_downloads", "Downloads & Models"),
}

data class KodoNotificationItem(
    val id: String = UUID.randomUUID().toString(),
    val category: KodoNotificationCategory,
    val title: String,
    val message: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
)

class KodoNotificationManager(private val context: Context) {

    private val idCounter = AtomicInteger(2000)
    private val _history = MutableStateFlow<List<KodoNotificationItem>>(emptyList())
    val history: StateFlow<List<KodoNotificationItem>> = _history.asStateFlow()

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java) ?: return
        val channels = listOf(
            NotificationChannel(
                KodoNotificationCategory.BUILD.channelId,
                context.getString(R.string.notifications_channel_builds),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Build, compilation, test, and quality report updates." },
            NotificationChannel(
                KodoNotificationCategory.AGENT.channelId,
                context.getString(R.string.notifications_channel_agent),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = "Live AI agent tasks, approvals, and self-repair completions." },
            NotificationChannel(
                KodoNotificationCategory.DOWNLOAD.channelId,
                context.getString(R.string.notifications_channel_downloads),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = "Local GGUF model imports and SDK component downloads." },
        )
        channels.forEach { mgr.createNotificationChannel(it) }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notify(
        category: KodoNotificationCategory,
        title: String,
        message: String,
    ) {
        val item = KodoNotificationItem(category = category, title = title, message = message)
        _history.update { (listOf(item) + it).take(50) }

        if (!hasNotificationPermission()) return
        val notification = NotificationCompat.Builder(context, category.channelId)
            .setSmallIcon(R.drawable.kodo_mark_mono)
            .setContentTitle(title)
            .setContentText(message)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(idCounter.getAndIncrement(), notification)
        }
    }

    fun markAllRead() {
        _history.update { list -> list.map { it.copy(isRead = true) } }
    }

    fun clearHistory() {
        _history.value = emptyList()
    }
}
