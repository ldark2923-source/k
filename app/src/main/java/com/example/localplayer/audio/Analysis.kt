package com.example.localplayer.audio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import com.example.localplayer.data.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

data class AudioInfo(val format: String, val bitDepth: Int?, val sampleRateHz: Int?, val bitrateKbps: Int?)

object AudioInfoReader {
    suspend fun read(context: Context, track: TrackEntity): AudioInfo = withContext(Dispatchers.IO) {
        val fmt = track.displayName.substringAfterLast('.', "").uppercase()
            .ifEmpty { track.mime.substringAfter('/').uppercase() }
        var sr: Int? = null
        var bd: Int? = null
        val uri = Uri.parse(track.uri)

        if (Build.VERSION.SDK_INT >= 31) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, uri)
                bd = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                sr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
            } catch (_: Exception) {
            } finally {
                try { mmr.release() } catch (_: Exception) { }
            }
        }
        if (sr == null || bd == null) {
            val ex = MediaExtractor()
            try {
                ex.setDataSource(context, uri, null)
                for (i in 0 until ex.trackCount) {
                    val f = ex.getTrackFormat(i)
                    if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                        if (sr == null && f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sr = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (bd == null && f.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            bd = when (f.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                                android.media.AudioFormat.ENCODING_PCM_8BIT -> 8
                                android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
                                android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                                android.media.AudioFormat.ENCODING_PCM_32BIT, android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                                else -> null
                            }
                        }
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { ex.release() } catch (_: Exception) { }
            }
        }
        val kbps = if (track.durationMs > 0) (track.size * 8 / track.durationMs).toInt() else null
        AudioInfo(fmt, bd?.takeIf { it > 0 }, sr?.takeIf { it > 0 }, kbps)
    }
}

object ArtLoader {
    private val cache = LruCache<Long, Bitmap>(40)

    suspend fun load(context: Context, track: TrackEntity, px: Int = 700): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(track.id)?.let { return@withContext it }
        var bmp: Bitmap? = null
        if (Build.VERSION.SDK_INT >= 29) {
            try { bmp = context.contentResolver.loadThumbnail(Uri.parse(track.uri), Size(px, px), null) } catch (_: Exception) { }
        }
        if (bmp == null) {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(context, Uri.parse(track.uri))
                mmr.embeddedPicture?.let { bytes ->
                    val o = BitmapFactory.Options().apply { inSampleSize = 2 }
                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                }
            } catch (_: Exception) {
            } finally {
                try { mmr.release() } catch (_: Exception) { }
            }
        }
        val b = bmp
        val safe = if (b != null && b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
        safe?.also { cache.put(track.id, it) }
    }
}

/** Decodes PCM on Dispatchers.Default and builds a smoothed, normalised amplitude envelope. */
object WaveformAnalyzer {
    private val cache = LruCache<Long, FloatArray>(24)
    const val BUCKETS = 400

    suspend fun analyze(context: Context, track: TrackEntity): FloatArray? = withContext(Dispatchers.Default) {
        cache.get(track.id)?.let { return@withContext it }
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            ex.setDataSource(context, Uri.parse(track.uri), null)
            var idx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { idx = i; fmt = f; break }
            }
            if (idx < 0 || fmt == null) return@withContext null
            ex.selectTrack(idx)
            val mime = fmt.getString(MediaFormat.KEY_MIME)!!
            val durationUs = (if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION)
            else track.durationMs * 1000).coerceAtLeast(1)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()

            val peaks = FloatArray(BUCKETS)
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                ensureActive()
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    if (info.size > 0) {
                        val out = codec.getOutputBuffer(oi)!!
                        out.position(info.offset)
                        out.limit(info.offset + info.size)
                        val sb = out.order(ByteOrder.nativeOrder()).asShortBuffer()
                        var peak = 0
                        var sumSq = 0.0
                        var count = 0
                        while (sb.remaining() > 0) {
                            val v = abs(sb.get().toInt())
                            if (v > peak) peak = v
                            sumSq += v.toDouble() * v
                            count++
                            if (sb.remaining() > 3) sb.position(sb.position() + 3) // stride for speed
                        }
                        if (count > 0) {
                            val rms = sqrt(sumSq / count).toFloat() / 32768f
                            val level = rms * 0.65f + (peak / 32768f) * 0.35f
                            val b = ((info.presentationTimeUs.toDouble() / durationUs) * BUCKETS).toInt()
                                .coerceIn(0, BUCKETS - 1)
                            peaks[b] = max(peaks[b], level)
                        }
                    }
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
            val result = finish(peaks)
            cache.put(track.id, result)
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } finally {
            try { codec?.stop() } catch (_: Exception) { }
            try { codec?.release() } catch (_: Exception) { }
            try { ex.release() } catch (_: Exception) { }
        }
    }

    private fun finish(raw: FloatArray): FloatArray {
        val a = raw.copyOf()
        for (i in a.indices) if (a[i] == 0f && i > 0) a[i] = a[i - 1]
        val mx = a.maxOrNull()?.takeIf { it > 0f } ?: return FloatArray(BUCKETS) { 0.05f }
        for (i in a.indices) a[i] = (a[i] / mx).toDouble().pow(0.7).toFloat().coerceIn(0.03f, 1f)
        repeat(2) {
            val s = a.copyOf()
            for (i in a.indices) {
                val l = s[(i - 1).coerceAtLeast(0)]
                val r = s[(i + 1).coerceAtMost(a.size - 1)]
                a[i] = (l + s[i] * 2 + r) / 4f
            }
        }
        return a
    }
}
