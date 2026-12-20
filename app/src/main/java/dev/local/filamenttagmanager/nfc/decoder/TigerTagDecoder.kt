package dev.local.filamenttagmanager.nfc.decoder

import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.MaterialNormalizer
import dev.local.filamenttagmanager.model.SignatureStatus
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.model.toHexString
import dev.local.filamenttagmanager.model.u16Be
import dev.local.filamenttagmanager.model.u24Be
import dev.local.filamenttagmanager.model.u32Be

/**
 * TigerTag v2.3 バイナリ仕様（pages 0x04..0x27, Big-Endian）デコーダー。
 * 参照: https://github.com/TigerTag-Project/TigerTag-RFID-Guide
 */
object TigerTagDecoder {
    const val MAGIC_STANDARD: Long = 0x5BF59264L
    const val MAGIC_PLUS: Long = 0xBC0FCB97L
    const val MAGIC_INIT: Long = 0x6C41A2E1L

    private const val TYPE_FILAMENT = 0x8E
    private const val TYPE_RESIN = 0xAD

    // よく使う代表ID（完全版は assets/db/id_*.json を同梱して差し替え可能）
    private val materialNames = mapOf(
        0x954B to "PLA",
        0x6025 to "PLA High Speed",
        0x5042 to "ABS",
        0xBF92 to "ABS-GF"
    )

    private val brandNames = mapOf(
        0xC5DC to "Polymaker",
        0x8933 to "Bambu Lab",
        0x694C to "Creality",
        0x4E19 to "Rosa3D",
        0xBBFA to "3DXtech",
        0xBBDA to "eSun",
        0xBE94 to "R3D",
        0xCA91 to "Sunlu"
    )

    fun isTigerTagHeader(page04: ByteArray): Boolean {
        if (page04.size < 4) return false
        val magic = page04.u32Be(0)
        return magic == MAGIC_STANDARD || magic == MAGIC_PLUS || magic == MAGIC_INIT
    }

