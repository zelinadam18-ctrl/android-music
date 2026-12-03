package io.github.rudicilibrasi.pianotrainer.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/**
 * Marks a screen title or section label as a heading, so TalkBack users can jump between sections
 * (#66). Use it on titles and labels that start a section, not on text inside a clickable row,
 * whose label is read as one item anyway.
 */
fun Modifier.asHeading(): Modifier = semantics { heading() }
