package io.github.rudicilibrasi.pianotrainer.audio

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SpeakerState { Idle, Speaking, Error }

/** Reads text aloud with the device's own text-to-speech voice. */
interface Speaker {
    val state: StateFlow<SpeakerState>

    /**
     * Reads [sentences] in order, replacing anything still being read. If the device can't speak
     * English, [state] becomes [SpeakerState.Error].
     */
    fun speak(sentences: List<String>)

    /** Stops reading and clears any error, e.g. when leaving the screen or playing a recording. */
    fun stop()
}

/** A speaker that says nothing, for previews and tests. */
class SilentSpeaker : Speaker {
    override val state: StateFlow<SpeakerState> = MutableStateFlow(SpeakerState.Idle).asStateFlow()
    override fun speak(sentences: List<String>) {}
    override fun stop() {}
}
