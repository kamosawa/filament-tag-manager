package dev.local.filamenttagmanager.model

enum class TagFormat(val label: String) {
    TIGER_TAG("TigerTag"),
    OPEN_PRINT_TAG("OpenPrintTag"),
    OPEN_TAG_3D("OpenTag3D"),
    OPEN_SPOOL("OpenSpool"),
    BAMBU_LAB("Bambu Lab"),
    CREALITY_CFS("Creality CFS"),
    ANYCUBIC_ACE("Anycubic ACE"),
    QR_CODE("QRコード"),
    BARCODE("バーコード"),
    MANUAL("手動入力")
}

enum class SignatureStatus(val label: String) {
    NONE("なし"),
    UNSIGNED("未署名"),
    VALID("検証済み"),
    INVALID("署名不一致"),
    UNKNOWN("未検証")
}

enum class FieldSource(val label: String) {
    TAG_VERIFIED("タグ確定"),
    QR_EXACT_CACHE("L1キャッシュ"),
    QR_WEB_OR_RULE("L2ルール抽出"),
    OCR_CANDIDATE("OCR候補"),
    MISSING("未入力"),
    DEFAULT_GUESSED("仮補完"),
    AUTO_ACCEPTED("自動補完確定"),
    USER_EDITED("手動確定")
}

/**
 * Anycubic ACE Page 20 の色バイト順。
 * コミュニティ資料間で ARGB / ABGR の表記差があるため、
 * 実機（Kobra S1 Max + ACE 2 Pro）でのM1確認用に設定から切替可能にしている。
 */
enum class ColorByteOrder(val label: String) {
    ABGR("ABGR (A, B, G, R)"),
    ARGB("ARGB (A, R, G, B)")
}

/**
 * Bambu Lab / TigerTag / OpenPrintTag / Anycubic ACE の全情報を落とさず保持する
 * ロスレス超集合モデル（v2）。
 * 既存Decoder/Encoderとの互換を保つため、コアフィールドは非null既定値とし、
 * 未入力・仮補完状態は fieldSources マップで厳密に管理する。
 */
data class FilamentProfile(
    // --- 識別・来歴 ---
    val sourceFormat: TagFormat,
    val formatVersion: String? = null,
    val sourceUidHex: String? = null,
    val sourceRef: String? = null,
    val brand: String = "Generic",
    val brandId: Int? = null,
    val productId: Long? = null,
    val skuOverride: String? = null,
    val gtin: String? = null,
    val spoolSerial: String? = null,
    val manufacturedAt: String? = null,
    val batchCode: String? = null,
    val thumbFile: String? = null,

    // --- 材料・見た目 ---
    val material: String = "PLA",
    val materialId: Int? = null,
    val materialDetail: String? = null,
    val aspectIds: List<Int> = emptyList(),
    val finishAttributes: List<String> = emptyList(),
    val colorArgb: Int = 0xFFFF0000.toInt(),
    val colorName: String? = null,
    val extraColorsArgb: List<Int> = emptyList(),

    // --- 物理・量・残量 ---
    val diameterMm: Double = 1.75,
    val densityGcm3: Double? = null,
    val weightGrams: Int = 1000,
    val remainingWeightGrams: Int? = null,
    val lengthMeters: Int? = null,
    val remainingLengthMeters: Int? = null,
    val spoolWidthMm: Double? = null,

    // --- 温度・乾燥 ---
    val nozzleTempMinC: Int = 190,
    val nozzleTempMaxC: Int = 220,
    val bedTempMinC: Int = 50,
    val bedTempMaxC: Int = 60,
    val bedType: String? = null,
    val dryingTempC: Int? = null,
    val dryingTimeHours: Int? = null,

    // --- 拡張・光学・信頼性 ---
    val transmissionDistanceMm: Double? = null,
    val freeText: String? = null,
    val dataUrl: String? = null,
    val extraExtensions: Map<String, String> = emptyMap(),
    val signatureStatus: SignatureStatus = SignatureStatus.NONE,
    val rawPayloadHexOrJson: String? = null,
    val isResin: Boolean = false,

    // --- フィールド別信頼元・警告 ---
    val fieldSources: Map<String, FieldSource> = emptyMap(),
    val warnings: List<String> = emptyList()
) {
    fun colorHex(): String {
        val rgb = colorArgb and 0xFFFFFF
        return String.format("#%06X", rgb)
    }

    fun resolvedSku(): String {
        val custom = skuOverride?.trim().orEmpty()
        if (custom.isNotEmpty()) return custom.take(12)
        return MaterialNormalizer.defaultSkuFor(material)
    }

    fun isMaterialMissing(): Boolean = fieldSources[KEY_MATERIAL] == FieldSource.MISSING

    companion object {
        const val KEY_MATERIAL = "material"
        const val KEY_COLOR = "colorArgb"
        const val KEY_DIAMETER = "diameterMm"
        const val KEY_NOZZLE_MIN = "nozzleTempMinC"
        const val KEY_NOZZLE_MAX = "nozzleTempMaxC"
        const val KEY_BED_MIN = "bedTempMinC"
        const val KEY_BED_MAX = "bedTempMaxC"
        const val KEY_WEIGHT = "weightGrams"
    }
}

