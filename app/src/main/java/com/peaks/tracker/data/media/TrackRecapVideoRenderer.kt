package com.peaks.tracker.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import com.peaks.tracker.data.model.Track
import java.io.File

/**
 * Renders a short "recap" MP4 clip for a completed track using only android.media:
 * title card -> each captured PHOTO (letterboxed) -> stats card. Video-only H.264.
 * Kept self-contained; no external dependency (ponytail: no audio track / no muxing of the
 * captured video clips themselves — add video-in-clip remux later if the user wants it).
 */
object TrackRecapVideoRenderer {

    private const val W = 1280
    private const val H = 720
    private const val FPS = 25
    private const val SLIDE_FRAMES = 75 // 3s per slide
    private const val BITRATE = 2_000_000

    /** Builds and encodes the recap MP4 into [output]. Returns true on success. */
    fun render(context: Context, track: Track, output: File): Boolean {
        val slides = buildSlides(context, track)
        if (slides.isEmpty()) return false

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, W, H).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, BITRATE)
            setInteger(MediaFormat.KEY_FRAME_RATE, FPS)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        return try {
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = codec.createInputSurface()
            codec.start()

            muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackIndex = muxer.addTrack(format)
            muxer.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var ptsUs = 0L
            val frameNanos = 1_000_000_000L / FPS

            fun drain(timeoutUs: Long): Boolean {
                while (true) {
                    val out = codec!!.dequeueOutputBuffer(bufferInfo, timeoutUs)
                    when {
                        out == MediaCodec.INFO_TRY_AGAIN_LATER ->
                            return bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {}
                        out >= 0 -> {
                            val buf = codec!!.getOutputBuffer(out) ?: continue
                            if (bufferInfo.size > 0) {
                                muxer!!.writeSampleData(trackIndex, buf, bufferInfo)
                            }
                            codec!!.releaseOutputBuffer(out, false)
                            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                        }
                        else -> return false
                    }
                }
            }

            for (slide in slides) {
                var f = 0
                while (f < SLIDE_FRAMES) {
                    val canvas = inputSurface.lockHardwareCanvas()
                    canvas.drawBitmap(slide, 0f, 0f, null)
                    inputSurface.unlockCanvasAndPost(canvas)
                    ptsUs += frameNanos / 1000
                    // move pending buffer info into muxer
                    val out = codec!!.dequeueOutputBuffer(bufferInfo, 5_000)
                    if (out == MediaCodec.INFO_TRY_AGAIN_LATER) {
                        // no output yet; keep going
                    } else if (out >= 0) {
                        val buf = codec!!.getOutputBuffer(out) ?: continue
                        if (bufferInfo.size > 0) muxer!!.writeSampleData(trackIndex, buf, bufferInfo)
                        codec!!.releaseOutputBuffer(out, false)
                    }
                    f++
                }
                drain(5_000)
            }

            codec.signalEndOfInputStream()
            // drain until EOS
            var done = false
            for (i in 0 until 100) {
                if (drain(10_000)) { done = true; break }
            }
            done
        } catch (e: Exception) {
            false
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            try { muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
        }
    }

    private fun buildSlides(context: Context, track: Track): List<Bitmap> {
        val out = ArrayList<Bitmap>()
        val title = drawCard(
            title = track.name,
            lines = listOf(
                "شروع: ${java.text.SimpleDateFormat("yyyy/MM/dd HH:mm", java.util.Locale.US).format(java.util.Date(track.startTime))}",
                "مسافت: ${com.peaks.tracker.data.util.GeoUtils.formatDistance(track.distance)}"
            )
        )
        if (title != null) out.add(title)

        track.media.filter { it.type == com.peaks.tracker.data.model.TrackMediaType.PHOTO }.forEach { m ->
            val file = File(m.path)
            val bmp = TrackMediaStore.decodeScaledBitmap(file, W)
            if (bmp == null) {
                drawCard(title = "Photo").let { if (it != null) out.add(it) }
            } else {
                out.add(letterbox(bmp))
            }
        }

        val minutes = (track.duration / 1000 / 60).toInt()
        drawCard(
            title = "پایان مسیر",
            lines = listOf(
                "مسافت: ${com.peaks.tracker.data.util.GeoUtils.formatDistance(track.distance)}",
                "مدت: ${com.peaks.tracker.data.util.GeoUtils.formatDurationMinutes(minutes)}",
                "صعود: ${track.elevationGain.toInt()} m",
                "عکس‌ها: ${track.media.count { it.type == com.peaks.tracker.data.model.TrackMediaType.PHOTO }}"
            )
        ).let { if (it != null) out.add(it) }

        return out
    }

    private fun drawCard(title: String, lines: List<String> = emptyList()): Bitmap? {
        return try {
            val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val bg = Paint().apply { color = Color.rgb(24, 26, 32) }
            canvas.drawRect(0f, 0f, W.toFloat(), H.toFloat(), bg)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE; textSize = 64f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(title, 72f, 260f, titlePaint)

            val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(210, 210, 215); textSize = 42f
            }
            var y = 360f
            for (l in lines) { canvas.drawText(l, 72f, y, linePaint); y += 58f }
            bmp
        } catch (_: Exception) { null }
    }

    /** Scale photo to fit + letterbox on dark background. */
    private fun letterbox(src: Bitmap): Bitmap {
        val out = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.rgb(10, 10, 12))
        val scale = minOf(W.toFloat() / src.width, H.toFloat() / src.height)
        val w = (src.width * scale).toInt()
        val h = (src.height * scale).toInt()
        val left = (W - w) / 2
        val top = (H - h) / 2
        canvas.drawBitmap(src, null, Rect(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }
}