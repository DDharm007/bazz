package com.example.deviceengine

/**
 * Strict device filter ensuring BAZZ only discovers, connects to, and tracks the user's
 * OnePlus Nord earbuds — completely ignoring TVs, smartwatches, speakers, laptops, cars,
 * and all other household Bluetooth/BLE appliances.
 */
object OnePlusNordDeviceFilter {

    private val blockedApplianceTokens = listOf(
        "tv", "bravia", "samsung", "lg ", "webos", "fire", "chromecast", "roku", "projector",
        "watch", "band", "fit", "garmin", "amazfit", "ring",
        "laptop", "macbook", "ipad", "iphone", "desktop", "pc", "printer", "scanner", "pad",
        "fridge", "refrigerator", "washer", "dryer", "ac ", "aircon", "fan", "bulb", "plug", "vacuum", "purifier",
        "speaker", "soundbar", "echo", "alexa", "homepod", "nest", "car", "honda", "hyundai", "suzuki", "toyota", "maruti",
        "keyboard", "mouse", "controller", "gamepad", "pen", "pencil", "scale", "lock"
    )

    fun isOnePlusNordEarbuds(name: String?): Boolean {
        val low = name?.lowercase()?.trim().orEmpty()
        if (low.isBlank()) return false
        if (blockedApplianceTokens.any { low.contains(it) }) return false
        return (low.contains("oneplus") && low.contains("nord")) ||
            low.contains("nord buds")
    }
}
