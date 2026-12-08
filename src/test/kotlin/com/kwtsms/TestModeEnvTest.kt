/*
 * FILE:      src/test/kotlin/com/kwtsms/TestModeEnvTest.kt
 * CREATED:   2026-12-08 14:26 +03
 * TASK:      #2172
 * WHAT:      KWTSMS_TEST_MODE parsing: 1, true, yes, on enable test mode (any case, trimmed).
 * WHY:       only "1" was accepted, so KWTSMS_TEST_MODE=true sent live SMS.
 */
package com.kwtsms

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TestModeEnvTest {

    @Test
    fun `on values enable test mode`() {
        for (v in listOf("1", "true", "TRUE", " yes ", "on")) {
            assertTrue(KwtSMS.parseTestMode(v), "KWTSMS_TEST_MODE=\"$v\"")
        }
    }

    @Test
    fun `off values and unset keep test mode off`() {
        for (v in listOf("0", "false", "", null)) {
            assertFalse(KwtSMS.parseTestMode(v), "KWTSMS_TEST_MODE=\"$v\"")
        }
    }
}
