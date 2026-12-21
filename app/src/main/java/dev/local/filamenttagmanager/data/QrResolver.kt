package dev.local.filamenttagmanager.data

import android.content.Context
import android.net.Uri
import dev.local.filamenttagmanager.model.FieldSource
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.MaterialNormalizer
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.model.parseColorHex
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate

sealed class QrResolveResult {
    /** SNS・色見本案内など ignoreRules に一致して除外されたコード */
    data class Ignored(val rawCode: String, val reason: String) : QrResolveResult()

    /** Level 1 (exact_cache) または Level 2 (domain_rules) で解決できたプロファイル */
    data class Matched(
        val rawCode: String,
        val canonicalKey: String,
        val profile: FilamentProfile,
        val matchLevel: String,
        val fromUserCache: Boolean
    ) : QrResolveResult()

    /** 未登録コード（ユーザー入力・編集して保存すると次回から Level 1 ヒット） */
    data class Unknown(
        val rawCode: String,
        val profile: FilamentProfile
    ) : QrResolveResult()
}

data class DomainRule(
    val host: String,
    val brand: String,
    val pathRegex: Regex?,
    val colorQueryParam: String? = null,
    val materialIdQueryParam: String? = null,
    val defaultWeightGrams: Int
)

/**
 * QR／バーコード文字列を 3 段階ローカルストアで解決・蓄積するリゾルバ。
 *
 * 1. ignoreRules（SNS・色見本案内などのノイズQRを除外）
 * 2. Level 1: exact_cache（同梱 assets + 端末内 filesDir/exact_cache_user.json）
 *    ※ alias も照合し、同一スプールの EAN+UPC / QR+EAN を統合
 * 3. Level 2: domain_rules（URLホスト・パスからブランド・初期重量等を抽出）
 * 4. 未登録: 素材未確定（PLA決め打ちなし）の空プロファイルを生成
 */
class QrResolver(private val context: Context) {

    private val userCacheFile: File
        get() = File(context.filesDir, USER_CACHE_FILENAME)

    private var ignoreHosts: Set<String> = emptySet()
    private var ignorePathPatterns: List<String> = emptyList()
    private var domainRules: List<DomainRule> = emptyList()

    /** key -> (JSONObject, fromUserCache) */
    private val entries: LinkedHashMap<String, Pair<JSONObject, Boolean>> = linkedMapOf()
    /** alias -> canonical key */
    private val aliasToKey: MutableMap<String, String> = mutableMapOf()

    init {
        reload()
    }

    fun reload() {
        ignoreHosts = emptySet()
        ignorePathPatterns = emptyList()
        domainRules = emptyList()
        entries.clear()
        aliasToKey.clear()

        loadDomainRules()
        loadExactCacheFromAssets()
        loadExactCacheFromUserFile()
    }

    fun loadAllProfiles(): List<FilamentProfile> {
        return entries.map { (key, pair) ->
            parseEntry(key, pair.first, pair.second)
        }
    }

