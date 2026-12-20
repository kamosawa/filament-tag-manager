package dev.local.filamenttagmanager.model

enum class WriteTarget(
    val displayName: String,
    val tagShort: String,
    val tagGuide: String,
    val requiredKeys: List<String>
) {
    ANYCUBIC_ACE(
        displayName = "Anycubic ACE 書込み",
        tagShort = "NTAG213+",
        tagGuide = "NTAG213 / 215 / 216 タグをかざすと書込みできます",
        requiredKeys = listOf(
            FilamentProfile.KEY_MATERIAL,
            FilamentProfile.KEY_COLOR,
            FilamentProfile.KEY_DIAMETER,
            FilamentProfile.KEY_NOZZLE_MIN,
            FilamentProfile.KEY_NOZZLE_MAX,
            FilamentProfile.KEY_BED_MIN,
            FilamentProfile.KEY_BED_MAX,
            FilamentProfile.KEY_WEIGHT
        )
    ),
    TIGER_TAG(
        displayName = "TigerTag 書込み",
        tagShort = "NTAG213+",
        tagGuide = "NTAG213 / 215 / 216 タグをかざすと書込みできます（未署名）",
        requiredKeys = listOf(
            FilamentProfile.KEY_MATERIAL,
            FilamentProfile.KEY_COLOR,
            FilamentProfile.KEY_DIAMETER,
            FilamentProfile.KEY_NOZZLE_MIN,
            FilamentProfile.KEY_NOZZLE_MAX,
            FilamentProfile.KEY_BED_MIN,
            FilamentProfile.KEY_BED_MAX,
            FilamentProfile.KEY_WEIGHT
        )
    ),
    OPEN_PRINT_TAG(
        displayName = "OpenPrintTag 書込み",
        tagShort = "SLIX2 / NTAG",
        tagGuide = "ICODE SLIX2 / NTAG215+ タグをかざすと書込みできます",
        requiredKeys = listOf(
            FilamentProfile.KEY_MATERIAL,
            FilamentProfile.KEY_COLOR,
            FilamentProfile.KEY_DIAMETER
        )
    )
}

enum class ReadinessLevel {
    BLOCKED,    // 赤：データを足しても書込み不可
    INCOMPLETE, // 黄：あと n 項目で書込み可（自動補完対象）
    READY       // 緑：書込み可
}

data class WriteReadiness(
    val target: WriteTarget,
    val level: ReadinessLevel,
    val missingKeys: List<String> = emptyList(),
    val shortCaption: String = "",
    val blockerReason: String? = null,
    val lossyNotes: List<String> = emptyList()
)

object WriteReadinessEvaluator {
    private val keyLabels = mapOf(
        FilamentProfile.KEY_MATERIAL to "素材（PLA/PETG/ABS等）",
        FilamentProfile.KEY_COLOR to "色（HEX）",
        FilamentProfile.KEY_DIAMETER to "フィラメント径 (mm)",
        FilamentProfile.KEY_NOZZLE_MIN to "ノズル下限 (°C)",
        FilamentProfile.KEY_NOZZLE_MAX to "ノズル上限 (°C)",
        FilamentProfile.KEY_BED_MIN to "ベッド下限 (°C)",
        FilamentProfile.KEY_BED_MAX to "ベッド上限 (°C)",
        FilamentProfile.KEY_WEIGHT to "正味重量 (g)"
    )

    fun labelFor(key: String): String = keyLabels[key] ?: key

