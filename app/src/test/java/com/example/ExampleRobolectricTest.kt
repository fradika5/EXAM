package com.example

import com.example.security.CryptoAuthEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleRobolectricTest {

    @Test
    fun dynamicTotpPin_verifiesWithinWindow() {
        val secret = "EXAMGUARD-TEST-SECRET"
        val now = 1_760_000_000_000L
        val snapshot = CryptoAuthEngine.currentDynamicPin(secret, now)
        assertEquals(6, snapshot.pin.length)
        assertTrue(CryptoAuthEngine.verifyDynamicPin(snapshot.pin, secret, now))
        assertTrue(CryptoAuthEngine.verifyDynamicPin(snapshot.pin, secret, now + 180_000L))
        assertFalse(CryptoAuthEngine.verifyDynamicPin("000000", secret, now))
    }

    @Test
    fun exitAndConfigQr_roundTripCorrectly() {
        val secret = "EXAMGUARD-TEST-SECRET"
        val now = 1_760_000_000_000L
        val exitQr = CryptoAuthEngine.buildExitQrPayload(secret, now)
        assertTrue(CryptoAuthEngine.verifyExitQrPayload(exitQr, secret, now))
        assertFalse(CryptoAuthEngine.verifyExitQrPayload(exitQr, "WRONG-SECRET", now))
    }
}
