package com.weenas.miconnect

import org.json.JSONObject

/** Holds per-sender metadata until OPEN owns the shared playback output. */
internal class MiPlayMetadataGate {
    private var opened = false
    private var pending: MiPlayMetadata? = null

    /** Returns metadata that is safe to publish now, or null while this sender is not active. */
    fun receive(metadata: MiPlayMetadata): MiPlayMetadata? {
        if (opened) return metadata
        pending = metadata
        return null
    }

    /** Marks the sender active and returns its most recent pre-OPEN metadata once. */
    fun onOpen(): MiPlayMetadata? {
        opened = true
        return pending.also { pending = null }
    }

    fun onClosed() {
        opened = false
    }
}

internal data class MiPlayMetadata(
    val title: String?,
    val artist: String?,
    val album: String?,
    val coverArt: ByteArray? = null,
    val durationMs: Long = 0L
) {
    override fun equals(other: Any?): Boolean =
        other is MiPlayMetadata && title == other.title && artist == other.artist &&
            album == other.album && coverArt.contentEquals(other.coverArt) && durationMs == other.durationMs

    override fun hashCode(): Int =
        listOf(title, artist, album, coverArt?.contentHashCode(), durationMs).hashCode()
}

internal object MiPlayMetadataParser {
    private const val MAX_ARTWORK_BASE64_CHARS = 2 * 1024 * 1024

    fun parse(root: JSONObject): MiPlayMetadata? {
        val info = root.optJSONObject("mediaInfo")
            ?: root.optJSONObject("media_info")
            ?: root
        val title = info.firstNonBlank("title", "mTitle")
        val artist = info.firstNonBlank("artist", "mArtist")
        val album = info.firstNonBlank("album", "mAlbum")
        val durationMs = maxOf(info.optLong("mDuration", 0L), info.optLong("duration", 0L), 0L)
        val coverArt = parseArtwork(info.firstNonBlank("mArt", "artwork"))
        val metadata = MiPlayMetadata(title, artist, album, coverArt, durationMs)
        return metadata.takeIf { it.title != null || it.artist != null || it.album != null || it.coverArt != null || it.durationMs > 0L }
    }

    private fun parseArtwork(raw: String?): ByteArray? {
        if (raw.isNullOrBlank() || raw.length > MAX_ARTWORK_BASE64_CHARS) return null
        val payload = raw.substringAfter("base64,", raw).filterNot(Char::isWhitespace)
        if (payload.length < 16) return null
        val bytes = decodeBase64(payload) ?: return null
        return bytes.takeIf { isSupportedImage(it) }
    }

    private fun isSupportedImage(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        val isJpeg = bytes[0] == 0xff.toByte() && bytes[1] == 0xd8.toByte()
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4e.toByte() && bytes[3] == 0x47.toByte()
        val isWebp = bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        val isGif = bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte()
        return isJpeg || isPng || isWebp || isGif
    }

    private fun decodeBase64(input: String): ByteArray? {
        val clean = input.trimEnd('=')
        val out = java.io.ByteArrayOutputStream((clean.length * 3) / 4 + 3)
        var acc = 0
        var bits = 0
        for (ch in clean) {
            val v = when (ch) {
                in 'A'..'Z' -> ch.code - 'A'.code
                in 'a'..'z' -> ch.code - 'a'.code + 26
                in '0'..'9' -> ch.code - '0'.code + 52
                '+', '-' -> 62
                '/', '_' -> 63
                else -> return null
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((acc ushr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }

    private fun JSONObject.firstNonBlank(vararg keys: String): String? = keys
        .asSequence()
        .mapNotNull { key ->
            if (!has(key) || isNull(key)) null else optString(key).trim().takeIf(String::isNotEmpty)
        }
        .firstOrNull()
}
