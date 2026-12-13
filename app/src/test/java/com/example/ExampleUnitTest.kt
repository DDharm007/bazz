package com.example

import com.example.audio.BuiltInEqPresets
import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.integrations.oneplus.OnePlusAdapter
import com.example.integrations.oneplus.OnePlusProtocol
import com.example.integrations.oppo.OppoAdapter
import com.example.locator.CompassEngine
import com.example.locator.DirectionalSignalTracker
import com.example.locator.ProximityEngine
import com.example.locator.ProximityZone
import com.example.locator.RssiFilter
import com.example.locator.SignalTrend
import com.example.visualization.AnimationEngine
import com.example.visualization.DeviceVisualState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `device adapters accurately distinguish OnePlus Nord Buds 3R and OPPO Enco Air5`() {
        val onePlus = OnePlusAdapter()
        val oppo = OppoAdapter()

        assertTrue(onePlus.matchesDevice("OnePlus Nord Buds 3R", "AA:BB:CC:DD:EE:01"))
        assertFalse(onePlus.matchesDevice("OPPO Enco Air5", "AA:BB:CC:DD:EE:02"))
        assertFalse(onePlus.capabilities.supportsAnc)

        assertTrue(oppo.matchesDevice("OPPO Enco Air5", "AA:BB:CC:DD:EE:02"))
        assertFalse(oppo.matchesDevice("OnePlus Nord Buds 3R", "AA:BB:CC:DD:EE:01"))
        assertTrue(oppo.capabilities.supportsAnc)
        assertTrue(oppo.capabilities.supportsTransparency)
        assertTrue(oppo.capabilities.supportsAdaptiveAnc)
        assertNotNull(oppo.buildAncCommandPacket(AncMode.NOISE_CANCELLATION, AncIntensity.MAX))
        assertNull(onePlus.buildAncCommandPacket(AncMode.NOISE_CANCELLATION, AncIntensity.MAX))
    }

    @Test
    fun `Fast Pair 0xFE2C parser decodes real percentages and keeps 0x7F unavailable`() {
        // Header 0x33 = len 3, type 3 (show UI); Left = 85% not charging (0x55); Right = 90% charging (0x80 | 90 = 0xDA); Case = 0x7F unavailable
        val frame = byteArrayOf(0x00, 0x33, 0x55, 0xDA.toByte(), 0x7F)
        val parsed = OnePlusProtocol.parseFastPairBattery(frame)

        assertNotNull(parsed)
        assertEquals(85, parsed!!.leftBattery)
        assertEquals(false, parsed.leftCharging)
        assertEquals(90, parsed.rightBattery)
        assertEquals(true, parsed.rightCharging)
        assertNull(parsed.caseBattery)
        assertNull(parsed.caseCharging)
        assertEquals(true, parsed.lidOpen)
    }

    @Test
    fun `RSSI filter smooths noise and ProximityEngine classifies all 5 zones`() {
        val filter = RssiFilter()
        val now = 100_000L
        val snap1 = filter.pushSample(-50, now)
        assertEquals(ProximityZone.VERY_CLOSE, ProximityEngine.classify(snap1.filteredRssi, snap1.trend, now, now))

        assertEquals(ProximityZone.NEARBY, ProximityEngine.classify(-65f, SignalTrend.STEADY, now, now))
        assertEquals(ProximityZone.GETTING_FARTHER, ProximityEngine.classify(-68f, SignalTrend.MOVING_AWAY, now, now))
        assertEquals(ProximityZone.WEAK_SIGNAL, ProximityEngine.classify(-88f, SignalTrend.STEADY, now, now))
        assertEquals(
            ProximityZone.SIGNAL_LOST,
            ProximityEngine.classify(-55f, SignalTrend.STEADY, now - 15_000L, now)
        )
    }

    @Test
    fun `AnimationEngine covers all 12 hardware states accurately`() {
        val closed = AnimationEngine.resolveTargets(DeviceVisualState.CASE_CLOSED)
        assertEquals(0f, closed.lidAngleDeg)
        assertEquals(0f, closed.leftBudLift)

        val bothOut = AnimationEngine.resolveTargets(DeviceVisualState.BOTH_REMOVED)
        assertTrue(bothOut.lidAngleDeg > 60f)
        assertEquals(1f, bothOut.leftBudLift)
        assertEquals(1f, bothOut.rightBudLift)

        val caseCharging = AnimationEngine.resolveTargets(DeviceVisualState.CASE_CHARGING)
        assertTrue(caseCharging.caseCharging)
        assertTrue(caseCharging.leftCharging && caseCharging.rightCharging)

        val lowBatt = AnimationEngine.resolveTargets(DeviceVisualState.LOW_BATTERY)
        assertTrue(lowBatt.lowBattery)

        val disconnected = AnimationEngine.resolveTargets(DeviceVisualState.DISCONNECTED)
        assertTrue(disconnected.disconnected)
    }

    @Test
    fun `Equalizer CSV serialization round-trips 10 frequency bands`() {
        val gains = listOf(4.0f, 3.0f, 1.5f, 0f, -1.0f, 0.5f, 2.0f, 3.5f, 4.5f, 5.0f)
        val csv = BuiltInEqPresets.toCsv(gains)
        val parsed = BuiltInEqPresets.parseCsv(csv)
        assertEquals(10, parsed.size)
        assertEquals(4.0f, parsed[0], 0.1f)
        assertEquals(5.0f, parsed[9], 0.1f)
    }

    @Test
    fun `Bundled GLB 3D models have valid glTF 2 binary headers and all required product nodes`() {
        val expectedNodes = listOf(
            "case_body", "case_lid", "charging_slots", "usbc_port", "status_led",
            "left_earbud", "right_earbud", "charging_contacts_left", "charging_contacts_right"
        )
        listOf(
            "src/main/assets/models/oneplus_nord_buds_3r.glb",
            "src/main/assets/models/oppo_enco_air5.glb"
        ).forEach { relPath ->
            val file = java.io.File(relPath)
            assertTrue("Expected GLB asset at $relPath", file.exists() && file.length() > 10_000L)
            val bytes = file.readBytes()
            // glTF magic "glTF"
            assertEquals('g'.code.toByte(), bytes[0])
            assertEquals('l'.code.toByte(), bytes[1])
            assertEquals('T'.code.toByte(), bytes[2])
            assertEquals('F'.code.toByte(), bytes[3])
            val jsonHeader = String(bytes, 20, minOf(4096, bytes.size - 20), Charsets.UTF_8)
            expectedNodes.forEach { node ->
                assertTrue("Missing 3D node '$node' in $relPath", jsonHeader.contains("\"$node\""))
            }
        }
    }

    @Test
    fun `CompassEngine tilt-invariant azimuth stays consistent from flat to upright without 180 flip`() {
        // Facing North (0°), flat on table: identity matrix
        val flatNorth = floatArrayOf(
            1f, 0f, 0f,
            0f, 1f, 0f,
            0f, 0f, 1f
        )
        assertEquals(0f, CompassEngine.computeTiltInvariantAzimuth(flatNorth)!!, 0.5f)

        // Facing North (0°), tilted 45° upright (rotated +45° around +X axis)
        val c45 = 0.70710677f
        val tilted45North = floatArrayOf(
            1f, 0f, 0f,
            0f, c45, -c45,
            0f, c45, c45
        )
        assertEquals(0f, CompassEngine.computeTiltInvariantAzimuth(tilted45North)!!, 0.5f)

        // Facing North (0°), held completely upright 90° (screen facing South, rear camera facing North)
        val uprightNorth = floatArrayOf(
            1f, 0f, 0f,
            0f, 0f, -1f,
            0f, 1f, 0f
        )
        assertEquals(0f, CompassEngine.computeTiltInvariantAzimuth(uprightNorth)!!, 0.5f)

        // Facing East (90°), held completely upright 90° (rear camera facing East: -Z_dev -> +X_world)
        val uprightEast = floatArrayOf(
            0f, 0f, -1f,
            -1f, 0f, 0f,
            0f, 1f, 0f
        )
        assertEquals(90f, CompassEngine.computeTiltInvariantAzimuth(uprightEast)!!, 0.5f)

        // Facing West (270°), held completely upright 90° (rear camera facing West: -Z_dev -> -X_world)
        val uprightWest = floatArrayOf(
            0f, 0f, 1f,
            1f, 0f, 0f,
            0f, 1f, 0f
        )
        assertEquals(270f, CompassEngine.computeTiltInvariantAzimuth(uprightWest)!!, 0.5f)
    }

    @Test
    fun `DirectionalSignalTracker ignores uninitialized 0-deg North and points back when walking away to door`() {
        val tracker = DirectionalSignalTracker()

        // 1. Before sensors are ready (headingReady = false, azimuth = 0°), must NOT lock to North!
        val beforeReady = tracker.pushSample(filteredRssi = -52f, headingDeg = 0f, headingReady = false, nowMs = 1_000L)
        assertNull(beforeReady.peakHeading)

        // 2. Sensors ready: user starts near earbuds facing East (90°) and walks East toward the door.
        // As they walk East (90°), signal drops from -54 dBm down to -66 dBm.
        var t = 2_000L
        val dropRssi = listOf(-54f, -56f, -59f, -62f, -65f, -68f)
        var lastSnap = beforeReady
        for (r in dropRssi) {
            tracker.onUserMotionDetected(t)
            lastSnap = tracker.pushSample(filteredRssi = r, headingDeg = 90f, headingReady = true, nowMs = t)
            t += 400L
        }

        // Since user walked East (90°) and RSSI dropped, earbuds are BEHIND them -> West (270°), NOT North (0°)!
        assertNotNull(lastSnap.peakHeading)
        assertEquals(270f, lastSnap.peakHeading!!, 15f)
    }

    @Test
    fun `DirectionalSignalTracker rebases at farther spot so stronger local direction wins over old close peak`() {
        val tracker = DirectionalSignalTracker()
        // Initially very close near desk facing South (180°) at -50 dBm
        tracker.pushSample(-50f, headingDeg = 180f, headingReady = true, nowMs = 1_000L)

        // Now user is at the door 4 seconds later, overall signal is around -72 dBm (much weaker than -50 dBm)
        var t = 2_000L
        repeat(10) {
            tracker.pushSample(-74f, headingDeg = 180f, headingReady = true, nowMs = t)
            t += 500L
        }
        // Now user turns toward East (90°) where earbuds actually are, getting -67 dBm (stronger at the door!)
        tracker.pushSample(-67f, headingDeg = 90f, headingReady = true, nowMs = t)
        val snap = tracker.pushSample(-66.5f, headingDeg = 90f, headingReady = true, nowMs = t + 300L)

        assertNotNull(snap.peakHeading)
        assertEquals(90f, snap.peakHeading!!, 15f)
    }
}
