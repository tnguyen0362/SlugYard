package com.sluggyard.tv.core.player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Calculates the OpenSubtitles file hash for a video stream.
 * Algorithm: hash = fileSize + sum of first 64KB longs + sum of last 64KB longs (little-endian)
 * https://trac.opensubtitles.org/projects/opensubtitles/wiki/HashSourceCodes
 */
object OpenSubtitlesHasher {

    private const val CHUNK_SIZE = 65536L // 64 KB
    private const val LONG_SIZE = 8

    data class Result(val hash: String, val fileSize: Long)

    suspend fun compute(url: String, headers: Map<String, String>): Result? =
        withContext(Dispatchers.IO) {
            try {
                val fileSize = getContentLength(url, headers) ?: return@withContext null
                if (fileSize < CHUNK_SIZE * 2) return@withContext null

                var hash = fileSize
                val headSum = readChunkSum(url, headers, offset = 0, length = CHUNK_SIZE)
                    ?: return@withContext null
                val tailSum = readChunkSum(url, headers, offset = fileSize - CHUNK_SIZE, length = CHUNK_SIZE)
                    ?: return@withContext null
                hash += headSum
                hash += tailSum

                Result(
                    hash = "%016x".format(hash),
                    fileSize = fileSize
                )
            } catch (_: Exception) {
                null
            }
        }

    private fun getContentLength(url: String, headers: Map<String, String>): Long? {
        // Query the static probeInfoCache in PlayerMediaSourceFactory to bypass connection if possible
        try {
            val cacheInfo = com.sluggyard.tv.ui.screens.player.PlayerMediaSourceFactory.getProbeInfo(url, headers)
            if (cacheInfo != null) {
                // If the stream doesn't accept range requests, we cannot calculate OpenSubtitles hash (which requires reading the end of the file).
                // Abort early to avoid throwing exceptions and wasting network calls.
                if (!cacheInfo.acceptsRanges) {
                    return null
                }
                if (cacheInfo.contentLength > 0L) {
                    return cacheInfo.contentLength
                }
            }
        } catch (_: Exception) {
            // Fallback to active network request if package/class is unresolved in tests or background scenarios
        }

        val conn = openConnection(url, headers, method = "HEAD")
        return try {
            conn.connect()
            conn.contentLengthLong.takeIf { it > 0 }
        } finally {
            conn.disconnect()
        }
    }

    private fun readChunkSum(url: String, headers: Map<String, String>, offset: Long, length: Long): Long? {
        val conn = openConnection(url, headers, method = "GET")
        conn.setRequestProperty("Range", "bytes=$offset-${offset + length - 1}")
        var sum = 0L
        try {
            conn.connect()
            // A 200 body is the start of the file, not the requested range. Hashing it
            // still produces 16 hex digits, and OpenSubtitles then returns a subtitle
            // for a different release (late or early) or no match at all.
            if (!openSubtitlesRangeIsUsable(
                    statusCode = conn.responseCode,
                    contentRange = conn.getHeaderField("Content-Range"),
                    offset = offset,
                    length = length,
                )
            ) {
                return null
            }
            val stream: InputStream = conn.inputStream
            val buf = ByteArray(LONG_SIZE)
            var remaining = length
            while (remaining >= LONG_SIZE) {
                var read = 0
                while (read < LONG_SIZE) {
                    val n = stream.read(buf, read, LONG_SIZE - read)
                    if (n < 0) break
                    read += n
                }
                if (read < LONG_SIZE) return null
                sum += buf.toLongLE()
                remaining -= LONG_SIZE
            }
            if (remaining != 0L) return null
            stream.close()
        } finally {
            conn.disconnect()
        }
        return sum
    }

    private fun openConnection(url: String, headers: Map<String, String>, method: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 8_000
        conn.readTimeout = 8_000
        headers.forEach { (k, v) -> 
            if (!k.equals("Range", ignoreCase = true)) {
                conn.setRequestProperty(k, v)
            }
        }
        conn.setRequestProperty("Connection", "close")
        return conn
    }

    /**
     * True only for a 206 that covers exactly [offset, offset+length). A missing
     * Content-Range is accepted because some CDNs omit it on a real partial body.
     * A present but different range is not.
     */
    internal fun openSubtitlesRangeIsUsable(
        statusCode: Int,
        contentRange: String?,
        offset: Long,
        length: Long,
    ): Boolean {
        if (statusCode != HttpURLConnection.HTTP_PARTIAL || length <= 0L) return false
        val header = contentRange?.trim()?.takeIf { it.isNotEmpty() } ?: return true
        val match = CONTENT_RANGE.find(header) ?: return false
        val start = match.groupValues[1].toLongOrNull() ?: return false
        val end = match.groupValues[2].toLongOrNull() ?: return false
        return start == offset && end == offset + length - 1L
    }

    private val CONTENT_RANGE = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

    private fun ByteArray.toLongLE(): Long {
        var v = 0L
        for (i in 0 until LONG_SIZE) v = v or ((this[i].toLong() and 0xFF) shl (i * 8))
        return v
    }
}
