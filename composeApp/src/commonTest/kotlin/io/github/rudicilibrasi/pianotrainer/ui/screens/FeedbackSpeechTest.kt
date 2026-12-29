package io.github.rudicilibrasi.pianotrainer.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class FeedbackSpeechTest {

    @Test
    fun scoresNotesAndNoteNumbersAreWrittenAsTheyAreSaid() {
        assertEquals("You scored 76 out of 100. The next phrase is now unlocked.", FeedbackSpeech.spoken("You scored 76/100. The next phrase is now unlocked."))
        assertEquals("You missed E4, note 3.", FeedbackSpeech.spoken("You missed E4 (note 3)."))
        assertEquals("You added an extra F-sharp 4.", FeedbackSpeech.spoken("You added an extra F#4."))
        assertEquals(
            "You played C-sharp 5 where C-sharp 4 was expected, note 2: the right note, in the wrong octave.",
            FeedbackSpeech.spoken("You played C#5 where C#4 was expected (note 2): the right note, in the wrong octave."),
        )
    }

    @Test
    fun otherSentencesAreUnchanged() {
        listOf("Your rhythm was steady.", "You played about 20% slower than the reference.", "Notes 1 and 2 were swapped.")
            .forEach { assertEquals(it, FeedbackSpeech.spoken(it)) }
    }

    @Test
    fun headingsAreReadOnlyForSectionsWithFeedback() {
        assertEquals(
            listOf("Summary.", "What went well.", "Good.", "What to improve.", "Better."),
            FeedbackSpeech.of("Summary.", listOf("Good."), listOf("Better.")),
        )
        assertEquals(listOf("Summary.", "What to improve.", "Better."), FeedbackSpeech.of("Summary.", emptyList(), listOf("Better.")))
        assertEquals(listOf("Summary.", "What went well.", "Good."), FeedbackSpeech.of("Summary.", listOf("Good."), emptyList()))
    }
}
