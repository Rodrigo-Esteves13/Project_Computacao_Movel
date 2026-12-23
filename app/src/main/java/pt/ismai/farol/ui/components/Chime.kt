package pt.ismai.farol.ui.components

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

private const val SAMPLE_RATE = 44_100
private const val BYTES_PER_SAMPLE = 2
private const val VOLUME = 0.45
/** A soft start, in seconds: a note that starts at full volume clicks. */
private const val ATTACK_S = 0.004
/** How fast a note fades: it is almost silent at the end of its duration. */
private const val DECAY = 5.0
private const val OVERTONE = 0.25
/** The output buffers some audio, so the player outlives the last sample a little. */
private const val TAIL_MS = 200L

/** One note of a chime: [hz] from [startMs], for [lengthMs]. */
internal class Note(val hz: Double, val startMs: Int, val lengthMs: Int)

/** The notes of each cue; a tick of a slider has no sound. */
internal fun notesFor(cue: Cue): List<Note> = when (cue) {
    Cue.TICK -> emptyList()
    Cue.TAP -> listOf(Note(1046.5, 0, 90))
    Cue.SUCCESS -> listOf(Note(659.3, 0, 160), Note(987.8, 90, 260))
    Cue.WARNING -> listOf(Note(587.3, 0, 160), Note(587.3, 170, 200))
    Cue.ERROR -> listOf(Note(392.0, 0, 200), Note(261.6, 150, 320))
}

/** The chime as 16-bit mono samples. */
internal fun render(notes: List<Note>): ShortArray {
    val totalMs = notes.maxOfOrNull { it.startMs + it.lengthMs } ?: return ShortArray(0)
    val mix = DoubleArray(totalMs * SAMPLE_RATE / 1000)
    for (note in notes) {
        val first = note.startMs * SAMPLE_RATE / 1000
        val count = note.lengthMs * SAMPLE_RATE / 1000
        for (i in 0 until min(count, mix.size - first)) {
            val t = i.toDouble() / SAMPLE_RATE
            val envelope = min(1.0, t / ATTACK_S) * exp(-DECAY * i / count)
            val angle = 2 * PI * note.hz * t
            mix[first + i] += envelope * (sin(angle) + OVERTONE * sin(2 * angle)) / (1 + OVERTONE)
        }
    }
    return ShortArray(mix.size) { (mix[it] * VOLUME).coerceIn(-1.0, 1.0).times(Short.MAX_VALUE).toInt().toShort() }
}

/** Plays [notes] at the media volume and returns when they end. */
internal suspend fun playChime(notes: List<Note>) {
    val samples = render(notes)
    if (samples.isEmpty()) return
    val track = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build(),
        )
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(samples.size * BYTES_PER_SAMPLE)
        .build()
    try {
        track.write(samples, 0, samples.size)
        track.play()
        delay(samples.size * 1000L / SAMPLE_RATE + TAIL_MS)
    } finally {
        track.release()
    }
}
