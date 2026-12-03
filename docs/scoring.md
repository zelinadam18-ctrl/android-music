# Phrase scoring

How one attempt at a phrase becomes a whole-number score from 0 to 100 (spec §11). The code is in `core/src/commonMain/kotlin/.../core/scoring/`: `Aligner` (alignment), `Timing` (timing and tempo) and `PhraseScorer` (the formula). The formula is checked against a [teacher's rubric](#the-rubric) by `ScoringRubricTest`.

## The formula

```
quality = 40
        + 15 × order accuracy
        + 30 × timing accuracy
        + 15 × tempo accuracy            (40 to 100)

raw     = note accuracy^1.5 × quality

score   = raw rounded once, half up, to a whole number
```

Each accuracy is a number from 0 to 1, so `raw` runs from 0 to 100.

| Component | Weight | What it measures |
|---|---|---|
| Note accuracy | gates everything | Did the student play the right notes? |
| (base) | 40 | Credit for playing the notes at all |
| Order accuracy | 15 | Did they play them in the right order? |
| Timing accuracy | 30 | Were the notes in rhythm? |
| Tempo accuracy | 15 | Was the overall speed close to the reference? |

Two ideas shape it:

- **Notes gate everything.** Rhythm, tempo and order can only be earned on notes that were played. Stopping halfway through can't collect full rhythm credit for the half that was played.
- **Each wrong note costs more than its share** (the power of 1.5). A phrase is a unit: with one note in seven wrong it isn't "86% good", it's a good try that needs another go. One wrong note lands around 80, two around 60, half the phrase around 40.

## Step 1: alignment

The detected notes are aligned to the phrase's notes with edit-distance dynamic programming (Needleman–Wunsch style). Each step is one of:

- **correct**: the expected note was played;
- **wrong**: a different note, or one that couldn't be identified reliably, was played in its place;
- **missed**: the expected note wasn't played;
- **extra**: a note was played that isn't in the phrase.

Wrong, missed and extra notes cost 1 each. **The right note in the wrong octave** (C5 for C4) costs ½: it shows up as a wrong note marked `octave`. The alignment with the lowest total cost wins. Among equally cheap alignments, the one with the most correct notes (an octave error counting half) wins, and any remaining tie is broken the same way every time.

Alignment uses the **order** of the notes, not their absolute times, so a student who plays slower or faster still lines up note for note. Notes the detector marked **uncertain** can be aligned but never count as correct.

## Step 2: the components

**Note accuracy** = (correct + ½ × octave errors − ½ × extra) ÷ expected notes, clamped to 0–1.
Wrong and missed notes aren't correct, so they lower it directly; the right note in the wrong octave counts half; each extra note costs half a note.

**Order accuracy** = (correct + octave errors) ÷ the notes that would be correct if order didn't matter (0 if none of the expected note names were played).
The second number counts each reliably detected note whose note name (C, D♯, …, ignoring the octave) is still unused among the expected notes. Playing all the right notes in the wrong order keeps it high while the order-aware correct count drops, so **wrong order can never score 100**. Reversing a five-note phrase gives an order accuracy of 1/5.

**Timing accuracy.** Over the correct notes and the octave errors, fit `userTime = a × expectedTime + b` by least squares. `a` is the tempo ratio (above 1 is slower) and `b` is when the student started. Each correct note's distance from that line, in beats at the student's own tempo, is its timing deviation. Removing the fit first means playing evenly slower, or starting a few seconds into the recording, costs nothing here.

| Deviation | Penalty |
|---|---|
| up to ±⅒ beat | none |
| between ⅒ and ¼ beat | rises linearly |
| ±¼ beat or more | full |

A tenth of a beat (67 ms at 90 bpm) covers normal human and detection jitter; a quarter of a beat early or late is clearly audible.

Timing accuracy = 1 − the average penalty. The spread (standard deviation) of the deviations is kept as a measure of rhythm consistency, for feedback.

**Tempo accuracy** compares `a` with 1:

| Tempo | Penalty |
|---|---|
| within ±15% of the reference | none |
| between 15% and 50% off | rises linearly |
| 50% or more off | full |

With fewer than two timed notes there's nothing to fit, so timing and tempo accuracy are both 0.

## Step 3: rounding once

`raw` is kept as a decimal and rounded **once**, half up, to a whole number. That whole number is what the student sees, what is stored, and what is compared with the thresholds: **50** unlocks the next phrase and **90** counts toward the song's star.

| raw | score | unlocks? |
|---|---|---|
| 49.4 | 49 | no |
| 49.5 | 50 | yes |
| 89.4 | 89 | (below 90) |
| 89.5 | 90 | (90 or more) |

## Examples

For a five-note phrase played at the reference tempo:

| Performance | Note | Order | Timing | Tempo | Score |
|---|---|---|---|---|---|
| Perfect | 1.0 | 1.0 | 1.0 | 1.0 | 100 |
| One note in the wrong octave | 0.9 | 1.0 | 1.0 | 1.0 | 85 |
| One wrong note | 0.8 | 1.0 | 1.0 | 1.0 | 72 |
| Perfect, but at half speed | 1.0 | 1.0 | 1.0 | 0.0 | 85 |
| Stopped after three notes | 0.6 | 1.0 | 1.0 | 1.0 | 46 |
| Whole phrase an octave up | 0.5 | 1.0 | 1.0 | 1.0 | 35 |
| All notes, reversed | 0.2 | 0.2 | 0.0 | 0.0 | 4 |
| Nothing played | 0.0 | 0.0 | 0.0 | 0.0 | 0 |

The score is deterministic: the same expected notes and detected notes always give the same score.

## The rubric

What a fair piano teacher would give a beginner, for three phrases with different rhythms (Twinkle 1: quarters and a half note; Ode to Joy 1: eight quarters; Happy Birthday 1: a dotted-eighth and sixteenth pickup in 3/4). `ScoringRubricTest` renders each performance with the app's piano tone plus phone-recording flaws (room noise, ±20 cent detune, ±40 ms onset jitter, a faint octave-down partial at −28 dB that fades slowly), runs it through the real analyzer and scorer, and checks that every score lands in range.

Guiding lines: **90+** is star quality, so no clear mistake. **50** unlocks the next phrase, so a recognisable attempt at the whole phrase with a couple of slips. Below 50: try again.

| Performance | Rubric | Before (T / O / B) | After (T / O / B) |
|---|---|---|---|
| Perfect | 95–100 | 100 / 100 / 100 | 100 / 100 / 100 |
| Perfect, phone recording | 92–100 | 100 / 100 / 100 | 100 / 100 / 100 |
| 15% slower / faster | 90–100 | 100 / 100 / 100 | 100 / 100 / 100 |
| 30% slower | 85–98 | 94 / 93 / 94 | 94 / 93 / 94 |
| Rubato (slows 20%) | 85–100 | 100 / 100 / 100 | 100 / 99 / 100 |
| A 1-beat hesitation mid-phrase | 65–92 | 94 / 94 / 90 | 83 / 83 / 82 |
| Uneven rhythm (up to ±0.3 beat) | 55–90 | 98 / 93 / 90 | 90 / 76 / 68 |
| One wrong note | 65–89 | 94 / 94 / 93 | 79 / 82 / 76 |
| Two wrong notes | 40–75 | 84 / 89 / 85 | 59 / 65 / 54 |
| One missed note | 65–89 | 94 / 94 / 93 | 79 / 82 / 76 |
| One extra note | 75–93 | 97 / 97 / 96 | 89 / 91 / 88 |
| Two neighbouring notes swapped | 45–85 | 82 / 84 / 78 | 59 / 63 / 50 |
| Last note an octave up | 75–92 | 94 / 94 / 93 | 89 / 91 / 88 |
| Whole phrase an octave up | 20–49 | 0 / 0 / 0 | 35 / 35 / 35 |
| Stopped halfway | 10–49 | 81 / 78 / 78 | 43 / 35 / 35 |
| Played the next phrase instead | 0–55 | 0 / 43 / 79 | 0 / 7 / 53 |
| Random notes | 0–35 | 16 / 54 / 0 | 10 / 9 / 0 |
| Room noise only | 0–5 | 0 / 0 / 0 | 0 / 0 / 0 |

T = Twinkle 1, O = Ode to Joy 1, B = Happy Birthday 1. Happy Birthday's first two phrases share four of their six notes, so playing the second for the first scores like two wrong notes. "Before" is the previous formula (45 × notes + 20 × order + 20 × timing + 15 × tempo, timing penalty from ⅛ to ½ beat, no octave credit).

Scores stored before this change keep their old meaning; old attempts aren't rescored.
