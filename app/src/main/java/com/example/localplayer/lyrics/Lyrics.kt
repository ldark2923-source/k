package com.example.localplayer.lyrics

import android.content.Context
import android.net.Uri
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.nio.charset.Charset

data class LyricLine(val timeMs: Long, val text: String)
data class ParsedLyrics(val lines: List<LyricLine>, val synced: Boolean)

object LrcParser {
    private val tsRegex = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val tagRegex = Regex("""^\[([a-zA-Z]+):(.*)]$""")

    fun parse(raw: String): ParsedLyrics {
        var tagOffset = 0L
        val timed = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        for (rawLine in raw.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val stamps = tsRegex.findAll(line).toList()
            if (stamps.isEmpty() || stamps.first().range.first != 0) {
                val m = tagRegex.matchEntire(line)
                if (m != null) {
                    if (m.groupValues[1].lowercase() == "offset") {
                        tagOffset = m.groupValues[2].trim().toLongOrNull() ?: 0L
                    }
                    continue
                }
                plain += LyricLine(-1, line)
                continue
            }
            val text = line.substring(stamps.last().range.last + 1).trim()
            for (s in stamps) {
                val min = s.groupValues[1].toLong()
                val sec = s.groupValues[2].toLong()
                val frac = s.groupValues[3]
                val ms = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                timed += LyricLine(min * 60_000 + sec * 1000 + ms, text)
            }
        }
        if (timed.isNotEmpty()) {
            val adjusted = timed.map { it.copy(timeMs = (it.timeMs - tagOffset).coerceAtLeast(0)) }
            return ParsedLyrics(adjusted.sortedBy { it.timeMs }, true)
        }
        return ParsedLyrics(plain, false)
    }
}

/** Reads lyrics embedded in MP3 (ID3v2 USLT) and FLAC (Vorbis comment LYRICS / UNSYNCEDLYRICS). */
object EmbeddedLyrics {
    fun read(context: Context, uri: Uri, name: String): String? = try {
        context.contentResolver.openInputStream(uri)?.use { s ->
            val din = DataInputStream(BufferedInputStream(s, 64 * 1024))
            when (name.substringAfterLast('.', "").lowercase()) {
                "mp3" -> readId3(din)
                "flac" -> readFlac(din)
                else -> null
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun skipFully(d: DataInputStream, n: Long) {
        var left = n
        while (left > 0) {
            val k = d.skipBytes(minOf(left, Int.MAX_VALUE.toLong()).toInt())
            if (k <= 0) { d.readByte(); left-- } else left -= k
        }
    }

    private fun syncsafe(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0x7f shl 21) or (b[o + 1].toInt() and 0x7f shl 14) or
            (b[o + 2].toInt() and 0x7f shl 7) or (b[o + 3].toInt() and 0x7f)

    private fun readId3(d: DataInputStream): String? {
        val h = ByteArray(10)
        d.readFully(h)
        if (h[0] != 'I'.code.toByte() || h[1] != 'D'.code.toByte() || h[2] != '3'.code.toByte()) return null
        val ver = h[3].toInt()
        val size = syncsafe(h, 6).coerceAtMost(6 * 1024 * 1024)
        val tag = ByteArray(size)
        d.readFully(tag)
        var pos = 0
        if (h[5].toInt() and 0x40 != 0 && tag.size >= 4) {
            pos = if (ver == 4) syncsafe(tag, 0) else (java.nio.ByteBuffer.wrap(tag, 0, 4).int + 4)
        }
        while (pos + 10 <= tag.size) {
            if (tag[pos].toInt() == 0) break
            val id = String(tag, pos, 4, Charsets.ISO_8859_1)
            val fsize = if (ver == 4) syncsafe(tag, pos + 4) else java.nio.ByteBuffer.wrap(tag, pos + 4, 4).int
            if (fsize <= 0 || pos + 10 + fsize > tag.size) break
            if (id == "USLT") return parseUslt(tag.copyOfRange(pos + 10, pos + 10 + fsize))
            pos += 10 + fsize
        }
        return null
    }

    private fun parseUslt(data: ByteArray): String? {
        if (data.size < 5) return null
        val enc = data[0].toInt()
        var i = 4
        val wide = enc == 1 || enc == 2
        if (wide) {
            while (i + 1 < data.size && !(data[i].toInt() == 0 && data[i + 1].toInt() == 0)) i += 2
            i += 2
        } else {
            while (i < data.size && data[i].toInt() != 0) i++
            i += 1
        }
        if (i >= data.size) return null
        val cs: Charset = when (enc) {
            0 -> Charsets.ISO_8859_1
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        return String(data, i, data.size - i, cs).trim('\u0000', ' ', '\n', '\r').ifBlank { null }
    }

    private fun leInt(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xff) or (b[o + 1].toInt() and 0xff shl 8) or
            (b[o + 2].toInt() and 0xff shl 16) or (b[o + 3].toInt() and 0xff shl 24)

    private fun readFlac(d: DataInputStream): String? {
        val magic = ByteArray(4)
        d.readFully(magic)
        if (String(magic, Charsets.ISO_8859_1) != "fLaC") return null
        try {
            while (true) {
                val b = d.readUnsignedByte()
                val last = b and 0x80 != 0
                val type = b and 0x7f
                val len = (d.readUnsignedByte() shl 16) or (d.readUnsignedByte() shl 8) or d.readUnsignedByte()
                if (type == 4 && len < 8 * 1024 * 1024) {
                    val buf = ByteArray(len)
                    d.readFully(buf)
                    parseVorbis(buf)?.let { return it }
                } else {
                    skipFully(d, len.toLong())
                }
                if (last) break
            }
        } catch (e: EOFException) { }
        return null
    }

    private fun parseVorbis(b: ByteArray): String? {
        var p = 0
        if (b.size < 8) return null
        p += 4 + leInt(b, 0)
        if (p + 4 > b.size) return null
        val count = leInt(b, p); p += 4
        for (n in 0 until count) {
            if (p + 4 > b.size) break
            val l = leInt(b, p); p += 4
            if (l < 0 || p + l > b.size) break
            val s = String(b, p, l, Charsets.UTF_8); p += l
            val eq = s.indexOf('=')
            if (eq <= 0) continue
            val key = s.substring(0, eq).uppercase()
            if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYNCEDLYRICS") {
                return s.substring(eq + 1).ifBlank { null }
            }
        }
        return null
    }
}
