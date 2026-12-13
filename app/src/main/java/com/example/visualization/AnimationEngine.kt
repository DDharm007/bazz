package com.example.visualization

enum class DeviceVisualState(val label: String, val shortHint: String) {
    CASE_CLOSED("Case Closed", "Charging case closed"),
    CASE_OPEN("Case Open", "Lid open · Ready"),
    LEFT_REMOVED("Left Removed", "Left earbud out of case"),
    RIGHT_REMOVED("Right Removed", "Right earbud out of case"),
    BOTH_REMOVED("Both Removed", "Both earbuds in use"),
    LEFT_CHARGING("Left Charging", "Left earbud charging in slot"),
    RIGHT_CHARGING("Right Charging", "Right earbud charging in slot"),
    BOTH_CHARGING("Both Charging", "Both earbuds charging in case"),
    CASE_CHARGING("Case Charging", "Charging case power active"),
    FULLY_CHARGED("Fully Charged", "100% charged"),
    DISCONNECTED("Disconnected", "Inactive standby"),
    LOW_BATTERY("Low Battery", "Battery low · Recharge soon")
}

enum class TelemetrySource(val badgeLabel: String) {
    HARDWARE_VERIFIED("Live Hardware"),
    ESTIMATED_STATE("Estimated"),
    INTERACTIVE_PREVIEW("Interactive Preview")
}

data class AnimationTargets(
    val lidAngleDeg: Float,
    val leftBudLift: Float,      // 0f = seated in charging slot, 1f = removed & floating
    val rightBudLift: Float,
    val leftCharging: Boolean,
    val rightCharging: Boolean,
    val caseCharging: Boolean,
    val fullyCharged: Boolean,
    val lowBattery: Boolean,
    val disconnected: Boolean
)

object AnimationEngine {
    fun resolveTargets(state: DeviceVisualState): AnimationTargets = when (state) {
        DeviceVisualState.CASE_CLOSED -> AnimationTargets(
            lidAngleDeg = 0f,
            leftBudLift = 0f,
            rightBudLift = 0f,
            leftCharging = false,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.CASE_OPEN -> AnimationTargets(
            lidAngleDeg = 96f,
            leftBudLift = 0.06f,
            rightBudLift = 0.06f,
            leftCharging = false,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.LEFT_REMOVED -> AnimationTargets(
            lidAngleDeg = 92f,
            leftBudLift = 1f,
            rightBudLift = 0.04f,
            leftCharging = false,
            rightCharging = true,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.RIGHT_REMOVED -> AnimationTargets(
            lidAngleDeg = 92f,
            leftBudLift = 0.04f,
            rightBudLift = 1f,
            leftCharging = true,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.BOTH_REMOVED -> AnimationTargets(
            lidAngleDeg = 78f,
            leftBudLift = 1f,
            rightBudLift = 1f,
            leftCharging = false,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.LEFT_CHARGING -> AnimationTargets(
            lidAngleDeg = 82f,
            leftBudLift = 0f,
            rightBudLift = 0.85f,
            leftCharging = true,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.RIGHT_CHARGING -> AnimationTargets(
            lidAngleDeg = 82f,
            leftBudLift = 0.85f,
            rightBudLift = 0f,
            leftCharging = false,
            rightCharging = true,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.BOTH_CHARGING -> AnimationTargets(
            lidAngleDeg = 76f,
            leftBudLift = 0f,
            rightBudLift = 0f,
            leftCharging = true,
            rightCharging = true,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.CASE_CHARGING -> AnimationTargets(
            lidAngleDeg = 30f,
            leftBudLift = 0f,
            rightBudLift = 0f,
            leftCharging = true,
            rightCharging = true,
            caseCharging = true,
            fullyCharged = false,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.FULLY_CHARGED -> AnimationTargets(
            lidAngleDeg = 86f,
            leftBudLift = 0.14f,
            rightBudLift = 0.14f,
            leftCharging = false,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = true,
            lowBattery = false,
            disconnected = false
        )
        DeviceVisualState.DISCONNECTED -> AnimationTargets(
            lidAngleDeg = 0f,
            leftBudLift = 0f,
            rightBudLift = 0f,
            leftCharging = false,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = false,
            disconnected = true
        )
        DeviceVisualState.LOW_BATTERY -> AnimationTargets(
            lidAngleDeg = 84f,
            leftBudLift = 0.25f,
            rightBudLift = 0.25f,
            leftCharging = false,
            rightCharging = false,
            caseCharging = false,
            fullyCharged = false,
            lowBattery = true,
            disconnected = false
        )
    }
}