    fun evaluate(
        target: WriteTarget,
        profile: FilamentProfile,
        simulateNoNfcV: Boolean = false
    ): WriteReadiness {
        // 赤（BLOCKED）は「データを足しても書き込めない場合のみ」
        if (profile.isResin) {
            return WriteReadiness(
                target = target,
                level = ReadinessLevel.BLOCKED,
                shortCaption = "レジンタグ（0xAD）のため対象外",
                blockerReason = "このタグはレジン（光造形）用のため、FDMフィラメントとしては書き込めません。項目を追加しても書込み不可です。"
            )
        }
        if (target == WriteTarget.OPEN_PRINT_TAG && simulateNoNfcV) {
            return WriteReadiness(
                target = target,
                level = ReadinessLevel.BLOCKED,
                shortCaption = "端末がNFC-V（ICODE SLIX2）非対応",
                blockerReason = "この端末はISO 15693（NFC-V）非対応の設定になっています。"
            )
        }

        val missing = target.requiredKeys.filter { key ->
            val src = profile.fieldSources[key]
            src == FieldSource.MISSING || src == FieldSource.DEFAULT_GUESSED
        }

        val lossy = buildList {
            if (target == WriteTarget.ANYCUBIC_ACE) {
                if (profile.dryingTempC != null || profile.dryingTimeHours != null) add("乾燥温度・時間")
                if (profile.densityGcm3 != null) add("材料密度")
                if (profile.remainingWeightGrams != null) add("残量（初期値のみ格納）")
                if (profile.transmissionDistanceMm != null) add("HueForge TD")
                if (profile.manufacturedAt != null) add("製造日")
                if (profile.extraColorsArgb.isNotEmpty()) add("2色目以降")
            } else if (target == WriteTarget.TIGER_TAG) {
                add("認定ECDSA-P256署名（未署名タグとして書込み）")
            }
        }

        if (missing.isNotEmpty()) {
            return WriteReadiness(
                target = target,
                level = ReadinessLevel.INCOMPLETE,
                missingKeys = missing,
                shortCaption = "あと ${missing.size} 項目（タップ／長押しで補完）",
                lossyNotes = lossy
            )
        }

        return WriteReadiness(
            target = target,
            level = ReadinessLevel.READY,
            shortCaption = target.tagGuide,
            lossyNotes = lossy
        )
    }

    /**
     * 自動補完プレビュー用のプロフィールを生成。
     * material が MISSING のときは PLA を勝手に決め打ちせず、素材未選択のまま残す。
     */
    fun applyAutoFill(profile: FilamentProfile): Pair<FilamentProfile, Set<String>> {
        val highlighted = mutableSetOf<String>()
        val newSources = profile.fieldSources.toMutableMap()
        var updated = profile

        if (!profile.isMaterialMissing()) {
            val def = MaterialNormalizer.defaultsFor(profile.material)
            if (newSources[FilamentProfile.KEY_NOZZLE_MIN] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
                updated = updated.copy(nozzleTempMinC = def.nozzleMin)
                highlighted.add(FilamentProfile.KEY_NOZZLE_MIN)
            }
            if (newSources[FilamentProfile.KEY_NOZZLE_MAX] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
                updated = updated.copy(nozzleTempMaxC = def.nozzleMax)
                highlighted.add(FilamentProfile.KEY_NOZZLE_MAX)
            }
            if (newSources[FilamentProfile.KEY_BED_MIN] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
                updated = updated.copy(bedTempMinC = def.bedMin)
                highlighted.add(FilamentProfile.KEY_BED_MIN)
            }
            if (newSources[FilamentProfile.KEY_BED_MAX] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
                updated = updated.copy(bedTempMaxC = def.bedMax)
                highlighted.add(FilamentProfile.KEY_BED_MAX)
            }
            if (updated.densityGcm3 == null) {
                updated = updated.copy(densityGcm3 = def.density)
            }
        }
        if (newSources[FilamentProfile.KEY_DIAMETER] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
            updated = updated.copy(diameterMm = 1.75)
            highlighted.add(FilamentProfile.KEY_DIAMETER)
        }
        if (newSources[FilamentProfile.KEY_WEIGHT] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
            updated = updated.copy(weightGrams = 1000)
            highlighted.add(FilamentProfile.KEY_WEIGHT)
        }
        if (newSources[FilamentProfile.KEY_COLOR] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED)) {
            highlighted.add(FilamentProfile.KEY_COLOR)
        }

        return updated to highlighted
    }
}
