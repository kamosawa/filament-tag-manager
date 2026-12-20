package dev.local.filamenttagmanager.nfc.decoder

import dev.local.filamenttagmanager.model.ColorByteOrder
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.MaterialNormalizer
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.model.toHexString
import dev.local.filamenttagmanager.model.u16Le

/**
 * 既存の Anycubic ACE 互換タグ（Page 4..31 = 112 B）を読み取り、
 * 色や重量を微調整して再書き込みするためのデコーダー。
 */
object AnycubicAceDecoder {
    val VERSION_MARKER_V2 = byteArrayOf(0x7B, 0x00, 0x65, 0x00)

    fun isAnycubicAceHeader(page04: ByteArray): Boolean {
        if (page04.size < 4) return false
        return page04[0] == VERSION_MARKER_V2[0] &&
            page04[1] == VERSION_MARKER_V2[1] &&
            page04[2] == VERSION_MARKER_V2[2]
    }

    /**
     * payload: Page 4 から始まる 112バイト（Page 4..31）の配列。
     */
    fun decode(
        uid: ByteArray?,
        payload: ByteArray,
        colorOrder: ColorByteOrder = ColorByteOrder.ABGR
    ): Result<FilamentProfile> {
        if (payload.size < 112) {
            return Result.failure(IllegalArgumentException("Anycubic ACEデータが不足しています (${payload.size} B)"))
        }
        if (!isAnycubicAceHeader(payload)) {
            return Result.failure(IllegalArgumentException("Anycubic ACEのバージョンマーカーと一致しません"))
        }

        fun readAscii(startPage: Int, endPageInclusive: Int): String {
            val from = (startPage - 4) * 4
            val to = (endPageInclusive - 4 + 1) * 4
            val bytes = payload.sliceArray(from until to)
            val nullIdx = bytes.indexOf(0)
            val trimmed = if (nullIdx >= 0) bytes.sliceArray(0 until nullIdx) else bytes
            return trimmed.toString(Charsets.US_ASCII).trim()
        }

        val sku = readAscii(5, 7)
        val brand = readAscii(10, 14).ifBlank { "AC" }
        val material = readAscii(15, 18).ifBlank { "PLA" }
        val defaults = MaterialNormalizer.defaultsFor(material)

        val cOff = (20 - 4) * 4
        val c0 = payload[cOff].toInt() and 0xFF
        val c1 = payload[cOff + 1].toInt() and 0xFF
        val c2 = payload[cOff + 2].toInt() and 0xFF
        val c3 = payload[cOff + 3].toInt() and 0xFF
        val alpha = if (c0 == 0) 0xFF else c0
        val colorArgb = when (colorOrder) {
            ColorByteOrder.ABGR -> (alpha shl 24) or (c3 shl 16) or (c2 shl 8) or c1
            ColorByteOrder.ARGB -> (alpha shl 24) or (c1 shl 16) or (c2 shl 8) or c3
        }

        val extOff = (24 - 4) * 4
        val nozzleMin = payload.u16Le(extOff).let { if (it in 100..450) it else defaults.nozzleMin }
        val nozzleMax = payload.u16Le(extOff + 2).let { if (it in 100..450) it else defaults.nozzleMax }

        val bedOff = (29 - 4) * 4
        val bedMin = payload.u16Le(bedOff).let { if (it in 20..150) it else defaults.bedMin }
        val bedMax = payload.u16Le(bedOff + 2).let { if (it in 20..150) it else defaults.bedMax }

        val dimOff = (30 - 4) * 4
        val diamRaw = payload.u16Le(dimOff)
        val diameterMm = if (diamRaw in 100..350) diamRaw / 100.0 else 1.75
        val lengthMeters = payload.u16Le(dimOff + 2).takeIf { it in 1..2000 }

        val wOff = (31 - 4) * 4
        val weightGrams = payload.u16Le(wOff).let { if (it in 1..10000) it else 1000 }

        return Result.success(
            FilamentProfile(
                sourceFormat = TagFormat.ANYCUBIC_ACE,
                sourceUidHex = uid?.toHexString(),
                brand = brand,
                material = MaterialNormalizer.normalize(material),
                colorArgb = colorArgb,
                diameterMm = diameterMm,
                nozzleTempMinC = nozzleMin,
                nozzleTempMaxC = nozzleMax,
                bedTempMinC = bedMin,
                bedTempMaxC = bedMax,
                weightGrams = weightGrams,
                lengthMeters = lengthMeters,
                skuOverride = sku.takeIf { it.isNotBlank() }
            )
        )
    }
}
