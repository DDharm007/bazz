package com.example.visualization

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder

enum class EarbudModelAsset(
    val id: String,
    val displayName: String,
    val assetPath: String,
    val dimensionsMm: String,
    val hasTranslucentLid: Boolean,
    val primaryAccentHex: Long,
    val caseBodyHex: Long,
    val caseLidHex: Long
) {
    ONEPLUS_NORD_BUDS_3R(
        id = "oneplus_nord_buds_3r",
        displayName = "OnePlus Nord Buds 3R",
        assetPath = "models/oneplus_nord_buds_3r.glb",
        dimensionsMm = "66.6 × 51.2 × 24.8 mm",
        hasTranslucentLid = false,
        primaryAccentHex = 0xFF4C91C7,
        caseBodyHex = 0xFFE5EFF7,
        caseLidHex = 0xFFF0F6FB
    ),
    OPPO_ENCO_AIR5(
        id = "oppo_enco_air5",
        displayName = "OPPO Enco Air5",
        assetPath = "models/oppo_enco_air5.glb",
        dimensionsMm = "63.2 × 50.0 × 24.0 mm",
        hasTranslucentLid = true,
        primaryAccentHex = 0xFF7CB6E2,
        caseBodyHex = 0xFFD9E9F6,
        caseLidHex = 0xB8CBE3F5
    ),
    UNIVERSAL_AUDIO(
        id = "universal_audio",
        displayName = "Wireless Earbuds",
        assetPath = "models/oneplus_nord_buds_3r.glb",
        dimensionsMm = "Standard TWS Profile",
        hasTranslucentLid = false,
        primaryAccentHex = 0xFF4C91C7,
        caseBodyHex = 0xFFDCE8F1,
        caseLidHex = 0xFFEAF2F8
    )
}

object ModelLoader {
    fun loadGlbBuffer(context: Context, model: EarbudModelAsset): ByteBuffer? {
        return try {
            context.assets.open(model.assetPath).use { input ->
                val bytes = input.readBytes()
                ByteBuffer.allocateDirect(bytes.size)
                    .order(ByteOrder.nativeOrder())
                    .apply {
                        put(bytes)
                        rewind()
                    }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun assetExists(context: Context, model: EarbudModelAsset): Boolean {
        return try {
            context.assets.open(model.assetPath).use { it.available() > 0 }
        } catch (_: Exception) {
            false
        }
    }
}
