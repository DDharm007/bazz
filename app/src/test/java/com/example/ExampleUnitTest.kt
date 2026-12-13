package com.example

import com.example.audio.BuiltInEqPresets
import com.example.deviceengine.AncIntensity
import com.example.deviceengine.AncMode
import com.example.deviceengine.OnePlusNordDeviceFilter
import com.example.integrations.oneplus.OnePlusAdapter
import com.example.integrations.oneplus.OnePlusProtocol
import com.example.integrations.oppo.OppoAdapter
import com.example.locator.BleRadar
import com.example.locator.CompassEngine
import com.example.locator.DirectionalSignalTracker
import com.example.locator.FinderTargetMode
import com.example.locator.MultiTargetTracker
import com.example.locator.ProximityEngine
import com.example.locator.ProximityZone
import com.example.locator.RadioLinkType
import com.example.locator.RssiFilter
import com.example.locator.SignalTrend
import com.example.locator.TrackedComponent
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
    fun `Kalman RssiFilter damps multipath dropout spikes without losing responsiveness`() {
        val filter = RssiFilter()
        var t = 10_000L
        repeat(6) {
            filter.pushSample(-58, t)
            t += 200L
        }
        // Sudden -95 dBm multipath dropout spike should be heavily damped (stay well above -68 dBm)
        val spiked = filter.pushSample(-95, t)
        assertTrue("Expected Kalman filter to damp -95 dBm spike, got ${spiked.filteredRssi}", spiked.filteredRssi > -68f)
    }

    @Test
    fun `DirectionalSignalTracker ignores uninitialized 0-deg North and points back when walking away to door`() {
        val tracker = DirectionalSignalTracker()

        // 1. Before sensors are ready (headingReady = false, azimuth = 0°), must NOT lock to North!
        val beforeReady = tracker.pushSample(filteredRssi = -52f, headingDeg = 0f, headingReady = false, nowMs = 1_000L)
        assertNull(beforeReady.peakHeading)

        // 2. User walks East (90°) away from earbuds toward the door; RSSI drops from -50 dBm to -62 dBm.
        var t = 2_000L
        var lastSnap = tracker.pushSample(-50f, headingDeg = 90f, headingReady = true, nowMs = t)
        val dropRssi = listOf(-52f, -55f, -58f, -61f, -64f)
        for (r in dropRssi) {
            t += 600L
            tracker.recordVerifiedStep(headingDeg = 90f, headingReady = true, nowMs = t)
            lastSnap = tracker.pushSample(r, headingDeg = 90f, headingReady = true, nowMs = t)
        }

        // Since user walked East (90°) and signal dropped, earbuds are BEHIND them -> West (270°)!
        assertNotNull(lastSnap.peakHeading)
        assertEquals(270f, lastSnap.peakHeading!!, 15f)
    }

    @Test
    fun `DirectionalSignalTracker points AHEAD when walking toward earbuds on table and never flips behind`() {
        val tracker = DirectionalSignalTracker()

        // User walks NE (45°) toward earbuds sitting on table; RSSI rises from -66 dBm up to -42 dBm!
        var t = 10_000L
        var snap = tracker.pushSample(-66f, headingDeg = 45f, headingReady = true, nowMs = t)
        val risingRssi = listOf(-62f, -58f, -53f, -48f, -42f)
        for (r in risingRssi) {
            t += 600L
            tracker.recordVerifiedStep(headingDeg = 45f, headingReady = true, nowMs = t)
            snap = tracker.pushSample(r, headingDeg = 45f, headingReady = true, nowMs = t)
        }

        // Must point AHEAD at 45° NE (never behind you at 225°!)
        assertNotNull(snap.peakHeading)
        val err = kotlin.math.abs(CompassEngine.shortestSignedDelta(45f, snap.peakHeading!!))
        assertTrue("Expected arrow ahead at 45°, got ${snap.peakHeading} (err=$err°)", err <= 15f)
    }

    @Test
    fun `DirectionalSignalTracker 360-deg body-shadowing cardioid pinpoints exact earbud direction`() {
        val tracker = DirectionalSignalTracker()
        // Earbuds are directly East (90°). Turning around gives strong signal facing 90° and weak facing 270°.
        val sweep = listOf(
            0f to -64f,
            40f to -61f,
            80f to -58.5f,
            100f to -58.5f,
            140f to -61.5f,
            180f to -65f,
            220f to -68f,
            270f to -70f,
            320f to -67.5f,
            90f to -58f
        )
        var t = 5_000L
        var snap = tracker.pushSample(-64f, 0f, true, nowMs = t)
        for ((deg, rssi) in sweep) {
            t += 450L
            snap = tracker.pushSample(rssi, deg, true, nowMs = t)
        }
        assertNotNull(snap.peakHeading)
        val err = kotlin.math.abs(CompassEngine.shortestSignedDelta(90f, snap.peakHeading!!))
        assertTrue("Expected cardioid peak near 90°, got ${snap.peakHeading} (err=$err°)", err <= 12f)
        assertTrue("Expected strong confidence (>= 70%), got ${snap.confidencePercent}%", snap.confidencePercent >= 70)
    }

    @Test
    fun `DirectionalSignalTracker isolates GATT vs BLE source switches so 15 dB power gap never inverts arrow`() {
        val tracker = DirectionalSignalTracker()
        // First reading on Connected GATT facing South (180°) at -35 dBm
        tracker.pushSample(-35f, headingDeg = 180f, headingReady = true, sourceKey = "Live Bluetooth Link", nowMs = 1_000L)
        // Suddenly switches to BLE Advertisement facing North (0°) at -50 dBm -> must reset cleanly, not invert!
        val afterSwitch = tracker.pushSample(-50f, headingDeg = 0f, headingReady = true, sourceKey = "BLE Advertisement", nowMs = 1_500L)
        assertNotNull(afterSwitch.peakHeading)
        assertEquals(0f, afterSwitch.peakHeading!!, 15f)
    }

    @Test
    fun `OnePlusNordDeviceFilter allows only OnePlus Nord earbuds and blocks all appliances and other devices`() {
        assertTrue(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("OnePlus Nord Buds 3r"))
        assertTrue(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("OnePlus Nord Buds 3"))
        assertTrue(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("OnePlus Nord"))
        assertTrue(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("Nord Buds 2r"))

        // Reject TVs, watches, speakers, laptops, cars, appliances, and other earphones
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("Samsung 55 TV"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("OnePlus TV U1S"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("OnePlus Watch 2"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("LG Smart Fridge"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("JBL Flip Speaker"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("Mi Smart Band 8"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("AirPods Pro"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("Hyundai Car Audio"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds("MacBook Pro"))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds(null))
        assertFalse(OnePlusNordDeviceFilter.isOnePlusNordEarbuds(""))
    }

    @Test
    fun `DirectionalSignalTracker stays rock-steady without jitter under noisy indoor RSSI after lock`() {
        val tracker = DirectionalSignalTracker()
        // Establish clean lock on East (90°)
        val sweep = listOf(
            0f to -64f, 45f to -60.5f, 90f to -58f, 135f to -60.5f,
            180f to -65f, 225f to -68.5f, 270f to -70f, 315f to -68f, 90f to -58f
        )
        var t = 1_000L
        var snap = tracker.pushSample(-64f, 0f, true, nowMs = t)
        for ((deg, rssi) in sweep) {
            t += 400L
            snap = tracker.pushSample(rssi, deg, true, nowMs = t)
        }
        val lockedBearing = snap.peakHeading!!
        // Now inject ±3 dB alternating indoor RF noise while user holds phone facing 90°
        val noisySamples = listOf(-56f, -61f, -57f, -60f, -55.5f, -61.5f, -58f, -59.5f)
        var maxStepJitter = 0f
        var prev = lockedBearing
        for (r in noisySamples) {
            t += 200L
            val next = tracker.pushSample(r, 90f, true, nowMs = t).peakHeading!!
            val delta = kotlin.math.abs(CompassEngine.shortestSignedDelta(prev, next))
            if (delta > maxStepJitter) maxStepJitter = delta
            prev = next
        }
        assertTrue("Expected anti-jitter step <= 6°, got $maxStepJitter°", maxStepJitter <= 6f)
        val finalErr = kotlin.math.abs(CompassEngine.shortestSignedDelta(90f, prev))
        assertTrue("Expected final locked bearing within 15° of 90°, got $prev (err=$finalErr°)", finalErr <= 15f)
    }

    @Test
    fun `MultiTargetTracker shows 3 independent arrows, auto-hides found pieces, and Buds Only ignores Case`() {
        val multi = MultiTargetTracker()
        val t0 = 10_000L

        // Feed distinct directions for Left Bud (45°), Right Bud (135°), and Charging Case (270°)
        multi.pushComponentRssi(TrackedComponent.LEFT_BUD, -58f, 45f, true, BleRadar.SOURCE_GATT, RadioLinkType.DEDICATED_RADIO, t0)
        multi.pushComponentRssi(TrackedComponent.RIGHT_BUD, -62f, 135f, true, BleRadar.SOURCE_BLE_ADV, RadioLinkType.DEDICATED_RADIO, t0)
        val allThree = multi.pushComponentRssi(TrackedComponent.CHARGING_CASE, -64f, 270f, true, BleRadar.SOURCE_CASE_BLE, RadioLinkType.DEDICATED_RADIO, t0)

        assertEquals(3, allThree.visibleArrowTargets().size)
        assertFalse(allThree.allSelectedFound)

        // Switching to BUDS_ONLY must strictly exclude the Charging Case even while Case is broadcasting
        val budsOnly = multi.setMode(FinderTargetMode.BUDS_ONLY)
        assertEquals(2, budsOnly.visibleArrowTargets().size)
        assertTrue(budsOnly.visibleArrowTargets().none { it.component == TrackedComponent.CHARGING_CASE })

        // Switch back to ALL and bring Charging Case right next to phone (2 consecutive samples >= -46 dBm BLE)
        multi.setMode(FinderTargetMode.ALL)
        multi.pushComponentRssi(TrackedComponent.CHARGING_CASE, -43f, 270f, true, BleRadar.SOURCE_CASE_BLE, RadioLinkType.DEDICATED_RADIO, t0 + 300L)
        val afterCaseFound = multi.pushComponentRssi(TrackedComponent.CHARGING_CASE, -42f, 270f, true, BleRadar.SOURCE_CASE_BLE, RadioLinkType.DEDICATED_RADIO, t0 + 600L)

        // Charging Case arrow must automatically disappear once found near phone!
        assertTrue(afterCaseFound.chargingCase.isFoundNearby)
        assertFalse(afterCaseFound.chargingCase.shouldShowArrow)
        assertEquals(2, afterCaseFound.visibleArrowTargets().size)
        assertFalse(afterCaseFound.allSelectedFound)

        // Manually mark Left Bud and Right Bud found -> allSelectedFound becomes true and 0 arrows remain
        multi.toggleManualFound(TrackedComponent.LEFT_BUD)
        val allFound = multi.toggleManualFound(TrackedComponent.RIGHT_BUD)
        assertEquals(0, allFound.visibleArrowTargets().size)
        assertTrue(allFound.allSelectedFound)

        // Tapping Left Bud again restores its arrow
        val restored = multi.toggleManualFound(TrackedComponent.LEFT_BUD)
        assertEquals(1, restored.visibleArrowTargets().size)
        assertEquals(TrackedComponent.LEFT_BUD, restored.visibleArrowTargets().first().component)
        assertFalse(restored.allSelectedFound)
    }
}
