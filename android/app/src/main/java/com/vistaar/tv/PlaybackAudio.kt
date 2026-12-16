package com.vistaar.tv

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import java.io.File
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.util.concurrent.TimeUnit

/** Captures only eligible MEDIA playback from this app via Android's playback-capture API. */
internal class PlaybackAudio(projection: MediaProjection, uid: Int, private val file: File) {
    private val sampleRate = 48_000
    private val channels = 2
    @SuppressLint("MissingPermission")
    private val input = AudioRecord.Builder().setAudioFormat(AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(sampleRate).setChannelMask(AudioFormat.CHANNEL_IN_STEREO).build())
        .setBufferSizeInBytes(maxOf(8192, AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_STEREO, AudioFormat.ENCODING_PCM_16BIT) * 2))
        .setAudioPlaybackCaptureConfig(AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUid(uid).addMatchingUsage(AudioAttributes.USAGE_MEDIA).build()).build()
    @Volatile private var running = false
    @Volatile private var successful = false
    private var worker: Thread? = null

    fun start() {
        check(input.state == AudioRecord.STATE_INITIALIZED)
        input.startRecording()
        running = true
        worker = Thread(::encode, "Vistaar audio recording").apply { start() }
    }

    fun finish(): Boolean {
        running = false
        val thread = worker
        if (thread == null) { input.release(); return false }
        thread.join(4000)
        return !thread.isAlive && successful
    }

    private fun encode() {
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var track = -1
        var wrote = false
        try {
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { encoder = it }
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); codec.start()
            val output = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            val info = MediaCodec.BufferInfo()
            var frames = 0L
            var eos = false
            var done = false
            var stoppedAt = 0L
            while (!done) {
                if (!running && stoppedAt == 0L) stoppedAt = System.nanoTime()
                if (stoppedAt != 0L && System.nanoTime() - stoppedAt > TimeUnit.SECONDS.toNanos(2)) break
                if (!eos) {
                    val i = codec.dequeueInputBuffer(5000)
                    if (i >= 0) {
                        val buffer = checkNotNull(codec.getInputBuffer(i)); buffer.clear()
                        val n = if (running) input.read(buffer, minOf(buffer.remaining(), 8192), AudioRecord.READ_NON_BLOCKING) else 0
                        if (n < 0) break
                        val time = frames * 1_000_000 / sampleRate
                        nanosleepIfEmpty(n, running)
                        codec.queueInputBuffer(i, 0, n, time, if (running) 0 else MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        frames += n / (channels * 2)
                        eos = !running
                    }
                }
                var out = codec.dequeueOutputBuffer(info, 5000)
                if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = output.addTrack(codec.outputFormat); output.start(); out = codec.dequeueOutputBuffer(info, 0) }
                while (out >= 0) {
                    if (info.size > 0 && track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        checkNotNull(codec.getOutputBuffer(out)).apply { position(info.offset); limit(info.offset + info.size) }.also { output.writeSampleData(track, it, info) }
                        wrote = true
                    }
                    done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(out, false)
                    if (done) break
                    out = codec.dequeueOutputBuffer(info, 0)
                }
            }
            if (track >= 0) output.stop()
            successful = wrote
        } catch (_: Exception) {
            successful = false
        } finally {
            runCatching { muxer?.release() }; runCatching { encoder?.release() }
            runCatching { input.stop() }; runCatching { input.release() }
        }
    }

    private fun nanosleepIfEmpty(size: Int, recording: Boolean) { if (size == 0 && recording) Thread.sleep(4) }
}

/** Mux the video and the independently encoded playback-audio tracks into one gallery MP4. */
internal fun combineRecording(video: File, audio: File?, destination: FileDescriptor) {
    val muxer = MediaMuxer(destination, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    val readers = ArrayList<Pair<MediaExtractor, Int>>()
    try {
        for (file in listOfNotNull(video, audio)) {
            val reader = MediaExtractor()
            try {
                reader.setDataSource(file.absolutePath)
                check(reader.trackCount > 0)
                reader.selectTrack(0)
                val track = muxer.addTrack(reader.getTrackFormat(0))
                readers.add(reader to track)
            } catch (e: Exception) { reader.release(); throw e }
        }
        muxer.start()
        val buffer = ByteBuffer.allocateDirect(8 * 1024 * 1024)
        val info = MediaCodec.BufferInfo()
        val videoDuration = readers.first().first.getTrackFormat(0).let { if (it.containsKey(MediaFormat.KEY_DURATION)) it.getLong(MediaFormat.KEY_DURATION) else Long.MAX_VALUE }
        while (true) {
            val (reader, track) = readers.filter { it.first.sampleTime >= 0 && it.first.sampleTime <= videoDuration }.minByOrNull { it.first.sampleTime } ?: break
            buffer.clear()
            val size = reader.readSampleData(buffer, 0)
            if (size < 0) break
            info.set(0, size, reader.sampleTime, if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            muxer.writeSampleData(track, buffer, info)
            reader.advance()
        }
        muxer.stop()
    } finally { readers.forEach { it.first.release() }; muxer.release() }
}
