package io.github.rudicilibrasi.pianotrainer.ui.screens

/**
 * Turns the feedback on screen into sentences a text-to-speech voice reads naturally. It works on
 * the finished text, since that is what a saved attempt stores.
 */
object FeedbackSpeech {
    private val SCORE = Regex("""(\d+)/100\b""")
    private val SHARP = Regex("""\b([A-G])#(\d)\b""")
    private val NOTE_NUMBER = Regex(""" \(note (\d+)\)""")

    fun of(summary: String, wentWell: List<String>, toImprove: List<String>): List<String> = buildList {
        add(summary)
        if (wentWell.isNotEmpty()) add("What went well.")
        addAll(wentWell)
        if (toImprove.isNotEmpty()) add("What to improve.")
        addAll(toImprove)
    }.map(::spoken)

    /** "76/100" → "76 out of 100", "F#4" → "F-sharp 4", "E4 (note 3)" → "E4, note 3". */
    fun spoken(text: String): String = text
        .replace(SCORE, "$1 out of 100")
        .replace(SHARP, "$1-sharp $2")
        .replace(NOTE_NUMBER, ", note $1")
}
