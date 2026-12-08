package com.example.alerts

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import com.example.domain.model.AlertReason
import com.example.domain.model.DriverState
import com.example.domain.model.GeoPoint
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AlertFeedbackManager(private val context: Context) {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ttsReady = false

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale.US
                tts?.setSpeechRate(1.05f)
                ttsReady = true
            }
        }
    }

    fun triggerWarningFeedback(reason: AlertReason, warningCount: Int) {
        vibrateWarning()
        if (ttsReady) {
            val speech = reason.spokenPrompt.ifBlank {
                "WakeMate warning $warningCount of 3. Please stay alert."
            }
            tts?.speak(speech, TextToSpeech.QUEUE_FLUSH, null, "wakemate_warn_$warningCount")
        }
    }

    fun triggerAlarmFeedback(reason: AlertReason) {
        vibrateAlarmContinuous()
        if (ttsReady) {
            val detail = when (reason) {
                AlertReason.EYES_CLOSED -> "Prolonged eye closure detected."
                AlertReason.YAWNING -> "Severe drowsiness detected."
                AlertReason.HEAD_TILT -> "Driver distraction detected."
                else -> "Driver fatigue critical."
            }
            tts?.speak(
                "WakeMate alarm! $detail Pull over immediately and tap acknowledge.",
                TextToSpeech.QUEUE_FLUSH,
                null,
                "wakemate_alarm"
            )
        }
    }

    fun stopAlarmFeedback() {
        runCatching { vibrator?.cancel() }
        runCatching { tts?.stop() }
    }

    private fun vibrateWarning() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0, 180, 100, 220)
                val amps = intArrayOf(0, 200, 0, 255)
                vib.vibrate(VibrationEffect.createWaveform(timings, amps, -1))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(longArrayOf(0, 180, 100, 220), -1)
            }
        }
    }

    private fun vibrateAlarmContinuous() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val timings = longArrayOf(0, 400, 200, 400, 200)
                val amps = intArrayOf(0, 255, 0, 255, 0)
                vib.vibrate(VibrationEffect.createWaveform(timings, amps, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(longArrayOf(0, 400, 200, 400, 200), 0)
            }
        }
    }

    fun release() {
        stopAlarmFeedback()
        runCatching { tts?.shutdown() }
        tts = null
    }
}

object SosDispatcher {

    fun buildSosMessage(state: DriverState, location: GeoPoint?, nowMs: Long = System.currentTimeMillis()): String {
        val timeFormatted = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))
        val locationLink = if (location != null) {
            String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", location.lat, location.lng)
        } else {
            "GPS_Acquiring"
        }
        return "SOS! WakeMate Alert [State: ${state.wireProtocol}]. Driver needs help. Live Location: $locationLink (Time: $timeFormatted)"
    }

    /**
     * Primary SOS channel: Opens WhatsApp https://wa.me/<digits>?text=<encoded>
     * Returns true if an activity handled the intent, false if WhatsApp/browser is unavailable.
     */
    fun launchWhatsApp(context: Context, phoneNumber: String, message: String): Boolean {
        val digitsOnly = phoneNumber.filter { it.isDigit() }
        if (digitsOnly.isEmpty()) return false
        val encoded = URLEncoder.encode(message, "UTF-8")
        val uri = Uri.parse("https://wa.me/$digitsOnly?text=$encoded")
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Instant offline fallback: Opens native SMS composer with recipient and pre-filled SOS body.
     */
    fun launchSmsFallback(context: Context, phoneNumber: String, message: String): Boolean {
        val cleaned = phoneNumber.filter { it.isDigit() || it == '+' }
        if (cleaned.isEmpty()) return false
        val smsUri = Uri.parse("smsto:$cleaned")
        val intent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
            putExtra("sms_body", message)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    /**
     * Opens Google Maps turn-by-turn driving navigation with fallback to generic geo: URI.
     */
    fun launchTurnByTurnNavigation(context: Context, lat: Double, lng: Double, label: String): Boolean {
        val navUri = Uri.parse(String.format(Locale.US, "google.navigation:q=%.6f,%.6f&mode=d", lat, lng))
        val navIntent = Intent(Intent.ACTION_VIEW, navUri).apply {
            setPackage("com.google.android.apps.maps")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(navIntent); true }.getOrDefault(false)) {
            return true
        }
        val encodedLabel = Uri.encode(label)
        val geoUri = Uri.parse(String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", lat, lng, lat, lng, encodedLabel))
        val geoIntent = Intent(Intent.ACTION_VIEW, geoUri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(geoIntent)
            true
        }.getOrDefault(false)
    }
}
