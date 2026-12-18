package com.bumustudios.dualcam

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.GLES20
import android.provider.MediaStore
import com.bumustudios.dualcam.studio.gl.EglCore
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

/**
 * Test media made on the device: a solid-colour H.264 video (one sync frame per second, frame i at i x 33 333 us, like
 * the recorder) with an optional 440 Hz AAC tone. Two files made with the same frame count line up frame for frame,
 * as the two camera files of one recording do.
 */
object SyntheticVideo {
    const val FRAME_US = 33_333L

    /** Writes into Movies/Duovue under [name] (the app's own MediaStore entry); returns its uri. */
    fun intoMediaStore(context: Context, name: String, argb: Int, frames: Int, w: Int = 720, h: Int = 1280, audio: Boolean = true): Uri {
        val cr = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/Duovue")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = cr.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
        cr.openFileDescriptor(uri, "rw")!!.use { pfd -> write(MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), argb, frames, w, h, audio) }
        cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    }

    fun intoFile(file: File, argb: Int, frames: Int, w: Int = 720, h: Int = 1280, audio: Boolean = true): Uri {
        write(MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4), argb, frames, w, h, audio)
        return Uri.fromFile(file)
    }

    private fun write(muxer: MediaMuxer, argb: Int, frames: Int, w: Int, h: Int, audio: Boolean) {
        val vf = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 2_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        enc.configure(vf, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val input = enc.createInputSurface()
        enc.start()
        val egl = EglCore()
        val target = egl.windowSurface(input)
        var aEnc: MediaCodec? = null
        if (audio) {
            val af = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 44_100, 1).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            aEnc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).also { it.configure(af, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); it.start() }
        }
        // Audio first, fully encoded into memory (it is small), so the muxer can start once video has its format.
        val audioSamples = ArrayList<Pair<MediaCodec.BufferInfo, ByteArray>>()
        var audioFormat: MediaFormat? = null
        aEnc?.let { a ->
            val total = (frames * FRAME_US * 44_100 / 1_000_000).toInt()
            var done = 0; var inputDone = false
            val info = MediaCodec.BufferInfo()
            while (true) {
                if (!inputDone) {
                    val i = a.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        if (done >= total) { a.queueInputBuffer(i, 0, 0, done * 1_000_000L / 44_100, MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                        else {
                            val n = minOf(1024, total - done)
                            val b = a.getInputBuffer(i)!!.order(ByteOrder.nativeOrder())
                            b.clear()
                            for (k in 0 until n) b.putShort((sin(2 * PI * 440 * (done + k) / 44_100) * 8000).toInt().toShort())
                            a.queueInputBuffer(i, 0, n * 2, done * 1_000_000L / 44_100, 0)
                            done += n
                        }
                    }
                }
                val o = a.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) audioFormat = a.outputFormat
                else if (o >= 0) {
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val b = a.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size)
                        val arr = ByteArray(info.size); b.get(arr)
                        audioSamples += MediaCodec.BufferInfo().apply { set(0, info.size, info.presentationTimeUs, info.flags) } to arr
                    }
                    a.releaseOutputBuffer(o, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            a.stop(); a.release()
        }

        val r = ((argb shr 16) and 0xFF) / 255f; val g = ((argb shr 8) and 0xFF) / 255f; val bl = (argb and 0xFF) / 255f
        val info = MediaCodec.BufferInfo()
        var videoTrack = -1; var audioTrack = -1; var started = false
        fun drain(end: Boolean) {
            while (true) {
                val o = enc.dequeueOutputBuffer(info, if (end) 10_000 else 0)
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end) return else continue }
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoTrack = muxer.addTrack(enc.outputFormat)
                    audioFormat?.let { audioTrack = muxer.addTrack(it) }
                    muxer.start(); started = true
                    for ((ai, data) in audioSamples) muxer.writeSampleData(audioTrack, ByteBuffer.wrap(data), ai)
                    continue
                }
                if (o < 0) continue
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && started) {
                    val b = enc.getOutputBuffer(o)!!; b.position(info.offset); b.limit(info.offset + info.size)
                    muxer.writeSampleData(videoTrack, b, info)
                }
                enc.releaseOutputBuffer(o, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
        for (i in 0 until frames) {
            egl.makeCurrent(target)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glClearColor(r, g, bl, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            egl.presentationTime(target, i * FRAME_US * 1000)
            egl.swap(target)
            drain(false)
        }
        enc.signalEndOfInputStream()
        drain(true)
        muxer.stop(); muxer.release()
        egl.destroy(target); egl.release()
        input.release()
        enc.stop(); enc.release()
    }
}
