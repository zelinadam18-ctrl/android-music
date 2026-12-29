package io.github.rudicilibrasi.pianotrainer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.core.content.ContextCompat
import io.github.rudicilibrasi.pianotrainer.audio.Speaker
import io.github.rudicilibrasi.pianotrainer.audio.SpeakerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Reads text with Android's built-in [TextToSpeech]. The engine starts on first use, then stays
 * for the life of the process. Like [AndroidAudioPlayer], it takes transient audio focus, and
 * stops if focus is lost or headphones are unplugged.
 *
 * Call it from the main thread. The engine's callbacks arrive on other threads, so they are posted
 * to the main thread too, and all the fields are only touched there.
 */
class AndroidSpeaker(context: Context) : Speaker {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener({ change -> if (change < 0) stop() }, main)
        .build()
    private val becomingNoisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) stop()
        }
    }
    private var noisyRegistered = false

    private val _state = MutableStateFlow(SpeakerState.Idle)
    override val state: StateFlow<SpeakerState> = _state.asStateFlow()

    private var engine: TextToSpeech? = null
    private var ready = false

    /** What to read once the engine has started. */
    private var pending: List<String>? = null

    /** The id of the last sentence being read; callbacks for any earlier reading are ignored. */
    private var lastUtterance: String? = null
    private var readings = 0

    override fun speak(sentences: List<String>) {
        stop()
        if (sentences.isEmpty()) return
        _state.value = SpeakerState.Speaking
        if (ready) {
            read(sentences)
        } else {
            pending = sentences
            // Posted, because the engine can report a failure before its constructor returns.
            if (engine == null) engine = TextToSpeech(appContext) { status -> main.post { onStarted(status) } }
        }
    }

    override fun stop() {
        pending = null
        lastUtterance = null
        if (ready) engine?.stop()
        release()
        _state.value = SpeakerState.Idle
    }

    private fun onStarted(status: Int) {
        val started = engine ?: return
        // The feedback is written in English, whatever language the phone uses.
        val locale = Locale.getDefault().takeIf { it.language == Locale.ENGLISH.language } ?: Locale.US
        if (status != TextToSpeech.SUCCESS || started.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) {
            // Drop the engine, so trying again works once a voice has been installed.
            started.shutdown()
            engine = null
            if (pending != null) fail()
            return
        }
        started.setAudioAttributes(attributes)
        started.setOnUtteranceProgressListener(listener)
        ready = true
        pending?.let {
            pending = null
            read(it)
        }
    }

    private fun read(sentences: List<String>) {
        val tts = engine ?: return fail()
        if (audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return fail()
        registerNoisyReceiver()
        readings++
        lastUtterance = "$readings:${sentences.lastIndex}"
        sentences.forEachIndexed { i, sentence ->
            if (tts.speak(sentence, TextToSpeech.QUEUE_ADD, null, "$readings:$i") != TextToSpeech.SUCCESS) {
                // The engine has died: start a new one next time.
                tts.shutdown()
                engine = null
                ready = false
                return fail()
            }
        }
    }

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String) {}

        override fun onDone(utteranceId: String) {
            main.post { if (utteranceId == lastUtterance) stop() }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String) = onError(utteranceId, TextToSpeech.ERROR)

        override fun onError(utteranceId: String, errorCode: Int) {
            main.post { if (utteranceId.substringBefore(':') == lastUtterance?.substringBefore(':')) fail() }
        }
    }

    private fun fail() {
        stop()
        _state.value = SpeakerState.Error
    }

    private fun registerNoisyReceiver() {
        if (noisyRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        ContextCompat.registerReceiver(appContext, becomingNoisy, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        noisyRegistered = true
    }

    private fun release() {
        audioManager.abandonAudioFocusRequest(focusRequest)
        if (noisyRegistered) {
            runCatching { appContext.unregisterReceiver(becomingNoisy) }
            noisyRegistered = false
        }
    }
}
