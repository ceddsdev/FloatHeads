package com.floatheads.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.floatheads.app.R
import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleRepository
import com.floatheads.app.ui.MainActivity

/**
 * Foreground overlay service that hosts the Messenger-style floating chat head bubble
 * and expandable multi-shortcut floating window over other apps.
 */
class FloatingBubbleService : Service() {

    private lateinit var repository: BubbleRepository
    private lateinit var windowManager: WindowManager
    private lateinit var bubbleManager: BubbleWindowManager
    private lateinit var panelView: ExpandedPanelView

    private var enabledShortcuts: List<BubbleItem> = emptyList()
    private var activeItem: BubbleItem? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        repository = BubbleRepository(this)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        bubbleManager = BubbleWindowManager(
            context = this,
            windowManager = windowManager,
            onBubbleTap = { expandPanel(activeItem) },
            onDismissDropped = { stopSelf() },
            onPositionSaved = { x, y -> repository.saveBubblePosition(x, y) }
        )

        panelView = ExpandedPanelView(
            context = this,
            windowManager = windowManager,
            getNoteText = { repository.getQuickNote() },
            saveNoteText = { repository.saveQuickNote(it) },
            onActiveBubbleChanged = { item ->
                activeItem = item
                repository.saveLastActiveBubbleId(item.id)
                bubbleManager.updateState(item, enabledShortcuts.size, repository.getSettings())
            },
            onMinimize = { collapseToBubble() },
            onOpenAppManager = { launchMainActivity() },
            onCloseAll = { stopSelf() }
        )

        createNotificationChannel()
        startForegroundCompat(buildNotification())
        reloadShortcutsAndSettings()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_PANEL -> {
                reloadShortcutsAndSettings()
                if (panelView.isShowing) {
                    collapseToBubble()
                } else {
                    expandPanel(activeItem)
                }
            }

            ACTION_OPEN_BUBBLE -> {
                val targetId = intent.getStringExtra(EXTRA_BUBBLE_ID)
                reloadShortcutsAndSettings(preferredId = targetId)
                expandPanel(activeItem)
            }

            ACTION_REFRESH -> {
                reloadShortcutsAndSettings()
                if (panelView.isShowing) {
                    panelView.updateData(enabledShortcuts, repository.getSettings())
                } else {
                    bubbleManager.updateState(activeItem, enabledShortcuts.size, repository.getSettings())
                }
            }

            else -> {
                val shouldMinimize = intent?.getBooleanExtra(EXTRA_START_MINIMIZED, false) ?: false
                reloadShortcutsAndSettings()
                if (shouldMinimize || repository.getSettings().startMinimized) {
                    collapseToBubble()
                } else {
                    bubbleManager.show(activeItem, enabledShortcuts.size, repository.getSettings())
                }
            }
        }

        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        bubbleManager.onConfigurationChanged()
        panelView.onConfigurationChanged()
    }

    override fun onDestroy() {
        isRunning = false
        panelView.destroy()
        bubbleManager.destroy()
        sendBroadcast(Intent(BROADCAST_STATE_CHANGED).setPackage(packageName))
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun reloadShortcutsAndSettings(preferredId: String? = null) {
        val settings = repository.getSettings()
        enabledShortcuts = repository.getEnabledShortcuts()
            .ifEmpty { repository.getShortcuts().take(1) }

        val targetId = preferredId ?: activeItem?.id ?: settings.lastActiveBubbleId
        activeItem = enabledShortcuts.firstOrNull { it.id == targetId } ?: enabledShortcuts.firstOrNull()
    }

    private fun expandPanel(item: BubbleItem?) {
        val target = item ?: enabledShortcuts.firstOrNull() ?: return
        activeItem = target
        bubbleManager.hideTemporarily()
        panelView.show(enabledShortcuts, target, repository.getSettings())
    }

    private fun collapseToBubble() {
        panelView.hide()
        bubbleManager.show(activeItem, enabledShortcuts.size, repository.getSettings())
    }

    private fun launchMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Floating Bubbles",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps your Messenger-style floating bubbles active"
                setShowBadge(false)
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingBubbleService::class.java).setAction(ACTION_TOGGLE_PANEL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, FloatingBubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bubble_notif)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Floating bubble is active · Tap to open controls")
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Show / Hide", toggleIntent)
            .addAction(0, "Close", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "float_heads_overlay_channel"
        private const val NOTIFICATION_ID = 4201

        const val ACTION_START = "com.floatheads.app.ACTION_START"
        const val ACTION_STOP = "com.floatheads.app.ACTION_STOP"
        const val ACTION_OPEN_BUBBLE = "com.floatheads.app.ACTION_OPEN_BUBBLE"
        const val ACTION_TOGGLE_PANEL = "com.floatheads.app.ACTION_TOGGLE_PANEL"
        const val ACTION_REFRESH = "com.floatheads.app.ACTION_REFRESH"
        const val EXTRA_BUBBLE_ID = "extra_bubble_id"
        const val EXTRA_START_MINIMIZED = "extra_start_minimized"
        const val BROADCAST_STATE_CHANGED = "com.floatheads.app.STATE_CHANGED"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context, startMinimized: Boolean = false) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_START_MINIMIZED, startMinimized)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun openBubble(context: Context, bubbleId: String) {
            val intent = Intent(context, FloatingBubbleService::class.java).apply {
                action = ACTION_OPEN_BUBBLE
                putExtra(EXTRA_BUBBLE_ID, bubbleId)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun refresh(context: Context) {
            if (!isRunning) return
            val intent = Intent(context, FloatingBubbleService::class.java).setAction(ACTION_REFRESH)
            context.startService(intent)
        }

        fun stop(context: Context) {
            if (!isRunning) return
            context.stopService(Intent(context, FloatingBubbleService::class.java))
        }
    }
}
