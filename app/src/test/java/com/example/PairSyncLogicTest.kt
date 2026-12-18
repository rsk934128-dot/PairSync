package com.example

import com.example.data.local.ConnectionBannerState
import com.example.data.local.resolveConnectionTransition
import com.example.data.model.DeviceIdentity
import com.example.data.model.SyncRequestType
import com.example.data.remote.PairSyncRepository
import com.example.ui.computeRemainingSeconds
import com.example.ui.formatCountdownMmSs
import com.example.ui.generateQrMatrix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PairSyncLogicTest {

    @Test
    fun `parseSyncCode extracts code from QR deep link URI`() {
        val code = PairSyncRepository.parseSyncCode("pairsync://join/789241?host=abcd1234")
        assertEquals("789241", code)
    }

    @Test
    fun `parseSyncCode handles uppercase scheme and query params`() {
        val code = PairSyncRepository.parseSyncCode("PAIRSYNC://JOIN/482910?host=FF99AA11")
        assertEquals("482910", code)
    }

    @Test
    fun `parseSyncCode strips spaces and punctuation from manual input`() {
        val code = PairSyncRepository.parseSyncCode(" 789 241! ")
        assertEquals("789241", code)
    }

    @Test
    fun `parseSyncCode truncates oversized strings to 12 chars`() {
        val code = PairSyncRepository.parseSyncCode("ABCDEFGHIJKLMNOP")
        assertEquals("ABCDEFGHIJKL", code)
    }

    @Test
    fun `SyncRequestType safeValueOf falls back gracefully on unknown value`() {
        assertEquals(SyncRequestType.DATA_SYNC, SyncRequestType.safeValueOf("DATA_SYNC"))
        assertEquals(SyncRequestType.ACTION_TRIGGER, SyncRequestType.safeValueOf("ACTION_TRIGGER"))
        assertEquals(SyncRequestType.PERMISSION, SyncRequestType.safeValueOf("UNKNOWN_LEGACY"))
        assertEquals(SyncRequestType.PERMISSION, SyncRequestType.safeValueOf(null))
    }

    @Test
    fun `generateQrMatrix produces square bit matrix for valid payload`() {
        val matrix = generateQrMatrix("pairsync://join/789241?host=12345678")
        assertNotNull(matrix)
        assertTrue(matrix!!.size > 0)
        assertEquals(matrix.size * matrix.size, matrix.bits.size)
        assertNull(generateQrMatrix("   "))
    }

    @Test
    fun `DeviceIdentity shortTag returns 8-char uppercase prefix`() {
        val id = DeviceIdentity(deviceId = "a1b2c3d4-e5f6-7890-abcd-ef1234567890")
        assertEquals("A1B2C3D4", id.shortTag)
    }

    @Test
    fun `computeRemainingSeconds clamps negative and null expiry to zero`() {
        assertEquals(0L, computeRemainingSeconds(null, 1000L))
        assertEquals(0L, computeRemainingSeconds(950L, 1000L))
        assertEquals(125L, computeRemainingSeconds(1125L, 1000L))
    }

    @Test
    fun `formatCountdownMmSs formats minutes and seconds with zero padding`() {
        assertEquals("00:00", formatCountdownMmSs(0L))
        assertEquals("00:09", formatCountdownMmSs(9L))
        assertEquals("14:58", formatCountdownMmSs(898L))
    }

    @Test
    fun `resolveConnectionTransition handles offline and reconnection states`() {
        assertEquals(ConnectionBannerState.NONE, resolveConnectionTransition(null, true))
        assertEquals(ConnectionBannerState.OFFLINE, resolveConnectionTransition(null, false))
        assertEquals(ConnectionBannerState.OFFLINE, resolveConnectionTransition(true, false))
        assertEquals(ConnectionBannerState.RECONNECTED, resolveConnectionTransition(false, true))
        assertEquals(ConnectionBannerState.NONE, resolveConnectionTransition(true, true))
    }

    @Test
    fun `parseRemoteHardwareAction detects camera lens and microphone triggers`() {
        val backCam = com.example.data.model.SyncRequest(
            requestType = SyncRequestType.ACTION_TRIGGER.name,
            title = "Open Remote Camera",
            payload = "ACTION:OPEN_CAMERA|lens=back"
        )
        val frontCam = com.example.data.model.SyncRequest(
            requestType = SyncRequestType.ACTION_TRIGGER.name,
            title = "Open Remote Camera",
            payload = "ACTION:OPEN_CAMERA|lens=front"
        )
        val mic = com.example.data.model.SyncRequest(
            requestType = SyncRequestType.ACTION_TRIGGER.name,
            title = "Open Remote Microphone",
            payload = "ACTION:OPEN_MIC|mode=monitor"
        )
        val nonAction = com.example.data.model.SyncRequest(
            requestType = SyncRequestType.PERMISSION.name,
            title = "Open Camera",
            payload = "ACTION:OPEN_CAMERA"
        )

        assertEquals(com.example.ui.RemoteHardwareAction.CAMERA_BACK, com.example.ui.parseRemoteHardwareAction(backCam))
        assertEquals(com.example.ui.RemoteHardwareAction.CAMERA_FRONT, com.example.ui.parseRemoteHardwareAction(frontCam))
        assertEquals(com.example.ui.RemoteHardwareAction.MICROPHONE, com.example.ui.parseRemoteHardwareAction(mic))
        assertNull(com.example.ui.parseRemoteHardwareAction(nonAction))
    }
}
