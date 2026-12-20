package dev.local.filamenttagmanager.nfc.decoder

import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.MaterialNormalizer
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.model.parseColorHex
import dev.local.filamenttagmanager.model.toHexString
import org.json.JSONObject

/**
 * OpenSpool（NDEF内のJSONレコード）デコーダー。
 */
object OpenSpoolDecoder {
    fun decodeJson(uid: ByteArray?, jsonText: String): Result<FilamentProfile> {
        return try {
            val obj = JSONObject(jsonText)
            val protocol = obj.optString("protocol", "").lowercase()
            if (protocol != "openspool") {
                return Result.failure(IllegalArgumentException("OpenSpool JSONではありません"))
            }

            val rawType = obj.optString("type", "PLA")
            val material = MaterialNormalizer.normalize(rawType)
            val defaults = MaterialNormalizer.defaultsFor(material)
            val brand = obj.optString("brand", "Generic").ifBlank { "Generic" }
            val subtype = obj.optString("subtype", "").takeIf { it.isNotBlank() }

            val warnings = mutableListOf<String>()
            val colorArgb = parseColorHex(obj.optString("color_hex", "")) ?: run {
                warnings += "色コードが取得できなかったため仮色を設定しました"
                0xFF808080.toInt()
            }

            val minTemp = obj.optString("min_temp", "").toIntOrNull()
                ?: obj.optInt("min_temp", -1).takeIf { it in 100..450 }
                ?: run {
                    warnings += "ノズル下限温度を標準値(${defaults.nozzleMin}℃)で補完しました"
                    defaults.nozzleMin
                }
            val maxTemp = obj.optString("max_temp", "").toIntOrNull()
                ?: obj.optInt("max_temp", -1).takeIf { it in 100..450 }
                ?: run {
                    warnings += "ノズル上限温度を標準値(${defaults.nozzleMax}℃)で補完しました"
                    defaults.nozzleMax
                }

            warnings += "OpenSpoolにベッド温度・重量はないため標準値で補完しました"

            Result.success(
                FilamentProfile(
                    sourceFormat = TagFormat.OPEN_SPOOL,
                    sourceUidHex = uid?.toHexString(),
                    brand = brand,
                    material = material,
                    materialDetail = subtype ?: rawType.takeIf { it != material },
                    colorArgb = colorArgb,
                    nozzleTempMinC = minTemp,
                    nozzleTempMaxC = maxTemp,
                    bedTempMinC = defaults.bedMin,
                    bedTempMaxC = defaults.bedMax,
                    weightGrams = 1000,
                    warnings = warnings
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
