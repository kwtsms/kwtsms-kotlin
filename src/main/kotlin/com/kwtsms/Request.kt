package com.kwtsms

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

/**
 * Minimal JSON utilities for kwtSMS API communication.
 * No external JSON library dependency.
 */
internal object JsonUtils {

    /**
     * Serialize a map to a JSON string. Handles String, Number, Boolean, List, and Map values.
     */
    fun toJson(map: Map<String, Any?>): String {
        val sb = StringBuilder()
        sb.append('{')
        var first = true
        for ((key, value) in map) {
            if (!first) sb.append(',')
            first = false
            sb.append('"').append(escapeJson(key)).append("\":")
            appendValue(sb, value)
        }
        sb.append('}')
        return sb.toString()
    }

    private fun appendValue(sb: StringBuilder, value: Any?) {
        when (value) {
            null -> sb.append("null")
            is String -> sb.append('"').append(escapeJson(value)).append('"')
            is Number -> sb.append(value)
            is Boolean -> sb.append(value)
            is List<*> -> {
                sb.append('[')
                value.forEachIndexed { i, v ->
                    if (i > 0) sb.append(',')
                    appendValue(sb, v)
                }
                sb.append(']')
            }
            is Map<*, *> -> {
                sb.append('{')
                var first = true
                for ((k, v) in value) {
                    if (!first) sb.append(',')
                    first = false
                    sb.append('"').append(escapeJson(k.toString())).append("\":")
                    appendValue(sb, v)
                }
                sb.append('}')
            }
            else -> sb.append('"').append(escapeJson(value.toString())).append('"')
        }
    }

    private fun escapeJson(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u${ch.code.toString(16).padStart(4, '0')}")
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    /**
     * Parse a JSON string into a Map or List. Handles nested structures.
     */
    fun parseJson(json: String): Any? {
        val parser = JsonParser(json.trim())
        return parser.parseValue()
    }

    @Suppress("TooManyFunctions")
    private class JsonParser(private val json: String) {
        private var pos = 0
        private var depth = 0
        private val maxDepth = 50

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= json.length) return null
            return when (json[pos]) {
                '{' -> {
                    if (++depth > maxDepth) throw ApiException("JSON nesting too deep (max $maxDepth)")
                    parseObject().also { depth-- }
                }
                '[' -> {
                    if (++depth > maxDepth) throw ApiException("JSON nesting too deep (max $maxDepth)")
                    parseArray().also { depth-- }
                }
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                else -> parseNumber()
            }
        }

        private fun parseObject(): Map<String, Any?> {
            val map = LinkedHashMap<String, Any?>()
            pos++ // skip {
            skipWhitespace()
            if (pos < json.length && json[pos] == '}') {
                pos++
                return map
            }
            while (pos < json.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos < json.length && json[pos] == ',') {
                    pos++
                } else {
                    break
                }
            }
            skipWhitespace()
            if (pos < json.length && json[pos] == '}') pos++
            return map
        }

        private fun parseArray(): List<Any?> {
            val list = mutableListOf<Any?>()
            pos++ // skip [
            skipWhitespace()
            if (pos < json.length && json[pos] == ']') {
                pos++
                return list
            }
            while (pos < json.length) {
                list.add(parseValue())
                skipWhitespace()
                if (pos < json.length && json[pos] == ',') {
                    pos++
                } else {
                    break
                }
            }
            skipWhitespace()
            if (pos < json.length && json[pos] == ']') pos++
            return list
        }

        private fun parseString(): String {
            skipWhitespace()
            expect('"')
            val sb = StringBuilder()
            while (pos < json.length && json[pos] != '"') {
                if (json[pos] == '\\') {
                    pos++
                    if (pos < json.length) {
                        when (json[pos]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                if (pos + 4 < json.length) {
                                    val hex = json.substring(pos + 1, pos + 5)
                                    sb.append(hex.toInt(16).toChar())
                                    pos += 4
                                }
                            }
                            else -> sb.append(json[pos])
                        }
                    }
                } else {
                    sb.append(json[pos])
                }
                pos++
            }
            if (pos < json.length) pos++ // skip closing "
            return sb.toString()
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < json.length && json[pos] == '-') pos++
            while (pos < json.length && json[pos].isDigit()) pos++
            var isDouble = false
            if (pos < json.length && json[pos] == '.') {
                isDouble = true
                pos++
                while (pos < json.length && json[pos].isDigit()) pos++
            }
            if (pos < json.length && (json[pos] == 'e' || json[pos] == 'E')) {
                isDouble = true
                pos++
                if (pos < json.length && (json[pos] == '+' || json[pos] == '-')) pos++
                while (pos < json.length && json[pos].isDigit()) pos++
            }
            val numStr = json.substring(start, pos)
            return if (isDouble) {
                numStr.toDouble()
            } else {
                val longVal = numStr.toLong()
                if (longVal in Int.MIN_VALUE..Int.MAX_VALUE) longVal.toInt() else longVal
            }
        }

        private fun parseBoolean(): Boolean {
            return if (json.startsWith("true", pos)) {
                pos += 4
                true
            } else {
                pos += 5
                false
            }
        }

        private fun parseNull(): Any? {
            pos += 4
            return null
        }

        private fun skipWhitespace() {
            while (pos < json.length && json[pos].isWhitespace()) pos++
        }

        private fun expect(ch: Char) {
            if (pos < json.length && json[pos] == ch) {
                pos++
            }
        }
    }
}

/**
 * HTTP request layer for kwtSMS API. Uses java.net.HttpURLConnection (no dependencies).
 */