    /**
     * payload: page 0x04 から始まる 80バイト以上（署名含むなら144バイト）の配列。
     */
    fun decode(uid: ByteArray?, payload: ByteArray): Result<FilamentProfile> {
        if (payload.size < 80) {
            return Result.failure(IllegalArgumentException("TigerTagペイロード長が不足しています (${payload.size} B)"))
        }

        val magic = payload.u32Be(0)
        if (magic == MAGIC_INIT) {
            return Result.failure(IllegalArgumentException("未書き込みの TigerTag Init タグです"))
        }
        if (magic != MAGIC_STANDARD && magic != MAGIC_PLUS) {
            return Result.failure(IllegalArgumentException("TigerTagのマジック値ではありません: 0x${magic.toString(16)}"))
        }

        val typeId = payload[12].toInt() and 0xFF
        if (typeId == TYPE_RESIN) {
            return Result.failure(IllegalArgumentException("レジン用TigerTagのため、ACE 2 Pro用フィラメントには変換できません"))
        }
        if (typeId != TYPE_FILAMENT) {
            return Result.failure(IllegalArgumentException("未対応のTigerTag種別です: 0x${typeId.toString(16)}"))
        }

        val warnings = mutableListOf<String>()

        val materialId = payload.u16Be(8)
        val rawMaterial = materialNames[materialId] ?: run {
            warnings += "材料ID (0x${materialId.toString(16).uppercase()}) はローカル辞書に未登録です。材料を確認してください"
            "PLA"
        }
        val normalizedMaterial = MaterialNormalizer.normalize(rawMaterial)

        val diameterId = payload[13].toInt() and 0xFF
        val diameterMm = when (diameterId) {
            0x38 -> 1.75
            0xDD -> 2.85
            else -> {
                warnings += "径IDが不明なため 1.75mm として仮設定しました"
                1.75
            }
        }

        val brandId = payload.u16Be(14)
        val brand = brandNames[brandId] ?: "Unknown (0x${brandId.toString(16).uppercase()})"

        val r = payload[16].toInt() and 0xFF
        val g = payload[17].toInt() and 0xFF
        val b = payload[18].toInt() and 0xFF
        val a = payload[19].toInt() and 0xFF
        val primaryColor = ((if (a == 0) 0xFF else a) shl 24) or (r shl 16) or (g shl 8) or b

        val measure = payload.u24Be(20)
        val unitId = payload[23].toInt() and 0xFF
        val initialGrams = when (unitId) {
            0x15 -> measure // g
            0x23 -> measure * 1000 // Kg -> g
            else -> measure
        }

        val measureAvailable = payload.u24Be(76)
        val weightGrams = when {
            measureAvailable in 1..10000 -> {
                val availGrams = if (unitId == 0x23 && measureAvailable <= 10) {
                    measureAvailable * 1000
                } else {
                    measureAvailable
                }
                if (availGrams != initialGrams) {
                    warnings += "残量値 ${availGrams}g を反映しています（製造時: ${initialGrams}g）"
                }
                availGrams
            }
            initialGrams in 1..10000 -> initialGrams
            else -> 1000
        }

        val defaults = MaterialNormalizer.defaultsFor(normalizedMaterial)
        val nozzleMin = payload.u16Be(24).let { if (it in 100..450) it else defaults.nozzleMin }
        val nozzleMax = payload.u16Be(26).let { if (it in 100..450) it else defaults.nozzleMax }
        val dryTemp = (payload[28].toInt() and 0xFF).takeIf { it in 25..150 }
        val dryTime = (payload[29].toInt() and 0xFF).takeIf { it in 1..48 }
        val bedMin = (payload[30].toInt() and 0xFF).let { if (it in 20..150) it else defaults.bedMin }
        val bedMax = (payload[31].toInt() and 0xFF).let { if (it in 20..150) it else defaults.bedMax }

        val extraColors = mutableListOf<Int>()
        val c2r = payload[36].toInt() and 0xFF
        val c2g = payload[37].toInt() and 0xFF
        val c2b = payload[38].toInt() and 0xFF
        if (c2r != 0 || c2g != 0 || c2b != 0) {
            extraColors += (0xFF000000.toInt() or (c2r shl 16) or (c2g shl 8) or c2b)
        }
        val c3r = payload[40].toInt() and 0xFF
        val c3g = payload[41].toInt() and 0xFF
        val c3b = payload[42].toInt() and 0xFF
        if (c3r != 0 || c3g != 0 || c3b != 0) {
            extraColors += (0xFF000000.toInt() or (c3r shl 16) or (c3g shl 8) or c3b)
        }
        if (extraColors.isNotEmpty()) {
            warnings += "多色タグを検出しました（ACE 2 Pro側の表示は基本1色目のみ）"
        }

        val sigStatus = if (payload.size >= 144 && payload.sliceArray(80 until 144).any { it != 0.toByte() }) {
            SignatureStatus.UNKNOWN // Phase 2 で ECDSA-P256 オフライン検証を追加予定
        } else {
            SignatureStatus.UNSIGNED
        }

        return Result.success(
            FilamentProfile(
                sourceFormat = TagFormat.TIGER_TAG,
                sourceUidHex = uid?.toHexString(),
                brand = brand,
                material = normalizedMaterial,
                materialDetail = rawMaterial.takeIf { it != normalizedMaterial },
                colorArgb = primaryColor,
                extraColorsArgb = extraColors,
                diameterMm = diameterMm,
                nozzleTempMinC = nozzleMin,
                nozzleTempMaxC = nozzleMax,
                bedTempMinC = bedMin,
                bedTempMaxC = bedMax,
                weightGrams = weightGrams,
                dryingTempC = dryTemp,
                dryingTimeHours = dryTime,
                signatureStatus = sigStatus,
                warnings = warnings
            )
        )
    }
}
