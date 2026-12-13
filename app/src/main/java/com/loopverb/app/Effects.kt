package com.loopverb.app

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.session.SessionCommand
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Custom session command the screen sends to change effects live while a slider moves. */
val EFFECTS_COMMAND = SessionCommand("com.loopverb.EFFECTS", Bundle.EMPTY)

/** MediaItem metadata extra: the preset a playlist plays this song with (absent/0 = song's own effects). */
const val PRESET_EXTRA = "presetId"

fun Song.effectsBundle() = Bundle().apply {
    putFloat("speed", speed); putFloat("boostDb", boostDb); putFloat("bassDb", bassDb)
    putFloat("reverbWet", reverbWet); putFloat("roomSize", roomSize); putInt("fadeMs", fadeMs)
    putFloat("pitchSemis", pitchSemis); putFloat("muffle", muffle); putFloat("pan8d", pan8d); putString("cuts", cuts)
    // Only when known: a stale copy without it must not clear the service's value.
    loudnessLufs?.let { putFloat("loudnessLufs", it) }
    putString("curves", curves)
}

/** Notification button: cycles loop off → all → one, same as the app's loop button. */
val LOOP_COMMAND = SessionCommand("com.loopverb.LOOP", Bundle.EMPTY)

/** Sleep timer: "minutes" (0 = off, -1 = at the end of this song). */
val SLEEP_COMMAND = SessionCommand("com.loopverb.SLEEP", Bundle.EMPTY)

/** A–B loop: "a"/"b" in song ms; both absent = clear. */
val AB_COMMAND = SessionCommand("com.loopverb.AB", Bundle.EMPTY)

/** Settings changed in the app: the service re-reads them. */
val SETTINGS_COMMAND = SessionCommand("com.loopverb.SETTINGS", Bundle.EMPTY)

/** Runs [EffectsDsp] inside ExoPlayer's audio pipeline (before its speed/pitch stage). */
class EffectsProcessor(private val dsp: EffectsDsp) : BaseAudioProcessor() {
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw UnhandledAudioFormatException(inputAudioFormat)
        dsp.configure(inputAudioFormat.sampleRate, inputAudioFormat.channelCount)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val out = replaceOutputBuffer(bytes)
        if (dsp.isNeutral) {
            out.put(inputBuffer).flip()
            return
        }
        val samples = bytes / 2
        if (scratch.size < samples) scratch = FloatArray(samples)
        for (i in 0 until samples) scratch[i] = inputBuffer.getShort() / 32768f
        dsp.process(scratch, samples / inputAudioFormat.channelCount)
        for (i in 0 until samples) out.putShort((scratch[i] * 32767f).roundToInt().coerceIn(-32768, 32767).toShort())
        out.flip()
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) = dsp.reset()
}
