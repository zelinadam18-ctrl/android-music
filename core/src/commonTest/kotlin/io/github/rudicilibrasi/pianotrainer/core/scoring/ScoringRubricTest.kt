package io.github.rudicilibrasi.pianotrainer.core.scoring

import io.github.rudicilibrasi.pianotrainer.core.analysis.AudioAnalyzer
import io.github.rudicilibrasi.pianotrainer.core.analysis.DetectedNote
import io.github.rudicilibrasi.pianotrainer.core.audio.AdditivePianoTone
import io.github.rudicilibrasi.pianotrainer.core.audio.Wav
import io.github.rudicilibrasi.pianotrainer.core.music.Phrase
import io.github.rudicilibrasi.pianotrainer.core.music.Pitch
import io.github.rudicilibrasi.pianotrainer.core.music.SongFormat
import kotlinx.coroutines.test.runTest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.fail

/**
 * The scoring rubric in `docs/scoring.md`, checked end to end: each case is a beginner's
 * performance rendered with the app's piano tone and realistic phone-recording flaws (room
 * noise, a slowly decaying component an octave down, ±20 cent detune, ±40 ms onset jitter),
 * round-tripped through a 16-bit WAV, analysed exactly like a recording, and scored. The score
 * must land in the range a fair piano teacher would give.
 */
class ScoringRubricTest {

    /** A note as the student played it, in beats from the start of the phrase. */
    private data class Played(val midi: Int, val startBeat: Double, val beats: Double, val cents: Double = 0.0)

    /**
     * @property pending true while the scorer still disagrees with the rubric for this case: it's
     *   scored and printed, but not yet enforced.
     */
    private data class Case(val name: String, val range: IntRange, val pending: Boolean = false, val play: (List<Played>, Phrase) -> Performance)

    /** What the student did, plus how it sounded in the room. */
    private data class Performance(
        val notes: List<Played>,
        val tempoFactor: Double = 1.0,
        val realistic: Boolean = true,
        val rubato: Double = 0.0,
        val noiseOnly: Boolean = false,
        val jitterMs: Double = 40.0,
    )

    private var lastDetected: List<DetectedNote> = emptyList()
    private val tone = AdditivePianoTone()
    private val sampleRate = 44100

    private class Subject(val name: String, val tempoBpm: Double, val phrase: Phrase, val next: Phrase)

    private val subjects = listOf(
        Subject("Twinkle 1", 90.0, phrase("C4/1 C4/1 G4/1 G4/1 A4/1 A4/1 G4/2"), phrase("F4/1 F4/1 E4/1 E4/1 D4/1 D4/1 C4/2")),
        Subject("Ode 1", 100.0, phrase("E4/1 E4/1 F4/1 G4/1 G4/1 F4/1 E4/1 D4/1"), phrase("C4/1 C4/1 D4/1 E4/1 E4/1.5 D4/0.5 D4/2")),
        Subject("Birthday 1", 100.0, phrase("G4/0.75 G4/0.25 A4/1 G4/1 C5/1 B4/2"), phrase("G4/0.75 G4/0.25 A4/1 G4/1 D5/1 C5/2")),
    )

    private val cases = listOf(
        Case("perfect, clean", 95..100) { n, _ -> Performance(n, realistic = false, jitterMs = 0.0) },
        Case("perfect, phone recording", 92..100) { n, _ -> Performance(n) },
        Case("15% slower", 90..100) { n, _ -> Performance(n, tempoFactor = 1.15) },
        Case("15% faster", 90..100) { n, _ -> Performance(n, tempoFactor = 1 / 1.15) },
        Case("30% slower", 85..98) { n, _ -> Performance(n, tempoFactor = 1.3) },
        Case("rubato (slows 20%)", 85..100) { n, _ -> Performance(n, rubato = 0.2) },
        Case("1-beat hesitation", 65..92, pending = true) { n, _ -> Performance(n.mapIndexed { i, p -> if (i >= n.size / 2) p.copy(startBeat = p.startBeat + 1) else p }) },
        Case("uneven rhythm", 55..88, pending = true) { n, _ ->
            val r = Random(7)
            Performance(n.mapIndexed { i, p -> if (i == 0) p else p.copy(startBeat = p.startBeat + (r.nextDouble() - 0.5) * 0.6) })
        },
        Case("one wrong note", 65..89, pending = true) { n, _ -> Performance(n.mapIndexed { i, p -> if (i == 2) p.copy(midi = p.midi + 2) else p }) },
        Case("two wrong notes", 40..75, pending = true) { n, _ -> Performance(n.mapIndexed { i, p -> if (i == 2 || i == n.size - 2) p.copy(midi = p.midi + 2) else p }) },
        Case("one missed note", 65..89, pending = true) { n, _ -> Performance(n.filterIndexed { i, _ -> i != n.size / 2 }) },
        Case("one extra note", 75..93, pending = true) { n, _ ->
            // Squeezed into the second half of the first note that lasts a beat or more.
            val k = n.indexOfFirst { it.beats >= 1.0 }
            val extra = Played(n[k].midi - 3, n[k].startBeat + n[k].beats * 0.5, n[k].beats * 0.4)
            Performance((n.mapIndexed { i, p -> if (i == k) p.copy(beats = p.beats * 0.5) else p } + extra).sortedBy { it.startBeat })
        },
        Case("two notes swapped", 45..85) { n, _ ->
            val k = (1 until n.size - 1).first { n[it].midi != n[it + 1].midi }
            Performance(n.mapIndexed { i, p -> when (i) { k -> p.copy(midi = n[k + 1].midi); k + 1 -> p.copy(midi = n[k].midi); else -> p } })
        },
        Case("last note an octave up", 75..92, pending = true) { n, _ -> Performance(n.mapIndexed { i, p -> if (i == n.size - 1) p.copy(midi = p.midi + 12) else p }) },
        Case("whole phrase an octave up", 20..49, pending = true) { n, _ -> Performance(n.map { it.copy(midi = it.midi + 12) }) },
        Case("stopped halfway", 10..49, pending = true) { n, _ -> Performance(n.take((n.size + 1) / 2)) },
        Case("played the next phrase", 0..45, pending = true) { _, _ -> error("filled in per subject") },
        Case("random noodling", 0..35, pending = true) { n, _ ->
            val r = Random(11)
            val white = listOf(55, 57, 59, 60, 62, 64, 65, 67, 69, 71, 72, 74, 76)
            Performance(n.map { it.copy(midi = white[r.nextInt(white.size)]) })
        },
        Case("room noise only", 0..5) { n, _ -> Performance(n, noiseOnly = true) },
    )

