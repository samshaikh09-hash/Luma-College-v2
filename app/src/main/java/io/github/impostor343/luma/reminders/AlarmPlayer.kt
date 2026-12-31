package io.github.impostor343.luma.reminders

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

data class AlarmTone(val title: String, val uri: String)

/**
 * Plays the alarm part of a reminder: a read-aloud of the task title, a system tone,
 * or vibration only. Notifications stay as they were; this only adds the alarm.
 */
object AlarmPlayer {
    const val MODE_NONE = "NONE"
    const val MODE_READ_ALOUD = "READ_ALOUD"
    const val MODE_VIBRATE_ONLY = "VIBRATE_ONLY"
    const val MODE_TONE = "TONE"

    private const val TONE_STOP_MS = 10_000L
    private const val SPEECH_STOP_MS = 20_000L

    private val handler = Handler(Looper.getMainLooper())
    private var ringtone: Ringtone? = null
    private var tts: TextToSpeech? = null

    /** All system alarm, notification and ringtone sounds on the phone. */
    fun listTones(context: Context): List<AlarmTone> {
        val out = mutableListOf<AlarmTone>()
        runCatching {
            val manager = RingtoneManager(context)
            manager.setType(RingtoneManager.TYPE_ALL)
            manager.cursor.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(RingtoneManager.TITLE_COLUMN_INDEX).orEmpty()
                    val uri = manager.getRingtoneUri(cursor.position).toString()
                    out.add(AlarmTone(title, uri))
                }
            }
        }
        return out
    }

    fun play(context: Context, mode: String, toneUri: String, title: String) {
        when (mode) {
            MODE_READ_ALOUD -> readAloud(context, title)
            MODE_VIBRATE_ONLY -> vibrate(context)
            MODE_TONE -> playTone(context, toneUri)
            else -> Unit
        }
    }

    fun stopAll() {
        stopTone()
        shutdownSpeech()
    }

    private fun playTone(context: Context, toneUri: String) {
        stopTone()
        runCatching {
            val uri = if (toneUri.isNotBlank()) Uri.parse(toneUri)
            else RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            val r = RingtoneManager.getRingtone(context, uri) ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                r.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            } else {
                @Suppress("DEPRECATION")
                r.streamType = AudioManager.STREAM_ALARM
            }
            ringtone = r
            r.play()
            handler.postDelayed(stopToneRunnable, TONE_STOP_MS)
        }.onFailure {
            if (toneUri.isNotBlank()) playTone(context, "")
        }
    }

    private fun stopTone() {
        handler.removeCallbacks(stopToneRunnable)
        runCatching { ringtone?.stop() }
        ringtone = null
    }

    private val stopToneRunnable = Runnable { stopTone() }

    private fun readAloud(context: Context, title: String) {
        shutdownSpeech()
        val text = "Reminder. $title"
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                val engine = tts ?: return@TextToSpeech
                if (status != TextToSpeech.SUCCESS) {
                    shutdownSpeech()
                    return@TextToSpeech
                }
                engine.language = Locale.getDefault()
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { handler.post { shutdownSpeech() } }
                    override fun onError(utteranceId: String?) { handler.post { shutdownSpeech() } }
                })
                val params = Bundle().apply {
                    putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_ALARM)
                }
                engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "luma_reminder")
            }
            handler.postDelayed({ shutdownSpeech() }, SPEECH_STOP_MS)
        }.onFailure { shutdownSpeech() }
    }

    private fun shutdownSpeech() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }

    private fun vibrate(context: Context) {
        runCatching {
            val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 600, 400, 600, 400, 800), -1))
            }
        }
    }
}
