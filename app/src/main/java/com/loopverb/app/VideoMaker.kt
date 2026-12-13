package com.loopverb.app

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Make video: the song with its effects as audio, and frames from [VideoRenderer] on top, saved to Movies/Loopverb.
 * Steps: bake the audio with ffmpeg (same as "Download MP3 with effects"), measure its beat, draw and hardware-encode
 * every frame, then put picture and sound together. Call off the main thread.
 */
object VideoMaker {
    class Cancelled : Exception("Cancelled")

    /** [onProgress] gets 0..1. [isCancelled] is checked every frame. Returns where the video was saved. */
    fun make(
        context: Context, song: Song, style: VideoStyle, normDb: Float,
        onProgress: (Float) -> Unit, isCancelled: () -> Boolean,
    ): String {
        Exporter.ensureFfmpeg(context)
        val work = File(context.cacheDir, "video-${System.nanoTime()}").apply { mkdirs() }
        try {
            onProgress(0f)
            // 1. Audio with every effect, cut and speed change, as AAC for the MP4.
            val audio = File(work, "audio.m4a")
            ffmpeg(context, listOf("-y", "-hide_banner", "-nostats", "-i", song.filePath, "-map", "0:a:0", "-vn",
                "-af", effectsFilter(song, normDb), "-c:a", "aac", "-b:a", "192k", audio.absolutePath))
            if (isCancelled()) throw Cancelled()
            // 2. The same audio as raw samples, to find the beat. 22 kHz mono is plenty for loudness and bass.
            val raw = File(work, "audio.f32")
            ffmpeg(context, listOf("-y", "-hide_banner", "-nostats", "-i", audio.absolutePath, "-ac", "1", "-ar", "22050", "-f", "f32le", raw.absolutePath))
            val pcm = readFloats(raw); raw.delete()
            if (pcm.isEmpty()) throw IOException("The song has no audio to make a video from.")
            val beat = analyzeBeat(pcm, 22050, VIDEO_FPS)
            val totalMs = pcm.size * 1000L / 22050
            onProgress(0.05f)

            // 3. Frames. Lyrics move with cuts and speed; untimed ones aren't shown (they couldn't follow the song).
            val timeline = EditTimeline(song.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE / 4, parseCuts(song.cuts), song.speed)
            val lyrics = timeline.lyrics(parseLrc(song.lyricsSynced))
            val cover = song.coverPath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
            val renderer = VideoRenderer(cover, song.title, song.artist, lyrics, totalMs, style)
            val silent = File(work, "picture.mp4")
            encode(renderer, beat, silent, { onProgress(0.05f + 0.9f * it) }, isCancelled)

            // 4. Picture + sound. Stream copy: quick, no quality loss.
            val out = File(work, "video.mp4")
            ffmpeg(context, listOf("-y", "-hide_banner", "-nostats", "-i", silent.absolutePath, "-i", audio.absolutePath,
                "-map", "0:v:0", "-map", "1:a:0", "-c", "copy", "-movflags", "+faststart", out.absolutePath))
            onProgress(1f)
            return Exporter.save(context, out, fileName(song.title, withEffects = false).removeSuffix(".mp3") + ".mp4", video = true)
        } finally {
            work.deleteRecursively()
        }
    }

    private fun ffmpeg(context: Context, args: List<String>) {
        val (ok, log) = Exporter.run(context, args)
        if (!ok) throw IOException(log.takeLast(400))
    }

    private fun readFloats(f: File): FloatArray {
        val bytes = f.readBytes()
        val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(fb.remaining()).also { fb.get(it) }
    }

    /** Draws every frame onto the hardware encoder's input surface and writes an H.264 MP4 without sound. */
    private fun encode(renderer: VideoRenderer, beat: Beat, out: File, onProgress: (Float) -> Unit, isCancelled: () -> Boolean) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, VIDEO_W, VIDEO_H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        codec.start()
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var track = -1; var written = 0
        val info = MediaCodec.BufferInfo()

        // Canvas-drawn surfaces are stamped with the time they were drawn, not video time, so frames are
        // re-stamped in output order (the encoder keeps order: no B-frames by default).
        // [want]: keep reading until this many frames are out (or ~0.3 s passes), so drawing never runs ahead of the
        // encoder. Running ahead made the encoder silently drop ~10% of frames, and the picture fell behind the sound.
        fun drain(endOfStream: Boolean, want: Int = 0) {
            var waited = 0
            while (true) {
                val wait = endOfStream || (written < want && waited < 60)
                val i = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000 else if (wait) 5_000 else 0)
                when {
                    i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!wait) return else waited++
                    i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start() }
                    i >= 0 -> {
                        val buf = codec.getOutputBuffer(i)!!
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0 && track >= 0) {
                            info.presentationTimeUs = written * 1_000_000L / VIDEO_FPS
                            buf.position(info.offset); buf.limit(info.offset + info.size)
                            muxer.writeSampleData(track, buf, info); written++
                        }
                        codec.releaseOutputBuffer(i, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        try {
            for (f in 0 until beat.frames) {
                if (isCancelled()) throw Cancelled()
                val c = surface.lockHardwareCanvas()
                try { renderer.draw(c, f, beat.level[f], beat.bass[f], beat.kick[f]) } finally { surface.unlockCanvasAndPost(c) }
                drain(false, want = f) // everything before this frame is out: at most one frame in flight
                if (f % 15 == 0) onProgress(f.toFloat() / beat.frames)
            }
            codec.signalEndOfInputStream()
            drain(true)
        } finally {
            runCatching { codec.stop() }; codec.release(); surface.release()
            if (track >= 0) runCatching { muxer.stop() }
            muxer.release()
        }
        if (written == 0) throw IOException("The video encoder produced no frames.")
        if (written != beat.frames) android.util.Log.w("VideoMaker", "encoded $written of ${beat.frames} frames")
    }
}