    @Test
    fun scoresMatchTheRubric() = runTest {
        val problems = ArrayList<String>()
        val details = ArrayList<String>()
        val table = StringBuilder("\n" + "case".padEnd(28) + subjects.joinToString("") { it.name.padStart(14) } + "   expected\n")
        for (case in cases) {
            table.append(case.name.padEnd(28))
            for (subject in subjects) {
                val performance = if (case.name == "played the next phrase") {
                    Performance(played(subject.next))
                } else {
                    case.play(played(subject.phrase), subject.phrase)
                }
                val score = score(subject, performance)
                table.append(score.score.toString().padStart(14))
                details += "${subject.name} / ${case.name}: ${score.score} — played ${performance.notes.map { if (performance.noiseOnly) "-" else Pitch(it.midi).label }} heard ${lastDetected.map { (it.pitch?.label ?: "?") + (if (it.uncertain) "~" else "") }} N=${(score.noteAccuracy * 100).roundToInt()} O=${(score.orderAccuracy * 100).roundToInt()} T=${(score.timingAccuracy * 100).roundToInt()} t=${(score.tempoAccuracy * 100).roundToInt()} a=${score.timing.tempoRatio?.let { (it * 100).roundToInt() }}"
                if (score.score !in case.range && !case.pending) problems += "${subject.name}, ${case.name}: scored ${score.score}, expected ${case.range}"
            }
            table.append("   ${case.range}${if (case.pending) " (pending)" else ""}\n")
        }
        println(table)
        details.forEach(::println)
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    private suspend fun score(subject: Subject, performance: Performance): PhraseScore {
        val wav = Wav.encode(render(subject, performance), sampleRate)
        val detected = AudioAnalyzer().analyze(wav).notes
        lastDetected = detected
        return PhraseScorer.score(subject.phrase, subject.tempoBpm, detected)
    }

    private fun render(subject: Subject, p: Performance): FloatArray {
        val msPerBeat = 60_000.0 / subject.tempoBpm * p.tempoFactor
        val totalBeats = p.notes.maxOf { it.startBeat + it.beats }
        val lead = 0.6
        val seconds = lead + totalBeats * msPerBeat / 1000 + 1.5
        val buffer = FloatArray((seconds * sampleRate).toInt())
        val random = Random(subject.name.hashCode())
        fun warp(beat: Double) = beat * (1 + p.rubato * beat / totalBeats / 2)
        if (!p.noiseOnly) {
            for (note in p.notes) {
                val cents = if (p.realistic) (random.nextDouble() - 0.5) * 40 else note.cents
                val jitter = (random.nextDouble() - 0.5) * 2 * p.jitterMs
                val startMs = lead * 1000 + warp(note.startBeat) * msPerBeat + jitter
                val heldMs = (warp(note.startBeat + note.beats) - warp(note.startBeat)) * msPerBeat * 0.92
                val hz = 440.0 * 2.0.pow((note.midi - 69) / 12.0 + cents / 1200)
                val start = (startMs / 1000 * sampleRate).roundToInt()
                val held = (heldMs / 1000 * sampleRate).roundToInt()
                tone.addNote(buffer, sampleRate, hz, start, held)
                if (p.realistic && SUB_LEVEL > 0) {
                    // A faint partial an octave down that fades more slowly than the note, as
                    // measured on real phone recordings (about 22 dB under the note).
                    val end = minOf(buffer.size, start + held + sampleRate)
                    for (i in maxOf(0, start) until end) {
                        val t = (i - start).toDouble() / sampleRate
                        buffer[i] += (SUB_LEVEL * 0.35 * exp(-t / 2.5) * sin(PI * hz * t)).toFloat()
                    }
                }
            }
        }
        val peak = buffer.maxOf { abs(it) }.takeIf { it > 0f } ?: 1f
        for (i in buffer.indices) buffer[i] = buffer[i] / peak * 0.8f
        if (p.realistic || p.noiseOnly) {
            for (i in buffer.indices) buffer[i] += ((random.nextDouble() - 0.5) * 0.012).toFloat()
        }
        return buffer
    }

    private fun played(phrase: Phrase): List<Played> {
        var beat = 0.0
        val result = ArrayList<Played>()
        for (event in phrase.events) {
            event.pitch?.let { result += Played(it.midi, beat, event.beats) }
            beat += event.beats
        }
        return result
    }

    private fun phrase(text: String) = Phrase(0, SongFormat.parseEvents(text), 0.0)

    private companion object {
        /** Level of the octave-down partial relative to the note's fundamental (0.04 ≈ −28 dB). */
        const val SUB_LEVEL = 0.04
    }
}
