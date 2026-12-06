package com.example.editorfoto

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

object VideoExport {

    fun encode(p: Project, shortSide: Int, out: File, onProgress: (Int, Int) -> Unit) {
        val sc = shortSide / min(p.w, p.h).toFloat()
        var w = (p.w * sc).roundToInt()
        var h = (p.h * sc).roundToInt()
        w -= w % 2
        h -= h % 2
        val fps = p.fps.coerceIn(1, 60)
        val frames = p.frames

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h)
        fmt.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        fmt.setInteger(MediaFormat.KEY_BIT_RATE, (w.toLong() * h * fps / 4).coerceIn(1_500_000L, 20_000_000L).toInt())
        fmt.setInteger(MediaFormat.KEY_FRAME_RATE, fps)
        fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)

        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(out.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var codecStarted = false
        var muxStarted = false
        var track = -1
        var eos = false
        val info = MediaCodec.BufferInfo()

        fun drain() {
            while (true) {
                val i = codec.dequeueOutputBuffer(info, 10000)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (!eos) return else continue
                }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat)
                    muxer.start()
                    muxStarted = true
                    continue
                }
                if (i < 0) continue
                val buf = codec.getOutputBuffer(i)
                if (buf != null && info.size > 0 && muxStarted &&
                    (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                ) {
                    buf.position(info.offset)
                    buf.limit(info.offset + info.size)
                    muxer.writeSampleData(track, buf, info)
                }
                codec.releaseOutputBuffer(i, false)
                if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) return
            }
        }

        try {
            codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            codecStarted = true

            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val px = IntArray(w * h)
            for (f in 1..frames) {
                Gfx.render(bmp, p, f, true)
                bmp.getPixels(px, 0, w, 0, 0, w, h)
                var idx = -1
                while (idx < 0) {
                    idx = codec.dequeueInputBuffer(10000)
                    if (idx < 0) drain()
                }
                val img = codec.getInputImage(idx) ?: throw IllegalStateException("encoder tidak mendukung format ini")
                fill(img, px, w, h)
                codec.queueInputBuffer(idx, 0, w * h * 3 / 2, (f - 1) * 1_000_000L / fps, 0)
                drain()
                onProgress(f, frames)
            }

            var last = -1
            while (last < 0) {
                last = codec.dequeueInputBuffer(10000)
                if (last < 0) drain()
            }
            codec.queueInputBuffer(last, 0, 0, frames * 1_000_000L / fps, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            eos = true
            drain()
        } finally {
            try { if (codecStarted) codec.stop() } catch (e: Exception) {}
            codec.release()
            try { if (muxStarted) muxer.stop() } catch (e: Exception) {}
            muxer.release()
        }
    }

    // ARGB -> YUV420 (BT.601), mengisi bidang Y, U, V sesuai stride milik encoder
    private fun fill(img: Image, px: IntArray, w: Int, h: Int) {
        val yp = img.planes[0]
        val up = img.planes[1]
        val vp = img.planes[2]
        val yb = yp.buffer
        val ub = up.buffer
        val vb = vp.buffer
        for (y in 0 until h) {
            val row = y * yp.rowStride
            for (x in 0 until w) {
                val c = px[y * w + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                yb.put(row + x * yp.pixelStride, (((66 * r + 129 * g + 25 * b + 128) shr 8) + 16).toByte())
                if ((y and 1) == 0 && (x and 1) == 0) {
                    val uv = (((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128)
                    val vv = (((112 * r - 94 * g - 18 * b + 128) shr 8) + 128)
                    ub.put((y shr 1) * up.rowStride + (x shr 1) * up.pixelStride, uv.toByte())
                    vb.put((y shr 1) * vp.rowStride + (x shr 1) * vp.pixelStride, vv.toByte())
                }
            }
        }
    }
}
