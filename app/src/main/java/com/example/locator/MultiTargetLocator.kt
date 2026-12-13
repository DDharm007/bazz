package com.example.locator

import kotlin.math.abs

/**
 * User-selectable Precision Finder target filter:
 * - ALL: Multi-direction radar showing Left Bud, Right Bud, and Charging Case arrows simultaneously.
 * - BUDS_ONLY: Strictly excludes the Charging Case and tracks ONLY the earbuds (L + R).
 * - LEFT_BUD: Focuses single precision arrow + Left-channel acoustic chime on Left Earbud only.
 * - RIGHT_BUD: Focuses single precision arrow + Right-channel acoustic chime on Right Earbud only.
 * - CHARGING_CASE: Focuses single precision arrow strictly on the Charging Case BLE beacon.
 */
enum class FinderTargetMode(val label: String, val shortLabel: String) {
    ALL("All (3)", "All"),
    BUDS_ONLY("Buds Only", "Buds"),
    LEFT_BUD("Left Bud", "L"),
    RIGHT_BUD("Right Bud", "R"),
    CHARGING_CASE("Case", "Case")
}

enum class TrackedComponent(val shortBadge: String, val displayName: String) {
    LEFT_BUD("L", "Left Bud"),
    RIGHT_BUD("R", "Right Bud"),
    CHARGING_CASE("Case", "Case")
}

enum class RadioLinkType {
    DEDICATED_RADIO,
    SHARED_TWS_LINK,
    NOT_DETECTED
}

data class ComponentTrackSnapshot(
    val component: TrackedComponent,
    val rssiDbm: Float? = null,
    val distanceMeters: Float? = null,
    val bearingDegrees: Float? = null,
    val confidencePercent: Int = 0,
    val radioLinkType: RadioLinkType = RadioLinkType.NOT_DETECTED,
    val isFoundNearby: Boolean = false,
    val manuallyMarkedFound: Boolean = false,
    val sourceLabel: String = "",
    val lastUpdatedMs: Long = 0L,
    val hint: String = "Waiting for signal…"
) {
    val isDetected: Boolean
        get() = radioLinkType != RadioLinkType.NOT_DETECTED && rssiDbm != null

    val shouldShowArrow: Boolean
        get() = isDetected && !isFoundNearby && !manuallyMarkedFound && bearingDegrees != null
}

data class MultiTargetFinderState(
    val selectedMode: FinderTargetMode = FinderTargetMode.ALL,
    val leftBud: ComponentTrackSnapshot = ComponentTrackSnapshot(TrackedComponent.LEFT_BUD),
    val rightBud: ComponentTrackSnapshot = ComponentTrackSnapshot(TrackedComponent.RIGHT_BUD),
    val chargingCase: ComponentTrackSnapshot = ComponentTrackSnapshot(TrackedComponent.CHARGING_CASE),
    val sharesSingleTwsRadio: Boolean = false,
    val statusNote: String = "Tracking Left Bud, Right Bud & Case"
) {
    fun snapshotFor(component: TrackedComponent): ComponentTrackSnapshot = when (component) {
        TrackedComponent.LEFT_BUD -> leftBud
        TrackedComponent.RIGHT_BUD -> rightBud
        TrackedComponent.CHARGING_CASE -> chargingCase
    }

    /** Components included in the user's currently selected mode. */
    fun activeComponentsForMode(): List<ComponentTrackSnapshot> = when (selectedMode) {
        FinderTargetMode.ALL -> listOf(leftBud, rightBud, chargingCase)
        FinderTargetMode.BUDS_ONLY -> listOf(leftBud, rightBud)
        FinderTargetMode.LEFT_BUD -> listOf(leftBud)
        FinderTargetMode.RIGHT_BUD -> listOf(rightBud)
        FinderTargetMode.CHARGING_CASE -> listOf(chargingCase)
    }

    /** Components whose arrows should be drawn right now (detected AND not yet found!). */
    fun visibleArrowTargets(): List<ComponentTrackSnapshot> =
        activeComponentsForMode().filter { it.shouldShowArrow }

    /** True when at least one selected component is detected and ALL detected selected components are found nearby. */
    val allSelectedFound: Boolean
        get() {
            val active = activeComponentsForMode().filter { it.isDetected }
            return active.isNotEmpty() && active.all { it.isFoundNearby || it.manuallyMarkedFound }
        }
}

