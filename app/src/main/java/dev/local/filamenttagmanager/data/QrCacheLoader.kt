package dev.local.filamenttagmanager.data

import android.content.Context
import dev.local.filamenttagmanager.model.FieldSource
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.MaterialNormalizer
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.model.parseColorHex
import org.json.JSONObject

/**
 * app/src/main/assets/db/exact_cache.json を読み込み、
 * 保存済み・履歴一覧や Level 1 ルックアップに供給する軽量ローダー（org.json使用）。
 */
object QrCacheLoader {
    fun loadSeedProfiles(context: Context): List<FilamentProfile> {
        return runCatching {
            val raw = context.assets.open("db/exact_cache.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val entries = root.optJSONObject("entries") ?: return emptyList()
            val list = mutableListOf<FilamentProfile>()
            val keys = entries.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = entries.optJSONObject(key) ?: continue
                list.add(parseEntry(key, obj))
            }
            list
        }.getOrDefault(emptyList())
    }

    private fun parseEntry(key: String, obj: JSONObject): FilamentProfile {
        val rawMat = obj.optString("material", "").trim()
        val hasMat = rawMat.isNotEmpty()
        val mat = if (hasMat) MaterialNormalizer.normalize(rawMat) else "PLA"
        val def = MaterialNormalizer.defaultsFor(mat)
        val needsReview = obj.optBoolean("needsReview", false)
        val colorStr = obj.optString("colorHex", "#CCCCCC")
        val colorArgb = parseColorHex(colorStr) ?: 0xFFCCCCCC.toInt()
        val hasNozzleMin = obj.has("nozzleTempMinC")
        val hasNozzleMax = obj.has("nozzleTempMaxC")
        val hasBedMin = obj.has("bedTempMinC")
        val hasBedMax = obj.has("bedTempMaxC")
        val hasWeight = obj.has("weightGrams")
        val hasDiam = obj.has("diameterMm")

        val sources = mutableMapOf<String, FieldSource>()
        sources[FilamentProfile.KEY_MATERIAL] = if (hasMat) FieldSource.QR_EXACT_CACHE else FieldSource.MISSING
        sources[FilamentProfile.KEY_COLOR] = if (obj.has("colorHex")) FieldSource.QR_EXACT_CACHE else FieldSource.MISSING
        sources[FilamentProfile.KEY_DIAMETER] = if (hasDiam) FieldSource.QR_EXACT_CACHE else FieldSource.MISSING
        sources[FilamentProfile.KEY_NOZZLE_MIN] = when {
            !hasNozzleMin -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> FieldSource.QR_EXACT_CACHE
        }
        sources[FilamentProfile.KEY_NOZZLE_MAX] = when {
            !hasNozzleMax -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> FieldSource.QR_EXACT_CACHE
        }
        sources[FilamentProfile.KEY_BED_MIN] = when {
            !hasBedMin -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> FieldSource.QR_EXACT_CACHE
        }
        sources[FilamentProfile.KEY_BED_MAX] = when {
            !hasBedMax -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> FieldSource.QR_EXACT_CACHE
        }
        sources[FilamentProfile.KEY_WEIGHT] = if (hasWeight) FieldSource.QR_EXACT_CACHE else FieldSource.MISSING

        val warnings = buildList {
            val notes = obj.optString("notes", "").trim()
            if (notes.isNotEmpty()) add(notes)
        }

        val isUrl = key.startsWith("http://") || key.startsWith("https://")
        return FilamentProfile(
            sourceFormat = if (isUrl) TagFormat.QR_CODE else TagFormat.BARCODE,
            sourceRef = key,
            brand = obj.optString("brand", "").ifBlank { "不明" },
            skuOverride = obj.optString("sku", "").ifBlank { null },
            gtin = if (!isUrl && key.all { it.isDigit() } && key.length in 12..13) key else null,
            dataUrl = obj.optString("sourceUrl", "").ifBlank { if (isUrl) key else null },
            thumbFile = "thumbs/${key.takeLast(12).replace(Regex("[^A-Za-z0-9]"), "_")}.webp",
            material = mat,
            materialDetail = obj.optString("materialDetail", "").ifBlank { null },
            colorArgb = colorArgb,
            colorName = obj.optString("colorName", "").ifBlank { null },
            diameterMm = if (hasDiam) obj.optDouble("diameterMm", 1.75) else 1.75,
            nozzleTempMinC = if (hasNozzleMin) obj.optInt("nozzleTempMinC", def.nozzleMin) else def.nozzleMin,
            nozzleTempMaxC = if (hasNozzleMax) obj.optInt("nozzleTempMaxC", def.nozzleMax) else def.nozzleMax,
            bedTempMinC = if (hasBedMin) obj.optInt("bedTempMinC", def.bedMin) else def.bedMin,
            bedTempMaxC = if (hasBedMax) obj.optInt("bedTempMaxC", def.bedMax) else def.bedMax,
            weightGrams = if (hasWeight) obj.optInt("weightGrams", 1000) else 1000,
            lengthMeters = if (obj.has("lengthMeters")) obj.optInt("lengthMeters") else null,
            fieldSources = sources,
            warnings = warnings
        )
    }
}
