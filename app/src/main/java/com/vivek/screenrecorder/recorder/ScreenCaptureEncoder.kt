package com.vivek.screenrecorder.recorder

import android.annotation.SuppressLint
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Process
import android.view.Surface
import com.vivek.screenrecorder.model.AudioSourceOption
import java.io.FileDescriptor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

class ScreenCaptureEncoder(
    private val mediaProjection: MediaProjection,
    private val fileDescriptor: FileDescriptor,
    private val width: Int,
    private val height: Int,
    private val densityDpi: Int,
    private val fps: Int,
    private val videoBitrate: Int,
    private val audioSource: AudioSourceOption,
    private val onEncoderError: (String) -> Unit,
) {
    private class AudioChunk(
        val data: ShortArray = ShortArray(SAMPLES_PER_CHUNK),
        var length: Int = 0,
    )

    private val isRunning = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(false)
    private val totalPausedUs = AtomicLong(0L)
    @Volatile
    private var pauseStartedNano = 0L

    private var muxerController: MuxerController? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null

    private var micRecord: AudioRecord? = null
    private var internalRecord: AudioRecord? = null

    private var videoDrainThread: Thread? = null
    private var audioFeedThread: Thread? = null
    private var audioDrainThread: Thread? = null
    private var micReaderThread: Thread? = null
    private var internalReaderThread: Thread? = null

    fun start() {
        val wantAudio = audioSource != AudioSourceOption.NONE
        val muxer = MuxerController(fileDescriptor, expectAudio = wantAudio)
        muxerController = muxer

        setupVideoEncoder()

        var audioStarted = false
        if (wantAudio) {
            audioStarted = setupAudioPipeline()
            if (!audioStarted) {
                muxer.disableAudioExpectation()
            }
        }

        isRunning.set(true)

        videoDrainThread = thread(name = "VideoDrainThread") {
            drainVideoLoop()
        }

        if (audioStarted) {
            audioDrainThread = thread(name = "AudioDrainThread") {
                drainAudioLoop()
            }
            audioFeedThread = thread(name = "AudioFeedThread") {
                feedAudioLoop()
            }
        }
    }

    fun pause() {
        if (!isRunning.get()) return
        if (isPaused.compareAndSet(false, true)) {
            pauseStartedNano = System.nanoTime()
            virtualDisplay?.setSurface(null)
        }
    }

    fun resume() {
        if (!isRunning.get()) return
        if (isPaused.compareAndSet(true, false)) {
            val deltaUs = (System.nanoTime() - pauseStartedNano) / 1000L
            if (deltaUs > 0L) {
                totalPausedUs.addAndGet(deltaUs)
            }
            virtualDisplay?.setSurface(inputSurface)
        }
    }

    fun stop(): Boolean {
        if (!isRunning.compareAndSet(true, false)) {
            cleanupResources()
            return false
        }

        isPaused.set(false)

        runCatching { virtualDisplay?.setSurface(null) }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { micRecord?.stop() }
        runCatching { internalRecord?.stop() }
        runCatching { videoEncoder?.signalEndOfInputStream() }

        runCatching { micReaderThread?.join(1000L) }
        runCatching { internalReaderThread?.join(1000L) }
        runCatching { audioFeedThread?.join(2000L) }
        runCatching { audioDrainThread?.join(2000L) }
        runCatching { videoDrainThread?.join(3000L) }

        val hasData = muxerController?.hasWrittenSamples() == true
        cleanupResources()
        return hasData
    }

    private fun setupVideoEncoder() {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, videoBitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_PRIORITY, 1)
        }

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val surface = codec.createInputSurface()
        codec.start()

        videoEncoder = codec
        inputSurface = surface

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "ScreenRecorderVirtualDisplay",
            width,
            height,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surface,
            null,
            null,
        )
    }

    @SuppressLint("MissingPermission")
    private fun setupAudioPipeline(): Boolean {
        return try {
            val minBuffer = AudioRecord.getMinBufferSize(
                AUDIO_SAMPLE_RATE,
                AUDIO_CHANNEL_CONFIG,
                AUDIO_ENCODING
            ).coerceAtLeast(4096)
            // Use a generous ring buffer (~680ms at 48kHz mono) to prevent buffer overruns on low-RAM devices
            val bufferBytes = maxOf(minBuffer * 4, 65536)

            if (audioSource == AudioSourceOption.MICROPHONE || audioSource == AudioSourceOption.INTERNAL_AND_MIC) {
                val mic = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    AUDIO_SAMPLE_RATE,
                    AUDIO_CHANNEL_CONFIG,
                    AUDIO_ENCODING,
                    bufferBytes
                )
                if (mic.state != AudioRecord.STATE_INITIALIZED) {
                    mic.release()
                    if (audioSource == AudioSourceOption.MICROPHONE) return false
                } else {
                    mic.startRecording()
                    micRecord = mic
                }
            }

            if (audioSource == AudioSourceOption.INTERNAL || audioSource == AudioSourceOption.INTERNAL_AND_MIC) {
                val playbackConfig = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

                val audioFormat = AudioFormat.Builder()
                    .setEncoding(AUDIO_ENCODING)
                    .setSampleRate(AUDIO_SAMPLE_RATE)
                    .setChannelMask(AUDIO_CHANNEL_CONFIG)
                    .build()

                val internal = AudioRecord.Builder()
                    .setAudioFormat(audioFormat)
                    .setBufferSizeInBytes(bufferBytes)
                    .setAudioPlaybackCaptureConfig(playbackConfig)
                    .build()

                if (internal.state != AudioRecord.STATE_INITIALIZED) {
                    internal.release()
                    if (audioSource == AudioSourceOption.INTERNAL) return false
                } else {
                    internal.startRecording()
                    internalRecord = internal
                }
            }

            if (micRecord == null && internalRecord == null) {
                return false
            }

            val aacFormat = MediaFormat.createAudioFormat(
                MediaFormat.MIMETYPE_AUDIO_AAC,
                AUDIO_SAMPLE_RATE,
                AUDIO_CHANNEL_COUNT
            ).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxOf(SAMPLES_PER_CHUNK * 2 * 4, 16384))
            }

            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            audioEncoder = codec
            true
        } catch (_: Exception) {
            runCatching { micRecord?.release() }
            runCatching { internalRecord?.release() }
            micRecord = null
            internalRecord = null
            runCatching { audioEncoder?.release() }
            audioEncoder = null
            false
        }
    }

    private fun drainVideoLoop() {
        val codec = videoEncoder ?: return
        val muxer = muxerController ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        val adjustedInfo = MediaCodec.BufferInfo()
        var firstRawPtsUs = -1L
        var stopWaitTries = 0

        try {
            while (true) {
                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!isRunning.get() && ++stopWaitTries > 150) {
                            break
                        }
                    }

                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxer.addTrack(isVideo = true, codec.outputFormat)
                    }

                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                        if (!isCodecConfig && bufferInfo.size > 0 && outputBuffer != null) {
                            if (firstRawPtsUs < 0L) {
                                firstRawPtsUs = bufferInfo.presentationTimeUs
                            }
                            val adjustedPts = (bufferInfo.presentationTimeUs - firstRawPtsUs - totalPausedUs.get())
                                .coerceAtLeast(0L)
                            adjustedInfo.set(bufferInfo.offset, bufferInfo.size, adjustedPts, bufferInfo.flags)
                            muxer.writeSample(isVideo = true, outputBuffer, adjustedInfo)
                        }

                        codec.releaseOutputBuffer(outputIndex, false)
                        if (isEos) break
                    }
                }
            }
        } catch (e: Exception) {
            if (isRunning.get()) {
                onEncoderError("Video encoding error: ${e.localizedMessage ?: "unknown"}")
            }
        }
    }

    private fun feedAudioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val codec = audioEncoder ?: return
        val mic = micRecord
        val internal = internalRecord

        val mixMode = mic != null && internal != null
        val micQueue = if (mixMode) ArrayBlockingQueue<AudioChunk>(AUDIO_QUEUE_CAPACITY) else null
        val internalQueue = if (mixMode) ArrayBlockingQueue<AudioChunk>(AUDIO_QUEUE_CAPACITY) else null
        val micPool = if (mixMode) ArrayBlockingQueue<AudioChunk>(AUDIO_QUEUE_CAPACITY + 4) else null
        val internalPool = if (mixMode) ArrayBlockingQueue<AudioChunk>(AUDIO_QUEUE_CAPACITY + 4) else null

        if (mixMode && micPool != null && internalPool != null) {
            repeat(AUDIO_QUEUE_CAPACITY) {
                micPool.offer(AudioChunk())
                internalPool.offer(AudioChunk())
            }
        }

        if (mic != null && micQueue != null && micPool != null) {
            micReaderThread = thread(name = "MicReaderThread") {
                readAudioIntoQueue(mic, micQueue, micPool)
            }
        }
        if (internal != null && internalQueue != null && internalPool != null) {
            internalReaderThread = thread(name = "InternalAudioReaderThread") {
                readAudioIntoQueue(internal, internalQueue, internalPool)
            }
        }

        val singleRecord = mic ?: internal
        val shortBuffer = ShortArray(SAMPLES_PER_CHUNK)
        val byteScratch = ByteArray(SAMPLES_PER_CHUNK * 2)
        val shortScratchView = ByteBuffer.wrap(byteScratch)
            .order(ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer()
        var encodedSamples = 0L

        try {
            while (isRunning.get()) {
                val sampleCount: Int
                if (micQueue != null && internalQueue != null && micPool != null && internalPool != null) {
                    val internalChunk = internalQueue.poll(15, TimeUnit.MILLISECONDS)
                    val micChunk = if (internalChunk != null) {
                        micQueue.poll(5, TimeUnit.MILLISECONDS)
                    } else {
                        micQueue.poll(15, TimeUnit.MILLISECONDS)
                    }

                    if (micChunk == null && internalChunk == null) continue

                    val micLen = micChunk?.length ?: 0
                    val intLen = internalChunk?.length ?: 0
                    val count = maxOf(micLen, intLen)
                    val micData = micChunk?.data
                    val intData = internalChunk?.data

                    for (i in 0 until count) {
                        val m = if (micData != null && i < micLen) micData[i].toInt() else 0
                        val d = if (intData != null && i < intLen) intData[i].toInt() else 0
                        shortBuffer[i] = (m + d).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }

                    if (micChunk != null) {
                        micPool.offer(micChunk)
                    }
                    if (internalChunk != null) {
                        internalPool.offer(internalChunk)
                    }
                    sampleCount = count
                } else if (singleRecord != null) {
                    val read = singleRecord.read(shortBuffer, 0, SAMPLES_PER_CHUNK, AudioRecord.READ_BLOCKING)
                    if (read <= 0) continue
                    sampleCount = read
                } else {
                    break
                }

                if (isPaused.get() || sampleCount <= 0) {
                    continue
                }

                val byteCount = sampleCount * 2
                shortScratchView.clear()
                shortScratchView.put(shortBuffer, 0, sampleCount)

                var offset = 0
                while (offset < byteCount && isRunning.get()) {
                    val inputIndex = codec.dequeueInputBuffer(10_000L)
                    if (inputIndex < 0) continue
                    val inputBuffer = codec.getInputBuffer(inputIndex) ?: break
                    inputBuffer.clear()
                    val toWrite = minOf(byteCount - offset, inputBuffer.remaining())
                    if (toWrite <= 0) break
                    inputBuffer.put(byteScratch, offset, toWrite)
                    val ptsUs = encodedSamples * 1_000_000L / AUDIO_SAMPLE_RATE
                    codec.queueInputBuffer(inputIndex, 0, toWrite, ptsUs, 0)
                    encodedSamples += (toWrite / 2)
                    offset += toWrite
                }
            }

            var eosQueued = false
            repeat(20) {
                if (eosQueued) return@repeat
                val eosIndex = codec.dequeueInputBuffer(10_000L)
                if (eosIndex >= 0) {
                    val ptsUs = encodedSamples * 1_000_000L / AUDIO_SAMPLE_RATE
                    codec.queueInputBuffer(eosIndex, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    eosQueued = true
                }
            }
        } catch (e: Exception) {
            if (isRunning.get()) {
                onEncoderError("Audio capture error: ${e.localizedMessage ?: "unknown"}")
            }
        }
    }

    private fun readAudioIntoQueue(
        record: AudioRecord,
        queue: ArrayBlockingQueue<AudioChunk>,
        pool: ArrayBlockingQueue<AudioChunk>,
    ) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        while (isRunning.get()) {
            val chunk = pool.poll() ?: queue.poll() ?: AudioChunk()
            val read = record.read(chunk.data, 0, SAMPLES_PER_CHUNK, AudioRecord.READ_BLOCKING)
            if (read > 0 && !isPaused.get()) {
                chunk.length = read
                if (!queue.offer(chunk)) {
                    queue.poll()?.let { pool.offer(it) }
                    if (!queue.offer(chunk)) {
                        pool.offer(chunk)
                    }
                }
            } else {
                pool.offer(chunk)
            }
        }
    }

    private fun drainAudioLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
        val codec = audioEncoder ?: return
        val muxer = muxerController ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var stopWaitTries = 0

        try {
            while (true) {
                val outputIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outputIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (!isRunning.get() && audioFeedThread?.isAlive == false && ++stopWaitTries > 100) {
                            break
                        }
                    }

                    outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        muxer.addTrack(isVideo = false, codec.outputFormat)
                    }

                    outputIndex >= 0 -> {
                        val outputBuffer = codec.getOutputBuffer(outputIndex)
                        val isCodecConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0

                        if (!isCodecConfig && bufferInfo.size > 0 && outputBuffer != null) {
                            muxer.writeSample(isVideo = false, outputBuffer, bufferInfo)
                        }

                        codec.releaseOutputBuffer(outputIndex, false)
                        if (isEos) break
                    }
                }
            }
        } catch (_: Exception) {
            // Audio drain terminated
        }
    }

    private fun cleanupResources() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        runCatching { micRecord?.stop() }
        runCatching { micRecord?.release() }
        micRecord = null

        runCatching { internalRecord?.stop() }
        runCatching { internalRecord?.release() }
        internalRecord = null

        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null

        runCatching { inputSurface?.release() }
        inputSurface = null

        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null

        runCatching { muxerController?.stopAndRelease() }
        muxerController = null
    }

    companion object {
        private const val AUDIO_SAMPLE_RATE = 48_000
        private const val AUDIO_CHANNEL_COUNT = 1
        private const val AUDIO_CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        private const val AUDIO_ENCODING = AudioFormat.ENCODING_PCM_16BIT
        private const val AUDIO_BITRATE = 128_000
        private const val SAMPLES_PER_CHUNK = 1024
        private const val AUDIO_QUEUE_CAPACITY = 32
    }
}