/**
 * Coordinates 3 independent [DirectionalSignalTracker] pipelines (Left Bud, Right Bud, Charging Case),
 * automatic near-phone arrival dismissal (so found arrows vanish automatically), and manual selection.
 */
class MultiTargetTracker {
    private val trackers = mapOf(
        TrackedComponent.LEFT_BUD to DirectionalSignalTracker(),
        TrackedComponent.RIGHT_BUD to DirectionalSignalTracker(),
        TrackedComponent.CHARGING_CASE to DirectionalSignalTracker()
    )

    private val nearConsecutiveCounts = mutableMapOf(
        TrackedComponent.LEFT_BUD to 0,
        TrackedComponent.RIGHT_BUD to 0,
        TrackedComponent.CHARGING_CASE to 0
    )

    private var state = MultiTargetFinderState()

    fun currentState(): MultiTargetFinderState = state

    fun setMode(mode: FinderTargetMode): MultiTargetFinderState {
        state = state.copy(
            selectedMode = mode,
            statusNote = buildStatusNote(mode, state.sharesSingleTwsRadio, state)
        )
        return state
    }

    fun toggleManualFound(component: TrackedComponent): MultiTargetFinderState {
        val prev = state.snapshotFor(component)
        val nextManual = !(prev.manuallyMarkedFound || prev.isFoundNearby)
        if (!nextManual) {
            nearConsecutiveCounts[component] = 0
        }
        val updated = prev.copy(
            manuallyMarkedFound = nextManual,
            isFoundNearby = if (nextManual) true else false
        )
        state = updateComponent(state, updated)
        return state
    }

    fun resetAll(): MultiTargetFinderState {
        trackers.values.forEach { it.reset() }
        nearConsecutiveCounts.keys.forEach { nearConsecutiveCounts[it] = 0 }
        state = MultiTargetFinderState(selectedMode = state.selectedMode)
        return state
    }

    fun recordVerifiedStep(headingDeg: Float, headingReady: Boolean, nowMs: Long = System.currentTimeMillis()) {
        trackers.values.forEach { it.recordVerifiedStep(headingDeg, headingReady, nowMs) }
    }

    fun pushComponentRssi(
        component: TrackedComponent,
        filteredRssi: Float,
        headingDeg: Float,
        headingReady: Boolean,
        sourceKey: String,
        radioLinkType: RadioLinkType,
        nowMs: Long = System.currentTimeMillis()
    ): MultiTargetFinderState {
        val tracker = trackers.getValue(component)
        val snap = tracker.pushSample(
            filteredRssi = filteredRssi,
            headingDeg = headingDeg,
            headingReady = headingReady,
            sourceKey = sourceKey,
            nowMs = nowMs
        )

        val prev = state.snapshotFor(component)
        val isGatt = sourceKey == BleRadar.SOURCE_GATT
        val enterHereDbm = if (isGatt) -39f else -46f
        val exitHereDbm = enterHereDbm - 4f

        var isFound = prev.isFoundNearby
        if (filteredRssi >= enterHereDbm) {
            val nextCount = (nearConsecutiveCounts[component] ?: 0) + 1
            nearConsecutiveCounts[component] = nextCount
            if (nextCount >= 2) {
                isFound = true
            }
        } else if (filteredRssi < exitHereDbm && !prev.manuallyMarkedFound) {
            nearConsecutiveCounts[component] = 0
            isFound = false
        }

        val updated = prev.copy(
            rssiDbm = filteredRssi,
            distanceMeters = snap.estimatedDistanceMeters,
            bearingDegrees = snap.peakHeading,
            confidencePercent = snap.confidencePercent,
            radioLinkType = radioLinkType,
            isFoundNearby = isFound,
            sourceLabel = sourceKey,
            lastUpdatedMs = nowMs,
            hint = if (isFound || prev.manuallyMarkedFound) "Found right here" else snap.hint
        )

        val nextRaw = updateComponent(state, updated)
        val sharedTws = nextRaw.leftBud.radioLinkType == RadioLinkType.SHARED_TWS_LINK ||
            nextRaw.rightBud.radioLinkType == RadioLinkType.SHARED_TWS_LINK
        state = nextRaw.copy(
            sharesSingleTwsRadio = sharedTws,
            statusNote = buildStatusNote(nextRaw.selectedMode, sharedTws, nextRaw)
        )
        return state
    }