object MaterialNormalizer {
    data class Defaults(
        val nozzleMin: Int,
        val nozzleMax: Int,
        val bedMin: Int,
        val bedMax: Int,
        val density: Double,
        val defaultSku: String
    )

    data class MaterialGroup(
        val title: String,
        val items: List<String>
    )

    /** 2026年FDM市場シェア上位（約95% / 約2σカバー）の常時表示チップ */
    val PRIMARY_MATERIALS = listOf("PLA", "PETG", "ABS", "TPU", "PA", "ASA", "PC")

    /** 「その他 ▾」シートに表示するカテゴリ別素材 */
    val OTHER_MATERIAL_GROUPS = listOf(
        MaterialGroup(
            title = "ファイバー強化（CF / GF）",
            items = listOf("PLA-CF", "PETG-CF", "PETG-GF", "ABS-GF", "ASA-CF", "PA-CF", "PA-GF", "PC-CF", "PPA-CF")
        ),
        MaterialGroup(
            title = "エンプラ・スーパーエンプラ",
            items = listOf("PA6", "PA12", "PP", "POM", "PEEK", "PEKK", "PEI")
        ),
        MaterialGroup(
            title = "サポート・特殊・フィラー",
            items = listOf("CoPE", "CPE", "PVA", "BVOH", "HIPS", "TPE", "Wood", "Metal")
        )
    )

    private val defaultsMap = mapOf(
        // Primary (~2σ)
        "PLA" to Defaults(190, 230, 50, 65, 1.24, "AHPLLB-103"),
        "PETG" to Defaults(230, 250, 70, 80, 1.27, "AHPGLB-101"),
        "ABS" to Defaults(240, 270, 90, 105, 1.04, "AHABLB-101"),
        "TPU" to Defaults(210, 230, 40, 60, 1.21, "AHTPLB-101"),
        "PA" to Defaults(260, 290, 80, 100, 1.14, "AHPALB-101"),
        "ASA" to Defaults(240, 270, 90, 105, 1.07, "AHASLB-101"),
        "PC" to Defaults(265, 285, 100, 120, 1.20, "AHPCLB-101"),
        // Fiber-filled
        "PLA-CF" to Defaults(210, 240, 45, 60, 1.29, "AHPLCF-101"),
        "PETG-CF" to Defaults(240, 270, 70, 85, 1.32, "AHPGCF-101"),
        "PETG-GF" to Defaults(240, 270, 70, 85, 1.35, "AHPGGF-101"),
        "ABS-GF" to Defaults(250, 280, 95, 110, 1.12, "AHABGF-101"),
        "ASA-CF" to Defaults(250, 280, 95, 110, 1.12, "AHASCF-101"),
        "PA-CF" to Defaults(270, 300, 80, 105, 1.18, "AHPACF-101"),
        "PA-GF" to Defaults(270, 300, 80, 105, 1.22, "AHPAGF-101"),
        "PC-CF" to Defaults(270, 305, 100, 120, 1.25, "AHPCCF-101"),
        "PPA-CF" to Defaults(290, 320, 95, 115, 1.26, "AHPPCF-101"),
        // Engineering / High-temp
        "PA6" to Defaults(265, 295, 80, 100, 1.14, "AHPA6-101"),
        "PA12" to Defaults(260, 290, 80, 100, 1.02, "AHPA12-101"),
        "PP" to Defaults(220, 250, 85, 100, 0.90, "AHPP-101"),
        "POM" to Defaults(210, 225, 90, 110, 1.41, "AHPOM-101"),
        "PEEK" to Defaults(360, 400, 120, 150, 1.32, "AHPEEK-101"),
        "PEKK" to Defaults(350, 390, 120, 150, 1.27, "AHPEKK-101"),
        "PEI" to Defaults(350, 380, 120, 160, 1.27, "AHPEI-101"),
        // Support / Specialty
        "COPE" to Defaults(190, 230, 25, 60, 1.30, "AHCOPE-101"),
        "CPE" to Defaults(240, 270, 70, 90, 1.25, "AHCPE-101"),
        "PVA" to Defaults(190, 215, 45, 60, 1.23, "AHPVLB-101"),
        "BVOH" to Defaults(190, 220, 45, 60, 1.14, "AHBVOH-101"),
        "HIPS" to Defaults(230, 250, 90, 110, 1.04, "AHHILB-101"),
        "TPE" to Defaults(210, 235, 40, 60, 1.18, "AHTPE-101"),
        "WOOD" to Defaults(190, 220, 50, 60, 1.15, "AHWOOD-101"),
        "METAL" to Defaults(195, 225, 50, 65, 2.80, "AHMETL-101")
    )

