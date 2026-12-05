package com.vivek.screenrecorder.recorder

import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.FileDescriptor
import java.nio.ByteBuffer

class MuxerController(
    fileDescriptor: FileDescriptor,
    private var expectAudio: Boolean,
) {
    private data class PendingSample(
        val isVideo: Boolean,
        val data: ByteArray,
        val presentationTimeUs: Long,
        val flags: Int,
    )

    private val lock = Any()
    private val muxer = MediaMuxer(fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var muxerStarted = false
    private var released = false

    private var lastVideoPtsUs = -1L
    private var lastAudioPtsUs = -1L

    private val pendingSamples = ArrayDeque<PendingSample>()
    private val reusableBufferInfo = MediaCodec.BufferInfo()

    fun addTrack(isVideo: Boolean, format: MediaFormat): Int {
        synchronized(lock) {
            if (released) return -1
            val trackIndex = muxer.addTrack(format)
            if (isVideo) {
                videoTrackIndex = trackIndex
            } else {
                audioTrackIndex = trackIndex
            }
            maybeStartAndFlush()
            return trackIndex
        }
    }

    fun disableAudioExpectation() {
        synchronized(lock) {
            if (released) return
            expectAudio = false
            maybeStartAndFlush()
        }
    }

    fun writeSample(isVideo: Boolean, byteBuffer: ByteBuffer, bufferInfo: MediaCodec.BufferInfo) {
        synchronized(lock) {
            if (released) return
            if (bufferInfo.size <= 0 || (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                return
            }

            val monotonicPtsUs = enforceMonotonicPts(isVideo, bufferInfo.presentationTimeUs)

            byteBuffer.position(bufferInfo.offset)
            byteBuffer.limit(bufferInfo.offset + bufferInfo.size)

            if (!muxerStarted) {
                if (pendingSamples.size < MAX_PENDING_SAMPLES) {
                    val copy = ByteArray(bufferInfo.size)
                    byteBuffer.get(copy)
                    pendingSamples.addLast(
                        PendingSample(
                            isVideo = isVideo,
                            data = copy,
                            presentationTimeUs = monotonicPtsUs,
                            flags = bufferInfo.flags,
                        )
                    )
                }
                return
            }

            val trackIndex = if (isVideo) videoTrackIndex else audioTrackIndex
            if (trackIndex >= 0) {
                reusableBufferInfo.set(bufferInfo.offset, bufferInfo.size, monotonicPtsUs, bufferInfo.flags)
                muxer.writeSampleData(trackIndex, byteBuffer, reusableBufferInfo)
            }
        }
    }

    fun hasWrittenSamples(): Boolean = synchronized(lock) {
        muxerStarted && (lastVideoPtsUs >= 0L || lastAudioPtsUs >= 0L)
    }

    fun stopAndRelease() {
        synchronized(lock) {
            if (released) return
            released = true
            pendingSamples.clear()
            if (muxerStarted) {
                runCatching { muxer.stop() }
                muxerStarted = false
            }
            runCatching { muxer.release() }
        }
    }

    private fun maybeStartAndFlush() {
        if (muxerStarted || released) return
        val ready = videoTrackIndex != -1 && (!expectAudio || audioTrackIndex != -1)
        if (!ready) return

        muxer.start()
        muxerStarted = true

        while (pendingSamples.isNotEmpty()) {
            val sample = pendingSamples.removeFirst()
            val trackIndex = if (sample.isVideo) videoTrackIndex else audioTrackIndex
            if (trackIndex >= 0) {
                reusableBufferInfo.set(0, sample.data.size, sample.presentationTimeUs, sample.flags)
                muxer.writeSampleData(trackIndex, ByteBuffer.wrap(sample.data), reusableBufferInfo)
            }
        }
    }

    private fun enforceMonotonicPts(isVideo: Boolean, candidatePtsUs: Long): Long {
        val safeCandidate = maxOf(0L, candidatePtsUs)
        return if (isVideo) {
            val pts = if (safeCandidate <= lastVideoPtsUs) lastVideoPtsUs + 1L else safeCandidate
            lastVideoPtsUs = pts
            pts
        } else {
            val pts = if (safeCandidate <= lastAudioPtsUs) lastAudioPtsUs + 1L else safeCandidate
            lastAudioPtsUs = pts
            pts
        }
    }

    companion object {
        private const val MAX_PENDING_SAMPLES = 300
    }
}
