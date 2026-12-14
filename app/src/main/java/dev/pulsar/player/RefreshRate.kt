package dev.pulsar.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

internal fun preferredRate(width: Int, height: Int, modes: List<Triple<Int, Int, Float>>): Float =
    modes.asSequence()
        .filter { it.first == width && it.second == height }
        .map { it.third }
        .filter { it.isFinite() && it > 60.5f }
        .maxOrNull() ?: 0f

@Composable
internal fun DisplayPreference(activity: ComponentActivity, enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(activity, view, enabled) {
        val window = activity.window
        val power = activity.getSystemService(PowerManager::class.java)
        val displays = activity.getSystemService(DisplayManager::class.java)
        var appliedRate = -1f
        var appliedFrameRate = 0f

        fun resetRate() {
            if (window.attributes.preferredRefreshRate != 0f) {
                window.attributes = window.attributes.apply { preferredRefreshRate = 0f }
            }
            if (Build.VERSION.SDK_INT >= 35 && view.requestedFrameRate != View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT) {
                view.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
            }
            appliedRate = 0f
            appliedFrameRate = if (Build.VERSION.SDK_INT >= 35) View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT else 0f
        }

        fun applyRate(resumed: Boolean) {
            val display = view.display
            val mode = display?.mode
            val hz = if (
                enabled && resumed && view.hasWindowFocus() && power?.isPowerSaveMode != true && mode != null
            ) {
                preferredRate(
                    mode.physicalWidth,
                    mode.physicalHeight,
                    display.supportedModes.map { Triple(it.physicalWidth, it.physicalHeight, it.refreshRate) }
                )
            } else 0f
            if (hz == 0f) {
                resetRate()
                return
            }
            if (appliedRate != hz && window.attributes.preferredRefreshRate != hz) {
                window.attributes = window.attributes.apply { preferredRefreshRate = hz }
            }
            if (Build.VERSION.SDK_INT >= 35 && appliedFrameRate != hz && view.requestedFrameRate != hz) {
                view.requestedFrameRate = hz
                appliedFrameRate = hz
            }
            appliedRate = hz
        }

        var resumed = activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            resumed = event.targetState.isAtLeast(Lifecycle.State.RESUMED)
            applyRate(resumed)
        }
        val focusListener = android.view.ViewTreeObserver.OnWindowFocusChangeListener { applyRate(resumed) }
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) {}
            override fun onDisplayRemoved(displayId: Int) {}
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == view.display?.displayId) applyRate(resumed)
            }
        }
        val powerReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) applyRate(resumed)
            }
        }

        activity.lifecycle.addObserver(lifecycleObserver)
        view.viewTreeObserver.addOnWindowFocusChangeListener(focusListener)
        displays?.registerDisplayListener(displayListener, view.handler)
        ContextCompat.registerReceiver(
            activity,
            powerReceiver,
            IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        applyRate(resumed)

        onDispose {
            activity.lifecycle.removeObserver(lifecycleObserver)
            if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focusListener)
            displays?.unregisterDisplayListener(displayListener)
            try {
                activity.unregisterReceiver(powerReceiver)
            } catch (_: Exception) {
            }
            resetRate()
        }
    }
}
