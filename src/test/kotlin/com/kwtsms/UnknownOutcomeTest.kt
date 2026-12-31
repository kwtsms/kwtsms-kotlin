/*
 * FILE:      src/test/kotlin/com/kwtsms/UnknownOutcomeTest.kt
 * AUTHOR:    M Alhassoun
 * WHAT:      Unit tests for UNKNOWN_OUTCOME and the client reference on send.
 * WHY:       A send with a lost answer must be reported as unknown and must leave the process at most once.
 * USAGE:     bash ./gradlew test --tests com.kwtsms.UnknownOutcomeTest
 * DEPENDS:   JUnit 5; a local socket server on 127.0.0.1; no internet.
 */
package com.kwtsms

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UnknownOutcomeTest {

    private val phone = "96550000001"
    private val ok = """{"result":"OK","msg-id":"abc","numbers":1,"points-charged":1,"balance-after":9}"""

    private val requests = CopyOnWriteArrayList<String>()
    private var server: ServerSocket? = null

    @AfterEach
    fun stop() {
        server?.close()
    }

    private fun http(status: Int, body: String) =
        "HTTP/1.1 $status X\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}" +
            "\r\nConnection: close\r\n\r\n$body"

    private fun listen() = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")).also { server = it }

    /** The script answers request number n; a null answer closes the connection. */
    private fun serve(script: (Int, Socket) -> String?): String {
        val s = listen()
        thread(isDaemon = true) {
            while (!s.isClosed) {
                val socket = try {
                    s.accept()
                } catch (_: Exception) {
                    break
                }
                thread(isDaemon = true) { handle(socket, script) }
            }
        }
        return "http://127.0.0.1:${s.localPort}/API"
    }

    private fun handle(socket: Socket, script: (Int, Socket) -> String?) {
        try {
            socket.use { s ->
                val input = s.getInputStream()
                val head = ByteArrayOutputStream()
                while (!head.toString("ISO-8859-1").endsWith("\r\n\r\n")) {
                    val b = input.read()
                    if (b < 0) return
                    head.write(b)
                }
                val length = head.toString("ISO-8859-1").split("\r\n")
                    .first { it.lowercase().startsWith("content-length:") }.substring(15).trim().toInt()
                val body = ByteArray(length)
                var read = 0
                while (read < length) {
                    val n = input.read(body, read, length - read)
                    if (n < 0) return
                    read += n
                }
                val number = synchronized(requests) {
                    requests.add(String(body, Charsets.UTF_8))
                    requests.size
                }
                val answer = script(number, s) ?: return
                s.getOutputStream().write(answer.toByteArray())
                s.getOutputStream().flush()
            }
        } catch (_: Exception) {
            // the client hanging up is part of some tests
        }
    }

    private fun client(base: String) =
        KwtSMS("kotlin_your_api_user", "kotlin_your_api_pass", testMode = true).apply {
            baseUrl = base
            timeoutMs = 3000
        }

    private fun assertUnknown(r: SendResult) {
        assertEquals("ERROR", r.result)
        assertEquals("UNKNOWN_OUTCOME", r.code, r.description)
        assertEquals(UNKNOWN_OUTCOME_ACTION, r.action)
        assertNotNull(r.description)
    }

    private fun assertUnknownAfterOneRequest(script: (Int, Socket) -> String?) {
        assertUnknown(client(serve(script)).send(phone, "Hello"))
        Thread.sleep(200)
        assertEquals(1, requests.size, "the send must leave exactly once")
    }

    // no clear answer

    @Test
    fun `read timeout is unknown`() = assertUnknownAfterOneRequest { _, _ ->
        Thread.sleep(5000)
        null
    }

    @Test
    fun `closed connection is unknown and not resent`() = assertUnknownAfterOneRequest { _, _ -> null }

    @Test
    fun `reset connection is unknown and not resent`() = assertUnknownAfterOneRequest { _, s ->
        s.setSoLinger(true, 0)
        null
    }

    @Test
    fun `truncated body is unknown`() = assertUnknownAfterOneRequest { _, _ ->
        "HTTP/1.1 200 X\r\nContent-Length: 100\r\nConnection: close\r\n\r\n{\"res"
    }

    @Test
    fun `server error is unknown`() = assertUnknownAfterOneRequest { _, _ -> http(502, "<html>Bad gateway</html>") }

    @Test
    fun `server error without ERR code is unknown`() = assertUnknownAfterOneRequest { _, _ -> http(500, ok) }

    @Test
    fun `empty reply is unknown`() = assertUnknownAfterOneRequest { _, _ -> http(200, "") }

    @Test
    fun `non JSON reply is unknown`() = assertUnknownAfterOneRequest { _, _ -> http(200, "<html>hello</html>") }

    @Test
    fun `reply without result is unknown`() = assertUnknownAfterOneRequest { _, _ -> http(200, """{"foo":1}""") }

    @Test
    fun `unauthorized without readable body is unknown`() =
        assertUnknownAfterOneRequest { _, _ -> http(401, "{}") }

    // the request never left

    private fun assertNetworkError(base: String) {
        val r = client(base).send(phone, "Hello", clientRef = "ref")
        assertEquals("ERROR", r.result)
        assertNull(r.code, r.description)
        assertNotNull(r.description)
    }

    @Test
    fun `refused connection keeps network error`() {
        val port = ServerSocket(0).use { it.localPort }
        assertNetworkError("http://127.0.0.1:$port/API")
    }

    @Test
    fun `DNS failure keeps network error`() = assertNetworkError("http://no-such-host.invalid/API")

    @Test
    fun `TLS handshake failure keeps network error`() {
        val s = listen()
        thread(isDaemon = true) {
            try {
                s.accept().use {
                    it.getOutputStream().write("not tls\r\n".toByteArray())
                    Thread.sleep(500)
                }
            } catch (_: Exception) {
                // the client aborts the handshake
            }
        }
        assertNetworkError("https://127.0.0.1:${s.localPort}/API")
    }

    // API errors and other calls

    @Test
    fun `ERR code stays at any status`() {
        val statuses = listOf(200, 403, 500)
        val sms = client(serve { n, _ -> http(statuses[n - 1], """{"result":"ERROR","code":"ERR003"}""") })
        repeat(3) { assertEquals("ERR003", sms.send(phone, "Hello").code) }
        assertEquals(3, requests.size)
    }

    @Test
    fun `other calls keep their errors`() {
        val base = serve { n, _ -> if (n == 1) http(502, "<html></html>") else http(500, """{"foo":1}""") }
        val e = assertFailsWith<ApiException> { ApiRequest.post("balance", emptyMap(), baseUrl = base) }
        assertFalse(e is UnknownOutcomeException)
        assertEquals(1, (ApiRequest.post("balance", emptyMap(), baseUrl = base)["foo"] as Number).toInt())
    }

    @Test
    fun `unreadable reply names the HTTP status`() {
        val sms = client(serve { n, _ -> http(502, if (n == 1) "<html>Bad Gateway</html>" else "") })
        repeat(2) {
            val r = sms.send(phone, "Hello")
            assertEquals("UNKNOWN_OUTCOME", r.code)
            assertEquals("kwtSMS gave an answer that could not be read (HTTP 502)", r.description)
        }
        assertEquals(2, requests.size)
    }

    // bulk

    @Test
    fun `send of many numbers lists the failed batches`() {
        val sms = client(serve { n, _ -> if (n == 2) null else http(200, ok) })
        val r = sms.send(numbers(1050), "Hello")
        assertEquals("PARTIAL", r.result)
        assertEquals(1, r.errors.size)
        assertEquals(2, r.errors[0].batch)
        assertEquals("UNKNOWN_OUTCOME", r.errors[0].code)
    }

    private fun numbers(count: Int) = (1..count).map { (96550000000L + it).toString() }

    @Test
    fun `bulk lists the lost batch and continues`() {
        val r = client(serve { n, _ -> if (n == 2) null else http(200, ok) }).sendBulk(numbers(1050), "Hello")
        assertEquals("PARTIAL", r.result)
        assertEquals(3, r.batches)
        assertEquals(2, r.msgIds.size)
        assertEquals(listOf(2 to "UNKNOWN_OUTCOME"), r.errors.map { it.batch to it.code })
        assertEquals(UNKNOWN_OUTCOME_ACTION, r.action)
        assertEquals(3, requests.size)
    }

    @Test
    fun `bulk with nothing accepted and one lost is unknown`() {
        val sms = client(serve { n, _ ->
            if (n == 2) null else http(200, """{"result":"ERROR","code":"ERR010"}""")
        })
        val r = sms.sendBulk(numbers(1050), "Hello")
        assertEquals("ERROR", r.result)
        assertEquals("UNKNOWN_OUTCOME", r.code)
        assertEquals(UNKNOWN_OUTCOME_ACTION, r.action)
        assertEquals("ERR010", r.errors[0].code)
        // no batch is lost on the second run
        assertNull(sms.sendBulk(numbers(1050), "Hello").code)
    }

    @Test
    fun `send over 500 numbers shows the lost batch`() {
        val r = client(serve { n, _ -> if (n == 2) null else http(200, ok) }).send(numbers(1050), "Hello")
        assertEquals("PARTIAL", r.result)
        assertEquals("UNKNOWN_OUTCOME", r.code)
        assertEquals(UNKNOWN_OUTCOME_ACTION, r.action)
        assertEquals(3, requests.size)
    }

    // client reference

    @Test
    fun `bad clientRef sends nothing`() {
        val sms = client(serve { _, _ -> http(200, ok) })
        for (ref in listOf("", "a".repeat(129))) {
            assertEquals("ERR_INVALID_INPUT", sms.send(phone, "Hello", clientRef = ref).code)
        }
        assertEquals("ERR_INVALID_INPUT", sms.send(numbers(501), "Hello", clientRef = "r").code)
        assertEquals(0, requests.size)
        assertEquals("OK", sms.send(phone, "Hello", clientRef = "a".repeat(128)).result)
    }

    @Test
    fun `repeat after OK returns the first result`() {
        val sms = client(serve { _, _ -> http(200, ok) })
        val first = sms.send(phone, "Hello", clientRef = "order-1")
        val second = sms.send(phone, "Hello", null, "order-1")
        assertEquals("abc", second.msgId)
        assertFalse(first.alreadySent)
        assertTrue(second.alreadySent)
        assertEquals(1, requests.size)
        assertFalse(requests[0].contains("order-1"), "the reference is never sent")
    }

    @Test
    fun `repeat after unknown sends nothing`() {
        val sms = client(serve { _, _ -> null })
        assertUnknown(sms.send(phone, "Hello", clientRef = "order-1"))
        assertUnknown(sms.send(phone, "Hello", clientRef = "order-1"))
        assertEquals(1, requests.size)
    }

    @Test
    fun `API error frees the reference`() {
        val sms = client(serve { n, _ ->
            if (n == 1) http(200, """{"result":"ERROR","code":"ERR028"}""") else http(200, ok)
        })
        assertEquals("ERR028", sms.send(phone, "Hello", clientRef = "order-1").code)
        assertEquals("OK", sms.send(phone, "Hello", clientRef = "order-1").result)
        assertEquals(2, requests.size)
    }

    @Test
    fun `network error frees the reference`() {
        val sms = client("http://no-such-host.invalid/API")
        assertNull(sms.send(phone, "Hello", clientRef = "order-1").code)
        sms.baseUrl = serve { _, _ -> http(200, ok) }
        assertEquals("OK", sms.send(phone, "Hello", clientRef = "order-1").result)
    }

    @Test
    fun `same reference while running is refused`() {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        val sms = client(serve { _, _ ->
            arrived.countDown()
            release.await(2, TimeUnit.SECONDS)
            http(200, ok)
        })
        var first: SendResult? = null
        val running = thread { first = sms.send(phone, "Hello", clientRef = "order-1") }
        assertTrue(arrived.await(2, TimeUnit.SECONDS))
        assertEquals("SEND_IN_PROGRESS", sms.send(phone, "Hello", clientRef = "order-1").code)
        release.countDown()
        running.join(5000)
        assertEquals("OK", first?.result)
        assertEquals(1, requests.size)
    }

    @Test
    fun `redirect is an unknown outcome and is not followed`() {
        val redirect = http(307, ok).replace("Connection: close", "Location: /again\r\nConnection: close")
        assertUnknownAfterOneRequest { _, _ -> redirect }
    }

    private fun assertReused(r: SendResult) {
        assertEquals("REFERENCE_REUSED", r.code)
        assertEquals("This client reference was already used for a different message.", r.description)
        assertEquals("Use a new reference for each new message.", r.action)
    }

    @Test
    fun `finished reference with other content is refused`() {
        val sms = client(serve { n, _ -> if (n == 1) http(200, ok) else null })
        assertEquals("OK", sms.send(phone, "Hello", clientRef = "a").result)
        assertReused(sms.send(phone, "Another code", clientRef = "a"))
        assertReused(sms.send("96550000002", "Hello", clientRef = "a"))
        assertReused(sms.send(phone, "Hello", "OTHER", "a"))
        // The refusals left the first result in place.
        assertTrue(sms.send(phone, "Hello", clientRef = "a").alreadySent)
        assertEquals(1, requests.size)

        // The same holds for a reference with an unknown outcome.
        assertUnknown(sms.send(phone, "Hello", clientRef = "b"))
        assertReused(sms.send(phone, "Another code", clientRef = "b"))
        assertEquals(2, requests.size)
    }

    @Test
    fun `number order and duplicates are the same content`() {
        val sms = client(serve { _, _ -> http(200, ok) })
        sms.send("$phone,96550000002", "Hello", clientRef = "a")
        assertTrue(sms.send("96550000002,+$phone,96550000002", "Hello", clientRef = "a").alreadySent)
        assertReused(sms.send(phone, "Hello", clientRef = "a"))
        assertEquals(1, requests.size)
    }

    @Test
    fun `running reference is compared and never dropped`() {
        val arrived = CountDownLatch(1)
        val release = CountDownLatch(1)
        val sms = client(serve { n, _ ->
            if (n == 1) {
                arrived.countDown()
                release.await(120, TimeUnit.SECONDS)
            }
            http(200, ok)
        })
        sms.timeoutMs = 120_000
        var first: SendResult? = null
        val running = thread { first = sms.send(phone, "Hello", clientRef = "a") }
        assertTrue(arrived.await(10, TimeUnit.SECONDS))
        try {
            assertReused(sms.send(phone, "Another code", clientRef = "a"))
            for (i in 0 until 1000) sms.send(phone, "Hello", clientRef = "$i")
            assertEquals("SEND_IN_PROGRESS", sms.send(phone, "Hello", clientRef = "a").code)
            // The oldest finished reference made room instead.
            assertFalse(sms.send(phone, "Hello", clientRef = "0").alreadySent)
        } finally {
            release.countDown()
            running.join(10_000)
        }
        assertEquals("OK", first?.result)
    }

    @Test
    fun `only the last thousand references are kept`() {
        val sms = client(serve { _, _ -> http(200, ok) })
        for (i in 0..1000) sms.send(phone, "Hello", clientRef = "r$i")
        assertEquals(1001, requests.size)
        assertTrue(sms.send(phone, "Hello", clientRef = "r1000").alreadySent)
        assertFalse(sms.send(phone, "Hello", clientRef = "r0").alreadySent)
        assertEquals(1002, requests.size)
    }

    @Test
    fun `replies that are no verdict`() {
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(300, "{\"result\":\"ERROR\",\"code\":\"ERR010\",\"description\":\"x\"}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(307, "{\"result\":\"ERROR\",\"code\":\"ERR010\",\"description\":\"x\"}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(307, "{\"result\":\"OK\",\"msg-id\":\"m1\",\"numbers\":1,\"points-charged\":1,\"balance-after\":9}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(200, "{\"result\":null,\"code\":\"ERR010\"}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(500, "{\"result\":null,\"code\":\"ERR010\"}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(200, "{\"result\":null}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(500, "{\"result\":\"OK\",\"msg-id\":\"m1\",\"numbers\":1,\"points-charged\":1,\"balance-after\":9}") }
        requests.clear()
        assertUnknownAfterOneRequest { _, _ -> http(503, "{\"result\":\"ERROR\",\"code\":\"X1\"}") }
    }
}