    fun resolve(rawInput: String): QrResolveResult {
        val raw = rawInput.trim()
        if (raw.isEmpty()) {
            return QrResolveResult.Ignored(rawInput, "空の文字列")
        }

        // 1. ignoreRules チェック（URL または自由文字列のノイズ検出）
        checkIgnore(raw)?.let { reason ->
            return QrResolveResult.Ignored(raw, reason)
        }

        // 2. Level 1: exact_cache（キー完全一致 or alias 一致）
        val canonicalKey = when {
            entries.containsKey(raw) -> raw
            aliasToKey.containsKey(raw) -> aliasToKey[raw]
            else -> null
        }
        if (canonicalKey != null) {
            val pair = entries[canonicalKey]
            if (pair != null) {
                val profile = parseEntry(canonicalKey, pair.first, pair.second)
                return QrResolveResult.Matched(
                    rawCode = raw,
                    canonicalKey = canonicalKey,
                    profile = profile,
                    matchLevel = if (pair.second) "L1 端末キャッシュ" else "L1 初期キャッシュ",
                    fromUserCache = pair.second
                )
            }
        }

        // 3. Level 2: domain_rules（URL のみ）
        if (isHttpUrl(raw)) {
            val uri = runCatching { Uri.parse(raw) }.getOrNull()
            val host = uri?.host?.lowercase()?.removePrefix("www.") ?: ""
            val path = uri?.path ?: ""
            val rule = domainRules.firstOrNull { r ->
                host == r.host.lowercase().removePrefix("www.") &&
                    (r.pathRegex == null || r.pathRegex.containsMatchIn(path))
            }
            if (rule != null) {
                val rawColor = rule.colorQueryParam?.let { uri?.getQueryParameter(it) }
                val parsedColor = rawColor?.let { parseColorHex(it) }
                val rawMatIds = rule.materialIdQueryParam?.let { uri?.getQueryParameter(it) }?.trim()
                val extensions = buildMap {
                    if (!rawMatIds.isNullOrEmpty()) put("urlMaterialIds", rawMatIds)
                }
                val sources = mapOf(
                    FilamentProfile.KEY_MATERIAL to FieldSource.MISSING,
                    FilamentProfile.KEY_COLOR to if (parsedColor != null) FieldSource.QR_WEB_OR_RULE else FieldSource.MISSING,
                    FilamentProfile.KEY_DIAMETER to FieldSource.DEFAULT_GUESSED,
                    FilamentProfile.KEY_NOZZLE_MIN to FieldSource.MISSING,
                    FilamentProfile.KEY_NOZZLE_MAX to FieldSource.MISSING,
                    FilamentProfile.KEY_BED_MIN to FieldSource.MISSING,
                    FilamentProfile.KEY_BED_MAX to FieldSource.MISSING,
                    FilamentProfile.KEY_WEIGHT to FieldSource.QR_WEB_OR_RULE
                )
                val extractedNote = buildString {
                    append("L2ドメインルール（${rule.host}）に一致。")
                    if (parsedColor != null) append(" 色 #${rawColor?.removePrefix("#")?.uppercase()} を自動抽出。")
                    if (!rawMatIds.isNullOrEmpty()) append(" 内部ID: $rawMatIds。")
                    append(" 素材と温度を確認・確定すると次回から自動ヒットします。")
                }
                val profile = FilamentProfile(
                    sourceFormat = TagFormat.QR_CODE,
                    sourceRef = raw,
                    brand = rule.brand,
                    dataUrl = raw,
                    weightGrams = rule.defaultWeightGrams,
                    colorArgb = parsedColor ?: 0xFFCCCCCC.toInt(),
                    extraExtensions = extensions,
                    fieldSources = sources,
                    warnings = listOf(extractedNote)
                )
                return QrResolveResult.Matched(
                    rawCode = raw,
                    canonicalKey = raw,
                    profile = profile,
                    matchLevel = "L2 ドメインルール",
                    fromUserCache = false
                )
            }
        }

        // 4. 未登録（素材を PLA に決め打ちせず MISSING のまま渡す）
        val isUrl = isHttpUrl(raw)
        val isGtin = !isUrl && raw.all { it.isDigit() } && raw.length in 12..13
        val profile = FilamentProfile(
            sourceFormat = if (isUrl) TagFormat.QR_CODE else TagFormat.BARCODE,
            sourceRef = raw,
            brand = "未登録",
            gtin = if (isGtin) raw else null,
            dataUrl = if (isUrl) raw else null,
            colorArgb = 0xFFCCCCCC.toInt(),
            fieldSources = mapOf(
                FilamentProfile.KEY_MATERIAL to FieldSource.MISSING,
                FilamentProfile.KEY_COLOR to FieldSource.MISSING,
                FilamentProfile.KEY_DIAMETER to FieldSource.DEFAULT_GUESSED,
                FilamentProfile.KEY_NOZZLE_MIN to FieldSource.MISSING,
                FilamentProfile.KEY_NOZZLE_MAX to FieldSource.MISSING,
                FilamentProfile.KEY_BED_MIN to FieldSource.MISSING,
                FilamentProfile.KEY_BED_MAX to FieldSource.MISSING,
                FilamentProfile.KEY_WEIGHT to FieldSource.DEFAULT_GUESSED
            ),
            warnings = listOf("未登録のコードです。確認・編集して確定すると次回から自動ヒットします。")
        )
        return QrResolveResult.Unknown(raw, profile)
    }

    /**
     * 複数まとめ撮りモード用：ノイズ QR を除外し、
     * alias で同一スプールを指すコード（EAN+UPC / QR+EAN）を重複排除する。
     */
    fun deduplicateBatch(rawCodes: List<String>): Pair<List<QrResolveResult>, List<QrResolveResult.Ignored>> {
        val seenKeys = mutableSetOf<String>()
        val results = mutableListOf<QrResolveResult>()
        val ignored = mutableListOf<QrResolveResult.Ignored>()

        for (raw in rawCodes) {
            when (val r = resolve(raw)) {
                is QrResolveResult.Ignored -> {
                    if (ignored.none { it.rawCode == r.rawCode }) ignored.add(r)
                }
                is QrResolveResult.Matched -> {
                    if (seenKeys.add(r.canonicalKey)) results.add(r)
                }
                is QrResolveResult.Unknown -> {
                    if (seenKeys.add(r.rawCode)) results.add(r)
                }
            }
        }
        return results to ignored
    }

    /**
     * ユーザーが編集・確定した QR／バーコードプロファイルを端末内キャッシュに保存（蓄積）する。
     */
    fun saveOrUpdateEntry(profile: FilamentProfile): Boolean {
        val key = profile.sourceRef?.trim().orEmpty()
        if (key.isEmpty()) return false

        val root = loadUserCacheRoot()
        val entriesObj = root.optJSONObject("entries") ?: JSONObject().also { root.put("entries", it) }

        val obj = JSONObject().apply {
            put("brand", profile.brand)
            put("material", if (profile.isMaterialMissing()) "" else profile.material)
            if (!profile.materialDetail.isNullOrBlank()) put("materialDetail", profile.materialDetail)
            put("colorHex", profile.colorHex())
            if (!profile.colorName.isNullOrBlank()) put("colorName", profile.colorName)
            put("diameterMm", profile.diameterMm)
            put("nozzleTempMinC", profile.nozzleTempMinC)
            put("nozzleTempMaxC", profile.nozzleTempMaxC)
            put("bedTempMinC", profile.bedTempMinC)
            put("bedTempMaxC", profile.bedTempMaxC)
            put("weightGrams", profile.weightGrams)
            if (profile.lengthMeters != null) put("lengthMeters", profile.lengthMeters)
            if (!profile.skuOverride.isNullOrBlank()) put("sku", profile.skuOverride)
            if (!profile.dataUrl.isNullOrBlank()) put("sourceUrl", profile.dataUrl)
            if (!profile.gtin.isNullOrBlank() && profile.gtin != key) {
                put("aliases", JSONArray().put(profile.gtin))
            }
            val stillNeedsReview = profile.fieldSources.values.any {
                it == FieldSource.MISSING || it == FieldSource.DEFAULT_GUESSED
            }
            put("needsReview", stillNeedsReview)
            put("notes", "端末内で確認・保存済み（${LocalDate.now()}）")
            put("updatedAt", LocalDate.now().toString())
        }

        entriesObj.put(key, obj)
        root.put("version", 1)
        root.put("updatedAt", LocalDate.now().toString())

        val ok = runCatching {
            userCacheFile.writeText(root.toString(2))
        }.isSuccess
        if (ok) reload()
        return ok
    }

    private fun checkIgnore(raw: String): String? {
        val lower = raw.lowercase()
        if (isHttpUrl(raw)) {
            val uri = runCatching { Uri.parse(raw) }.getOrNull()
            val host = uri?.host?.lowercase() ?: ""
            if (ignoreHosts.any { h -> host == h || host.endsWith(".$h") }) {
                return "SNS・外部案内URL ($host)"
            }
            val pathAndQuery = ((uri?.path ?: "") + " " + (uri?.query ?: "")).lowercase()
            ignorePathPatterns.firstOrNull { pathAndQuery.contains(it) }?.let { pat ->
                return "案内用QRパターン ($pat)"
            }
        } else {
            // URLではない短文SNS・色見本テキスト（例: "Panchroma™ palette", "Follow us"）
            if (lower.contains("follow us") || lower.contains("palette") || lower.contains("instagram")) {
                return "スプール案内テキストQR"
            }
        }
        return null
    }

    private fun loadDomainRules() {
        runCatching {
            val raw = context.assets.open("db/domain_rules.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            root.optJSONObject("ignoreRules")?.let { ig ->
                val hosts = mutableSetOf<String>()
                ig.optJSONArray("hosts")?.let { arr ->
                    for (i in 0 until arr.length()) hosts.add(arr.optString(i).lowercase())
                }
                ignoreHosts = hosts

                val patterns = mutableListOf<String>()
                ig.optJSONArray("pathPatterns")?.let { arr ->
                    for (i in 0 until arr.length()) patterns.add(arr.optString(i).lowercase())
                }
                ignorePathPatterns = patterns
            }

            val parsedRules = mutableListOf<DomainRule>()
            root.optJSONArray("rules")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val host = obj.optString("host").trim()
                    if (host.isEmpty()) continue
                    val regexStr = obj.optString("pathRegex", "").trim()
                    val regex = if (regexStr.isNotEmpty()) {
                        // Androidの古いICU互換のため名前付きグループを簡易許容
                        runCatching { Regex(regexStr, RegexOption.IGNORE_CASE) }.getOrNull()
                    } else null
                    parsedRules.add(
                        DomainRule(
                            host = host,
                            brand = obj.optString("brand", host),
                            pathRegex = regex,
                            colorQueryParam = obj.optString("colorQueryParam", "").ifBlank { null },
                            materialIdQueryParam = obj.optString("materialIdQueryParam", "").ifBlank { null },
                            defaultWeightGrams = obj.optInt("defaultWeightGrams", 1000)
                        )
                    )
                }
            }
            domainRules = parsedRules
        }
    }

    private fun loadExactCacheFromAssets() {
        runCatching {
            val raw = context.assets.open("db/exact_cache.json").bufferedReader().use { it.readText() }
            val root = JSONObject(raw)
            val entriesObj = root.optJSONObject("entries") ?: return
            mergeEntries(entriesObj, fromUserCache = false)
        }
    }

    private fun loadExactCacheFromUserFile() {
        if (!userCacheFile.exists()) return
        runCatching {
            val root = JSONObject(userCacheFile.readText())
            val entriesObj = root.optJSONObject("entries") ?: return
            mergeEntries(entriesObj, fromUserCache = true)
        }
    }

    private fun loadUserCacheRoot(): JSONObject {
        if (!userCacheFile.exists()) {
            return JSONObject().put("version", 1).put("entries", JSONObject())
        }
        return runCatching { JSONObject(userCacheFile.readText()) }
            .getOrElse { JSONObject().put("version", 1).put("entries", JSONObject()) }
    }

    private fun mergeEntries(entriesObj: JSONObject, fromUserCache: Boolean) {
        val keys = entriesObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val obj = entriesObj.optJSONObject(key) ?: continue
            entries[key] = obj to fromUserCache
            obj.optJSONArray("aliases")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val alias = arr.optString(i).trim()
                    if (alias.isNotEmpty() && !aliasToKey.containsKey(alias)) {
                        aliasToKey[alias] = key
                    }
                }
            }
        }
    }

    private fun parseEntry(key: String, obj: JSONObject, fromUserCache: Boolean): FilamentProfile {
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
        val cacheSource = if (fromUserCache) FieldSource.USER_EDITED else FieldSource.QR_EXACT_CACHE
        sources[FilamentProfile.KEY_MATERIAL] = if (hasMat) cacheSource else FieldSource.MISSING
        sources[FilamentProfile.KEY_COLOR] = if (obj.has("colorHex")) cacheSource else FieldSource.MISSING
        sources[FilamentProfile.KEY_DIAMETER] = if (hasDiam) cacheSource else FieldSource.MISSING
        sources[FilamentProfile.KEY_NOZZLE_MIN] = when {
            !hasNozzleMin -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> cacheSource
        }
        sources[FilamentProfile.KEY_NOZZLE_MAX] = when {
            !hasNozzleMax -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> cacheSource
        }
        sources[FilamentProfile.KEY_BED_MIN] = when {
            !hasBedMin -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> cacheSource
        }
        sources[FilamentProfile.KEY_BED_MAX] = when {
            !hasBedMax -> FieldSource.MISSING
            needsReview -> FieldSource.DEFAULT_GUESSED
            else -> cacheSource
        }
        sources[FilamentProfile.KEY_WEIGHT] = if (hasWeight) cacheSource else FieldSource.MISSING

        val warnings = buildList {
            val notes = obj.optString("notes", "").trim()
            if (notes.isNotEmpty()) add(notes)
        }

        val isUrl = isHttpUrl(key)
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

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)

    companion object {
        private const val USER_CACHE_FILENAME = "exact_cache_user.json"
    }
}
