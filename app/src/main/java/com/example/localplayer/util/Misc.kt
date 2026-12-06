package com.example.localplayer.util

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

/** Central switch that blocks every network request when Strict Offline Mode is on. */
object NetworkGuard {
    @Volatile var offline: Boolean = false
    fun check() {
        if (offline) throw IllegalStateException("Strict Offline Mode is enabled")
    }
}

data class BatteryState(val percent: Int, val charging: Boolean)

fun batteryFlow(context: Context): Flow<BatteryState> = callbackFlow {
    fun read(i: Intent?) {
        if (i == null) return
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        trySend(BatteryState(pct, charging))
    }
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = read(i)
    }
    read(
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    )
    awaitClose { context.unregisterReceiver(receiver) }
}.distinctUntilChanged()

enum class AudioRoute { SPEAKER, WIRED_JACK, USB_DAC, BLUETOOTH }

object AudioRoutes {
    private val usbTypes = setOf(
        AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY
    )
    private val wiredTypes = setOf(
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG
    )
    private val btTypes = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO
    )

    fun usbDevice(am: AudioManager): AudioDeviceInfo? =
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type in usbTypes }

    fun current(am: AudioManager): AudioRoute {
        val types = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        return when {
            types.any { it in usbTypes } -> AudioRoute.USB_DAC
            types.any { it in btTypes } -> AudioRoute.BLUETOOTH
            types.any { it in wiredTypes } -> AudioRoute.WIRED_JACK
            else -> AudioRoute.SPEAKER
        }
    }

    fun flow(context: Context): Flow<AudioRoute> = callbackFlow {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                trySend(current(am))
            }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                trySend(current(am))
            }
        }
        am.registerAudioDeviceCallback(cb, Handler(Looper.getMainLooper()))
        trySend(current(am))
        awaitClose { am.unregisterAudioDeviceCallback(cb) }
    }.distinctUntilChanged()
}

suspend fun accentFromBitmap(b: Bitmap): Color = withContext(Dispatchers.Default) {
    val p = Palette.from(b).maximumColorCount(16).generate()
    val fallback = 0xFF8AB4FF.toInt()
    var c = p.getVibrantColor(p.getLightVibrantColor(p.getDominantColor(fallback)))
    if (ColorUtils.calculateLuminance(c) < 0.3) {
        c = ColorUtils.blendARGB(c, android.graphics.Color.WHITE, 0.4f)
    }
    Color(c)
}
