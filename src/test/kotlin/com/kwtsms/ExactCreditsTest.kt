/*
 * FILE:      src/test/kotlin/com/kwtsms/ExactCreditsTest.kt
 * CREATED:   2026-12-09 15:36 +03
 * TASK:      #2172
 * WHAT:      *-exact credit fields: the plain key takes the exact value; answers without them are unchanged.
 * WHY:       accounts with a credit factor above 1.00 get rounded plain fields plus decimal *-exact fields.
 */
package com.kwtsms

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ExactCreditsTest {

    private fun load(json: String): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        return ApiRequest.preferExactCredits(JsonUtils.parseJson(json) as Map<String, Any?>)
    }

    // 2026-12-09 15:36 +03: prefer *-exact credit fields (#2172)
    @Test
    fun `balance - exact wins`() {
        val r = load("{\"result\":\"OK\",\"available\":44,\"purchased\":0,\"available-exact\":44.5,\"purchased-exact\":0}")
        assertEquals(44.5, KwtSMS("kotlin_username", "kotlin_password", logFile = "").asDouble(r["available"]))
        assertEquals(0.0, KwtSMS("kotlin_username", "kotlin_password", logFile = "").asDouble(r["purchased"]))
        assertEquals(44.5, r["available-exact"].toString().toDouble())
    }

    // 2026-12-09 15:36 +03: prefer *-exact credit fields (#2172)
    @Test
    fun `send - exact wins`() {
        val r = load("{\"result\":\"OK\",\"numbers\":1,\"points-charged\":3,\"balance-after\":44," +
            "\"points-charged-exact\":2.5,\"balance-after-exact\":44.5}")
        val sms = KwtSMS("kotlin_username", "kotlin_password", logFile = "")
        assertEquals(2.5, sms.asDouble(r["points-charged"]))
        assertEquals(44.5, sms.asDouble(r["balance-after"]))
        assertEquals(2.5, sms.asDouble(r["points-charged-exact"]))
    }

    // 2026-12-09 15:36 +03: prefer *-exact credit fields (#2172)
    @Test
    fun `no exact keys - unchanged`() {
        val r = load("{\"result\":\"OK\",\"numbers\":1,\"points-charged\":3,\"balance-after\":44}")
        val sms = KwtSMS("kotlin_username", "kotlin_password", logFile = "")
        assertEquals(3.0, sms.asDouble(r["points-charged"]))
        assertEquals(44.0, sms.asDouble(r["balance-after"]))
        assertFalse(r.containsKey("points-charged-exact"))
    }
}
