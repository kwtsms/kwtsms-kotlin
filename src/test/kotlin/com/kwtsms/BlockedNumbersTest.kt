package com.kwtsms

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicInteger

/** ERR038 and "blocked-numbers", against a local server; no internet. */
class BlockedNumbersTest {

    private val phone = "96550000001"
    private val other = "96550000002"
    private val many = (0..200).map { (96550000100L + it).toString() }

    private val requests = AtomicInteger()
    private var server: HttpServer? = null

    @AfterEach
    fun stop() {
        server?.stop(0)
    }

    /** Client of a server that gives the nth request the nth body; the last body repeats. */
    private fun client(status: Int, vararg bodies: String): KwtSMS {
        val s = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        s.createContext("/") { exchange ->
            val n = requests.incrementAndGet()
            exchange.requestBody.readBytes()
            val body = bodies[minOf(n, bodies.size) - 1].toByteArray()
            exchange.sendResponseHeaders(status, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        s.start()
        server = s
        val sms = KwtSMS("kotlin_your_api_user", "kotlin_your_api_pass", "TEST", true, "")
        sms.baseUrl = "http://127.0.0.1:${s.address.port}/API"
        return sms
    }

    @Test
    fun `all blocked is final`() {
        val sms = client(406, """{"result": "ERROR", "code": "ERR038", "description": "Blocked."}""")
        val r = sms.send(phone, "Hello", clientRef = "ref")
        assertEquals("ERROR", r.result)
        assertEquals("ERR038", r.code)
        assertEquals("Blocked.", r.description)
        assertEquals(
            "The number does not accept SMS from kwtSMS. Nothing was charged. Do not send to this number again.",
            r.action
        )
        assertEquals(1, requests.get())
        // The reference is free: other content with it is sent, not refused as reused.
        assertEquals("ERR038", sms.send(phone, "Other", clientRef = "ref").code)
        assertEquals(2, requests.get())
    }

    @Test
    fun `blocked numbers of an OK answer are readable and kept for the reference`() {
        val sms = client(200, """{"result":"OK","msg-id":"abc","blocked-numbers":["$other"],"new-field":{"a":1}}""")
        val r = sms.send("$phone,$other", "Hello", clientRef = "ref")
        assertEquals("OK", r.result)
        assertEquals(listOf(other), r.blockedNumbers)
        val again = sms.send("$phone,$other", "Hello", clientRef = "ref")
        assertTrue(again.alreadySent)
        assertEquals(listOf(other), again.blockedNumbers)
        assertEquals(1, requests.get())
    }

    @Test
    fun `no blocked numbers is an empty list`() {
        val r = client(200, """{"result":"OK","msg-id":"abc"}""").send(phone, "Hello")
        assertEquals("OK", r.result)
        assertTrue(r.blockedNumbers.isEmpty())
    }

    @Test
    fun `blocked numbers of all batches are joined`() {
        val first = """{"result":"OK","msg-id":"a","blocked-numbers":["first"]}"""
        val second = """{"result":"OK","msg-id":"b","blocked-numbers":["second"]}"""
        val sms = client(200, first, second, first, second)
        assertEquals(listOf("first", "second"), sms.send(many, "Hello").blockedNumbers)
        assertEquals(listOf("first", "second"), sms.sendBulk(many, "Hello").blockedNumbers)
    }
}
