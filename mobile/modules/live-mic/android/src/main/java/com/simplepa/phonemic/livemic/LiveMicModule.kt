package com.simplepa.phonemic.livemic

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.simplepa.phonemic.LiveMic
import expo.modules.kotlin.functions.Queues
import expo.modules.kotlin.modules.Module
import expo.modules.kotlin.modules.ModuleDefinition

class LiveMicModule : Module() {
  private val ui = Handler(Looper.getMainLooper())
  private var audio: AudioManager? = null

  // Changed on the main thread, read from the JavaScript thread
  @Volatile private var session: LiveMic? = null
  @Volatile private var speaker: AudioDeviceInfo? = null
  private var sessionOutput: AudioDeviceInfo? = null

  private val focus = AudioManager.OnAudioFocusChangeListener { change ->
    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
      if (session != null) end("Another app took the sound")
    }
  }

  private val devices = object : AudioDeviceCallback() {
    override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = refresh()

    override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) {
      speaker = findSpeaker()
      // Never fall back to the phone's own speaker: it would howl
      if (session != null && removed.any { it.id == sessionOutput?.id }) end("Speaker disconnected")
      else refresh()
    }
  }

  override fun definition() = ModuleDefinition {
    Name("LiveMic")
    Events("onChange")

    OnCreate {
      val manager = appContext.reactContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
      audio = manager
      speaker = findSpeaker()
      manager?.registerAudioDeviceCallback(devices, ui)
    }

    OnDestroy {
      audio?.unregisterAudioDeviceCallback(devices)
      session?.finish()
      session = null
    }

    Function("speaker") { speaker?.productName?.toString() }
    Function("level") { (session?.level() ?: 0f).toDouble() }
    Function("health") { session?.health() ?: "" }

    Function("setLevels") { gain: Double, guard: Double ->
      session?.setGain(gain.toFloat())
      session?.setGuard(guard.toFloat())
    }

    AsyncFunction("start") { gain: Double, guard: Double ->
      start(gain.toFloat(), guard.toFloat())
    }.runOnQueue(Queues.MAIN)

    AsyncFunction("stop") {
      if (session != null) end("")
    }.runOnQueue(Queues.MAIN)
  }

  /** Returns "" when live, or a short reason to show. */
  private fun start(gain: Float, guard: Float): String {
    if (session != null) return ""
    val manager = audio ?: return "Sound not available"
    val out = findSpeaker() ?: return "Connect your speaker"
    @Suppress("DEPRECATION")
    val granted = manager.requestAudioFocus(focus, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
    if (granted != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return "Sound is busy. Try again"

    val mic = manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
      .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
    val rate = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
    val live = LiveMic(mic, out, rate, gain, guard) { ended, error ->
      ui.post { if (session === ended) end(error ?: "") }
    }
    sessionOutput = out
    session = live
    live.start()
    refresh()
    return ""
  }

  private fun end(reason: String) {
    session?.finish()
    session = null
    sessionOutput = null
    @Suppress("DEPRECATION")
    audio?.abandonAudioFocus(focus)
    send(reason)
  }

  private fun refresh() {
    speaker = findSpeaker()
    send("")
  }

  private fun send(reason: String) {
    sendEvent("onChange", mapOf("live" to (session != null), "reason" to reason))
  }

  private fun findSpeaker(): AudioDeviceInfo? =
    audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
      // 26 and 27 are the Bluetooth LE headset and speaker types on newer Android versions
      it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26 || it.type == 27
    }
}
