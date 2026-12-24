package com.floatheads.app.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.floatheads.app.R
import com.floatheads.app.data.BubbleItem
import com.floatheads.app.data.BubbleRepository
import com.floatheads.app.data.BubbleSize
import com.floatheads.app.databinding.ActivityMainBinding
import com.floatheads.app.overlay.FloatingBubbleService
import com.floatheads.app.util.UiUtils
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: BubbleRepository
    private lateinit var adapter: ShortcutAdapter

    private val overlayPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            refreshUiState()
        }

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshUiState()
        }

    private val serviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshUiState()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = BubbleRepository(this)
        setupRecyclerView()
        setupControls()
        loadSettingsIntoUi()
        refreshUiState()
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(FloatingBubbleService.BROADCAST_STATE_CHANGED)
        ContextCompat.registerReceiver(
            this,
            serviceStateReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onResume() {
        super.onResume()
        refreshShortcuts()
        refreshUiState()
    }

    override fun onStop() {
        runCatching { unregisterReceiver(serviceStateReceiver) }
        super.onStop()
    }

    private fun setupRecyclerView() {
        adapter = ShortcutAdapter(
            onLaunch = { item -> launchSingleBubble(item) },
            onToggleEnabled = { item, enabled ->
                repository.toggleShortcut(item.id, enabled)
                refreshShortcuts()
                FloatingBubbleService.refresh(this)
            },
            onEdit = { item ->
                AddShortcutDialog.show(this, existing = item) { updated ->
                    repository.upsertShortcut(updated)
                    refreshShortcuts()
                    FloatingBubbleService.refresh(this)
                }
            },
            onDelete = { item ->
                MaterialAlertDialogBuilder(this)
                    .setTitle("Delete ${item.title}?")
                    .setMessage("This removes the shortcut from your floating bubbles.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        repository.deleteShortcut(item.id)
                        refreshShortcuts()
                        FloatingBubbleService.refresh(this)
                    }
                    .show()
            }
        )
        binding.shortcutsRecycler.layoutManager = LinearLayoutManager(this)
        binding.shortcutsRecycler.adapter = adapter
    }

    private fun setupControls() {
        binding.toggleBubbleButton.setOnClickListener {
            if (FloatingBubbleService.isRunning) {
                FloatingBubbleService.stop(this)
                binding.root.postDelayed({ refreshUiState() }, 180)
            } else {
                if (ensureOverlayPermission()) {
                    FloatingBubbleService.start(this)
                    binding.root.postDelayed({ refreshUiState() }, 220)
                }
            }
        }

        binding.grantOverlayButton.setOnClickListener {
            requestOverlayPermission()
        }

        binding.grantNotifButton.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        binding.addShortcutFab.setOnClickListener {
            AddShortcutDialog.show(this) { newItem ->
                repository.upsertShortcut(newItem)
                refreshShortcuts()
                FloatingBubbleService.refresh(this)
                Toast.makeText(this, "${newItem.title} added to bubbles", Toast.LENGTH_SHORT).show()
            }
        }

        binding.sizeChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val newSize = when (checkedIds.firstOrNull()) {
                R.id.chipSmall -> BubbleSize.SMALL
                R.id.chipLarge -> BubbleSize.LARGE
                else -> BubbleSize.MEDIUM
            }
            val updated = repository.getSettings().copy(bubbleSize = newSize)
            repository.saveSettings(updated)
            FloatingBubbleService.refresh(this)
        }

        binding.opacitySlider.addOnChangeListener { _, value, fromUser ->
            val pct = value.toInt()
            binding.opacityLabel.text = "$pct%"
            if (fromUser) {
                repository.saveSettings(repository.getSettings().copy(idleAlphaPercent = pct))
                FloatingBubbleService.refresh(this)
            }
        }

        binding.autoDimSwitch.setOnCheckedChangeListener { _, isChecked ->
            repository.saveSettings(repository.getSettings().copy(autoDimIdle = isChecked))
            FloatingBubbleService.refresh(this)
        }

        binding.desktopModeSwitch.setOnCheckedChangeListener { _, isChecked ->
            repository.saveSettings(repository.getSettings().copy(desktopMode = isChecked))
            FloatingBubbleService.refresh(this)
        }
    }

    private fun loadSettingsIntoUi() {
        val settings = repository.getSettings()
        when (settings.bubbleSize) {
            BubbleSize.SMALL -> binding.chipSmall.isChecked = true
            BubbleSize.MEDIUM -> binding.chipMedium.isChecked = true
            BubbleSize.LARGE -> binding.chipLarge.isChecked = true
        }
        binding.opacitySlider.value = settings.idleAlphaPercent.toFloat()
        binding.opacityLabel.text = "${settings.idleAlphaPercent}%"
        binding.autoDimSwitch.isChecked = settings.autoDimIdle
        binding.desktopModeSwitch.isChecked = settings.desktopMode
    }

    private fun refreshShortcuts() {
        adapter.submitList(repository.getShortcuts())
    }

    private fun refreshUiState() {
        val hasOverlay = Settings.canDrawOverlays(this)
        val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val hasNotif = !needsNotif ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        val running = FloatingBubbleService.isRunning

        // Overlay permission row
        if (hasOverlay) {
            binding.overlayPermStatus.text = "Granted"
            binding.grantOverlayButton.text = "Done"
            binding.grantOverlayButton.isEnabled = false
        } else {
            binding.overlayPermStatus.text = "Required to float chat heads"
            binding.grantOverlayButton.text = "Allow"
            binding.grantOverlayButton.isEnabled = true
        }

        // Notification permission row (Android 13+)
        binding.notifPermRow.visibility = if (needsNotif) View.VISIBLE else View.GONE
        if (hasNotif) {
            binding.notifPermStatus.text = "Granted"
            binding.grantNotifButton.text = "Done"
            binding.grantNotifButton.isEnabled = false
        } else {
            binding.notifPermStatus.text = "Shows quick Show/Hide controls"
            binding.grantNotifButton.text = "Allow"
            binding.grantNotifButton.isEnabled = true
        }

        // Hide permissions card once all required permissions are granted
        binding.permissionsCard.visibility = if (hasOverlay && hasNotif) View.GONE else View.VISIBLE

        // Hero status pill & CTA
        val statusColor = when {
            running -> ContextCompat.getColor(this, R.color.fh_success)
            !hasOverlay -> ContextCompat.getColor(this, R.color.fh_warning)
            else -> ContextCompat.getColor(this, R.color.fh_surface_elevated)
        }
        binding.statusPill.text = when {
            running -> "Active"
            !hasOverlay -> "Setup"
            else -> "Stopped"
        }
        binding.statusPill.background = UiUtils.createRoundedDrawable(
            colorInt = statusColor,
            cornerRadiusPx = UiUtils.dpToPx(this, 20).toFloat()
        )

        if (running) {
            binding.toggleBubbleButton.text = getString(R.string.stop_bubbles)
            binding.toggleBubbleButton.backgroundTintList =
                ContextCompat.getColorStateList(this, R.color.fh_danger)
            binding.heroTitle.text = "Bubble is floating on screen"
        } else {
            binding.toggleBubbleButton.text = getString(R.string.start_bubbles)
            binding.toggleBubbleButton.backgroundTintList =
                ContextCompat.getColorStateList(this, R.color.fh_primary)
            binding.heroTitle.text = "Float apps like Messenger"
        }
    }

    private fun launchSingleBubble(item: BubbleItem) {
        if (!ensureOverlayPermission()) return
        if (!item.enabled) {
            repository.toggleShortcut(item.id, true)
            refreshShortcuts()
        }
        FloatingBubbleService.openBubble(this, item.id)
        binding.root.postDelayed({ refreshUiState() }, 220)
    }

    private fun ensureOverlayPermission(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        MaterialAlertDialogBuilder(this)
            .setTitle("Allow Floating Bubbles")
            .setMessage("To display Messenger-style bubbles over other apps, enable \"Display over other apps\" for FloatHeads.")
            .setNegativeButton("Not now", null)
            .setPositiveButton("Open Settings") { _, _ -> requestOverlayPermission() }
            .show()
        return false
    }

    private fun requestOverlayPermission() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermissionLauncher.launch(intent)
    }
}