internal object ApiRequest {

    const val BASE_URL = "https://www.kwtsms.com/API"
    const val TIMEOUT_MS = 15_000
    private const val MAX_RESPONSE_SIZE = 1_048_576 // 1 MB

    /**
     * Sets each plain credit key to its *-exact value when that is a number; the *-exact keys stay.
     * Returns the same map when no *-exact key is present.
     * prefer *-exact credit fields
     */
    fun preferExactCredits(parsed: Map<String, Any?>): Map<String, Any?> {
        val keys = listOf("available", "purchased", "points-charged", "balance-after")
        if (keys.none { parsed["$it-exact"] is Number }) return parsed
        val out = LinkedHashMap(parsed)
        for (k in keys) {
            val exact = parsed["$k-exact"]
            if (exact is Number) out[k] = exact
        }
        return out
    }

    /**
     * Make a POST request to a kwtSMS API endpoint.
     *
     * @param endpoint API endpoint name (e.g., "send", "balance")
     * @param payload Request body as a map
     * @param logFile Path to JSONL log file (empty string to disable logging)
     * @param userAgent User-Agent header
     * @return Parsed JSON response as a map
     * @throws ApiException on network or parsing errors
     */
    fun post(
        endpoint: String,
        payload: Map<String, Any?>,
        logFile: String = "",
        userAgent: String = KwtSMS.buildUserAgent(),
        baseUrl: String = BASE_URL, // overridden only by tests
        timeoutMs: Int = TIMEOUT_MS
    ): Map<String, Any?> {
        val url = "$baseUrl/$endpoint/"
        val jsonBody = JsonUtils.toJson(payload)
        var responseBody = ""
        val isSend = endpoint == "send"
        // Once connected, a failed send may already be at the server.
        var mayHaveSent = false
        fun failure(message: String) =
            if (mayHaveSent) UnknownOutcomeException(message) else ApiException(message)

        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Accept", "application/json")
            // "kwtsms-kotlin/<version>", prefixed by the app token when given.
            connection.setRequestProperty("User-Agent", userAgent)
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.instanceFollowRedirects = false
            connection.doOutput = true

            val bodyBytes = jsonBody.toByteArray(Charsets.UTF_8)
            if (isSend) {
                // Streaming mode stops the JDK from silently sending a POST a second time.
                connection.setFixedLengthStreamingMode(bodyBytes.size)
            }
            // DNS, refused, connect timeout and TLS failures surface here, before anything is written.
            connection.connect()
            mayHaveSent = isSend

            // Write request body
            connection.outputStream.use { out ->
                out.write(bodyBytes)
                out.flush()
            }

            // Read response (including error responses: kwtSMS returns JSON in 4xx bodies)
            val stream = try {
                connection.inputStream
            } catch (e: SocketTimeoutException) {
                throw e
            } catch (e: Exception) {
                // An error status with no body is an answer; no status at all is a broken connection.
                connection.errorStream ?: if (isSend && connection.responseCode < 400) throw e else null
            }
            val status = connection.responseCode
            val unreadable = "kwtSMS gave an answer that could not be read (HTTP $status)"

            responseBody = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                    val sb = StringBuilder()
                    val buf = CharArray(8192)
                    var total = 0
                    var n: Int
                    while (reader.read(buf).also { n = it } != -1 && total < MAX_RESPONSE_SIZE) {
                        sb.append(buf, 0, n)
                        total += n
                    }
                    sb.toString()
                }
            } else {
                ""
            }

            connection.disconnect()

            if (responseBody.isBlank()) {
                Logger.writeLog(logFile, endpoint, payload, "", false, "Empty response")
                throw failure(unreadable)
            }

            @Suppress("UNCHECKED_CAST")
            val parsed = runCatching { JsonUtils.parseJson(responseBody) }.getOrNull() as? Map<String, Any?>
            if (parsed == null) {
                Logger.writeLog(logFile, endpoint, payload, responseBody, false, unreadable)
                throw failure(unreadable)
            }

            if (isSend && !isClearAnswer(parsed, status)) {
                val msg = if (status in 300..399 || status >= 500) "HTTP $status from API" else "Reply without a result"
                Logger.writeLog(logFile, endpoint, payload, responseBody, false, msg)
                throw failure(msg)
            }

            val isOk = parsed["result"]?.toString() == "OK"
            Logger.writeLog(logFile, endpoint, payload, responseBody, isOk)

            return preferExactCredits(parsed) // prefer *-exact credit fields
        } catch (e: SocketTimeoutException) {
            Logger.writeLog(logFile, endpoint, payload, responseBody, false, "Request timed out after ${timeoutMs}ms")
            throw failure("Request timed out after ${timeoutMs}ms")
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "Unknown network error"
            Logger.writeLog(logFile, endpoint, payload, responseBody, false, msg)
            throw failure("Network error: $msg")
        }
    }

    /** A redirect or a null result says nothing. An ERR code is final; OK or ERROR only below HTTP 500. */
    private fun isClearAnswer(reply: Map<String, Any?>, status: Int): Boolean {
        if (status in 300..399 || (reply.containsKey("result") && reply["result"] == null)) return false
        val result = reply["result"]?.toString()
        if (result != "OK" && reply["code"]?.toString()?.startsWith("ERR") == true) return true
        return status < 500 && (result == "OK" || result == "ERROR")
    }
}

/**
 * Exception for API communication errors.
 */
open class ApiException(message: String) : Exception(message)

/** A send failed after the request may have reached kwtSMS; it may have been accepted. */
internal class UnknownOutcomeException(message: String) : ApiException(message)