    fun normalize(raw: String): String {
        val trimmed = raw.trim()
        val upper = trimmed.uppercase()
        if (upper == "COPE") return "CoPE"
        if (defaultsMap.containsKey(upper)) return upper
        return when {
            upper.startsWith("PLA") && upper.contains("CF") -> "PLA-CF"
            upper.startsWith("PLA") -> "PLA"
            upper.startsWith("PETG") && upper.contains("CF") -> "PETG-CF"
            upper.startsWith("PETG") && upper.contains("GF") -> "PETG-GF"
            upper.startsWith("PETG") -> "PETG"
            upper.startsWith("ABS") && upper.contains("GF") -> "ABS-GF"
            upper.startsWith("ABS") -> "ABS"
            upper.startsWith("ASA") && upper.contains("CF") -> "ASA-CF"
            upper.startsWith("ASA") -> "ASA"
            upper.startsWith("TPU") -> "TPU"
            upper.startsWith("TPE") -> "TPE"
            upper.startsWith("PPA") -> "PPA-CF"
            upper.startsWith("PA") && upper.contains("CF") -> "PA-CF"
            upper.startsWith("PA") && upper.contains("GF") -> "PA-GF"
            upper.startsWith("PA12") -> "PA12"
            upper.startsWith("PA6") -> "PA6"
            upper.startsWith("PA") -> "PA"
            upper.startsWith("PC") && upper.contains("CF") -> "PC-CF"
            upper.startsWith("PC") -> "PC"
            upper.contains("COPE") -> "CoPE"
            upper.contains("CPE") -> "CPE"
            upper.startsWith("PVA") -> "PVA"
            upper.startsWith("BVOH") -> "BVOH"
            upper.startsWith("HIPS") -> "HIPS"
            upper.startsWith("PP") -> "PP"
            upper.startsWith("POM") -> "POM"
            upper.startsWith("PEEK") -> "PEEK"
            upper.startsWith("PEKK") -> "PEKK"
            upper.startsWith("PEI") || upper.contains("ULTEM") -> "PEI"
            upper.contains("WOOD") -> "Wood"
            upper.contains("METAL") -> "Metal"
            upper.length in 1..6 -> upper
            else -> "PLA"
        }
    }

    fun defaultsFor(material: String): Defaults {
        val key = normalize(material).uppercase()
        return defaultsMap[key] ?: defaultsMap.getValue("PLA")
    }

    fun defaultSkuFor(material: String): String = defaultsFor(material).defaultSku
}

fun ByteArray.u16Be(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) shl 8) or (this[offset + 1].toInt() and 0xFF)

fun ByteArray.u24Be(offset: Int): Int =
    ((this[offset].toInt() and 0xFF) shl 16) or
        ((this[offset + 1].toInt() and 0xFF) shl 8) or
        (this[offset + 2].toInt() and 0xFF)

fun ByteArray.u32Be(offset: Int): Long =
    ((this[offset].toLong() and 0xFFL) shl 24) or
        ((this[offset + 1].toLong() and 0xFFL) shl 16) or
        ((this[offset + 2].toLong() and 0xFFL) shl 8) or
        (this[offset + 3].toLong() and 0xFFL)

fun ByteArray.u16Le(offset: Int): Int =
    (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

fun ByteArray.toHexString(): String =
    joinToString("") { "%02X".format(it) }

fun parseColorHex(input: String): Int? {
    val clean = input.trim().removePrefix("#")
    if (clean.length != 6) return null
    return try {
        (0xFF000000.toInt()) or clean.toInt(16)
    } catch (_: NumberFormatException) {
        null
    }
}