    fun markComponentNotDetected(component: TrackedComponent, nowMs: Long = System.currentTimeMillis()): MultiTargetFinderState {
        val prev = state.snapshotFor(component)
        if (!prev.isDetected) return state
        if ((nowMs - prev.lastUpdatedMs) <= ProximityEngine.SIGNAL_TIMEOUT_MS) return state
        nearConsecutiveCounts[component] = 0
        val updated = prev.copy(
            radioLinkType = RadioLinkType.NOT_DETECTED,
            rssiDbm = null,
            distanceMeters = null,
            isFoundNearby = false,
            hint = when (component) {
                TrackedComponent.CHARGING_CASE -> "Open case lid to wake case signal"
                else -> "Waiting for earbud Bluetooth signal…"
            }
        )
        state = updateComponent(state, updated)
        return state
    }

    private fun updateComponent(base: MultiTargetFinderState, comp: ComponentTrackSnapshot): MultiTargetFinderState {
        val updated = when (comp.component) {
            TrackedComponent.LEFT_BUD -> base.copy(leftBud = comp)
            TrackedComponent.RIGHT_BUD -> base.copy(rightBud = comp)
            TrackedComponent.CHARGING_CASE -> base.copy(chargingCase = comp)
        }
        return updated.copy(statusNote = buildStatusNote(updated.selectedMode, updated.sharesSingleTwsRadio, updated))
    }

    private fun buildStatusNote(
        mode: FinderTargetMode,
        sharedTws: Boolean,
        s: MultiTargetFinderState
    ): String {
        val remaining = s.activeComponentsForMode().count { it.shouldShowArrow }
        val foundCount = s.activeComponentsForMode().count { it.isFoundNearby || it.manuallyMarkedFound }
        return when (mode) {
            FinderTargetMode.ALL -> when {
                s.allSelectedFound -> "All detected pieces found right here"
                foundCount > 0 && remaining > 0 -> "$foundCount found · Tracking $remaining remaining"
                sharedTws && s.chargingCase.isDetected -> "Buds + Case live · Select L or R to chime individually"
                sharedTws -> "Buds live (shared TWS radio) · Open case to detect Case"
                else -> "Tracking Left Bud, Right Bud & Case"
            }
            FinderTargetMode.BUDS_ONLY -> when {
                s.allSelectedFound -> "Earbuds found right here"
                sharedTws -> "Earbuds only (case ignored) · Select L or R to ring one side"
                else -> "Tracking Left & Right earbuds only (case ignored)"
            }
            FinderTargetMode.LEFT_BUD ->
                if (s.leftBud.isFoundNearby || s.leftBud.manuallyMarkedFound) "Left Bud found here"
                else if (sharedTws) "Left Bud mode · Tap Ring for Left-only chime"
                else "Tracking Left Bud only"
            FinderTargetMode.RIGHT_BUD ->
                if (s.rightBud.isFoundNearby || s.rightBud.manuallyMarkedFound) "Right Bud found here"
                else if (sharedTws) "Right Bud mode · Tap Ring for Right-only chime"
                else "Tracking Right Bud only"
            FinderTargetMode.CHARGING_CASE ->
                if (s.chargingCase.isFoundNearby || s.chargingCase.manuallyMarkedFound) "Charging Case found here"
                else if (s.chargingCase.isDetected) "Tracking Charging Case BLE beacon"
                else "Open case lid briefly so it broadcasts its BLE signal"
        }
    }
}
