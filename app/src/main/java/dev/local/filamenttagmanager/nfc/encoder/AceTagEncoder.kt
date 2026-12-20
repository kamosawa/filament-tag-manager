package dev.local.filamenttagmanager.nfc.encoder

import android.nfc.Tag
import android.nfc.tech.MifareUltralight
import android.nfc.tech.NfcA
import dev.local.filamenttagmanager.model.ColorByteOrder
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.toHexString
import java.io.IOException

/**
 * Anycubic ACE 互換形式（Page 4..31 = 112 B）のエンコーダー & NTAG213/215/216 書き込み。
 * ロックバイト（Page 2 bytes 2-3 および Dynamic Lock）には一切書き込まない。
 */
object AceTagEncoder {
    const val START_PAGE = 4
    const val END_PAGE = 31
    const val PAGE_COUNT = END_PAGE - START_PAGE + 1 // 28 pages = 112 bytes
    const val PAYLOAD_SIZE = PAGE_COUNT * 4

    fun encode(
        profile: FilamentProfile,
        colorOrder: ColorByteOrder = ColorByteOrder.ABGR
    ): ByteArray {
        val buf = ByteArray(PAYLOAD_SIZE)

        fun writeBytes(page: Int, bytes: ByteArray, maxLen: Int = bytes.size) {
            val base = (page - START_PAGE) * 4
            val copyLen = minOf(bytes.size, maxLen, PAYLOAD_SIZE - base)
            System.arraycopy(bytes, 0, buf, base, copyLen)
        }

        fun writeAscii(startPage: Int, endPageInclusive: Int, text: String) {
            val maxLen = (endPageInclusive - startPage + 1) * 4
            val ascii = text.toByteArray(Charsets.US_ASCII)
            writeBytes(startPage, ascii, maxLen)
        }

        fun writeU16Le(page: Int, byteOffsetInPage: Int, value: Int) {
            val base = (page - START_PAGE) * 4 + byteOffsetInPage
            val clamped = value.coerceIn(0, 0xFFFF)
            buf[base] = (clamped and 0xFF).toByte()
            buf[base + 1] = ((clamped shr 8) and 0xFF).toByte()
        }

        // Page 4: バージョンマーカー v2
        writeBytes(4, byteArrayOf(0x7B, 0x00, 0x65, 0x00))

        // Page 5-7: SKU（最大12 B ASCII, nullパディング）
        writeAscii(5, 7, profile.resolvedSku())

        // Page 10-14: ブランドコード（純正認識しやすい既定値は "AC"）
        writeAscii(10, 14, "AC")

        // Page 15-18: 材料種別（例: "PLA", "PETG"）
        writeAscii(15, 18, profile.material.uppercase().take(16))

        // Page 20: 色（Alpha + RGB 4 bytes）
        val a = (profile.colorArgb ushr 24) and 0xFF
        val r = (profile.colorArgb ushr 16) and 0xFF
        val g = (profile.colorArgb ushr 8) and 0xFF
        val b = profile.colorArgb and 0xFF
        val colorBytes = when (colorOrder) {
            ColorByteOrder.ABGR -> byteArrayOf(a.toByte(), b.toByte(), g.toByte(), r.toByte())
            ColorByteOrder.ARGB -> byteArrayOf(a.toByte(), r.toByte(), g.toByte(), b.toByte())
        }
        writeBytes(20, colorBytes)

        // Page 24: ノズル温度 min / max (16-bit LE)
        writeU16Le(24, 0, profile.nozzleTempMinC)
        writeU16Le(24, 2, profile.nozzleTempMaxC)

        // Page 29: ベッド温度 min / max (16-bit LE)
        writeU16Le(29, 0, profile.bedTempMinC)
        writeU16Le(29, 2, profile.bedTempMaxC)

        // Page 30: 直径(×100) / 長さ(m)
        val diamInt = (profile.diameterMm * 100.0).toInt()
        val lengthM = profile.lengthMeters ?: estimateLengthMeters(profile.weightGrams)
        writeU16Le(30, 0, diamInt)
        writeU16Le(30, 2, lengthM)

        // Page 31: 重量 (g)
        writeU16Le(31, 0, profile.weightGrams)

        return buf
    }

    private fun estimateLengthMeters(weightGrams: Int): Int {
        // PLA 1.75mm 概算（1000g ≒ 330m）
        return ((weightGrams * 330.0) / 1000.0).toInt().coerceIn(1, 2000)
    }

    /**
     * NTAG213/215/216 へ Page 4..31 を書き込み、読み戻しで完全一致Verifyを行う。
     * 戻り値: 成功したタグの UID (Hex)。
     */
    fun writeAndVerify(
        tag: Tag,
        profile: FilamentProfile,
        colorOrder: ColorByteOrder = ColorByteOrder.ABGR,
        disallowedUidHex: String? = null
    ): Result<String> {
        val uidHex = tag.id?.toHexString()
            ?: return Result.failure(IllegalArgumentException("タグUIDを取得できませんでした"))

        if (disallowedUidHex != null && uidHex.equals(disallowedUidHex, ignoreCase = true)) {
            return Result.failure(IllegalStateException("1枚目と同じタグです。反対側用の2枚目をかざしてください"))
        }

        val payload = encode(profile, colorOrder)

        // MifareUltralight が使えれば優先、なければ NfcA の raw WRITE (0xA2) / READ (0x30) を使用
        val ul = MifareUltralight.get(tag)
        if (ul != null) {
            return writeWithUltralight(ul, uidHex, payload)
        }
        val nfcA = NfcA.get(tag)
            ?: return Result.failure(
                IllegalArgumentException("NTAG213 / 215 / 216 または MIFARE Ultralight 互換タグではありません")
            )
        return writeWithNfcA(nfcA, uidHex, payload)
    }

    private fun writeWithUltralight(ul: MifareUltralight, uidHex: String, payload: ByteArray): Result<String> {
        return try {
            ul.connect()
            for (i in 0 until PAGE_COUNT) {
                val page = START_PAGE + i
                val chunk = payload.sliceArray(i * 4 until i * 4 + 4)
                ul.writePage(page, chunk)
            }
            // Verify: 4ページ (16B) ずつ読み戻し
            for (offsetPage in 0 until PAGE_COUNT step 4) {
                val readBack = ul.readPages(START_PAGE + offsetPage)
                val pagesToCheck = minOf(4, PAGE_COUNT - offsetPage)
                for (j in 0 until pagesToCheck * 4) {
                    val expected = payload[offsetPage * 4 + j]
                    val actual = readBack[j]
                    if (expected != actual) {
                        return Result.failure(
                            IOException("Verify失敗 (page ${START_PAGE + offsetPage + j / 4})。タグがロックされているか、移動した可能性があります")
                        )
                    }
                }
            }
            Result.success(uidHex)
        } catch (e: Exception) {
            Result.failure(IOException("書き込みに失敗しました: ${e.message}", e))
        } finally {
            runCatching { ul.close() }
        }
    }

    private fun writeWithNfcA(nfcA: NfcA, uidHex: String, payload: ByteArray): Result<String> {
        return try {
            nfcA.connect()
            nfcA.timeout = 1000
            for (i in 0 until PAGE_COUNT) {
                val page = (START_PAGE + i).toByte()
                val cmd = byteArrayOf(
                    0xA2.toByte(), // WRITE
                    page,
                    payload[i * 4],
                    payload[i * 4 + 1],
                    payload[i * 4 + 2],
                    payload[i * 4 + 3]
                )
                val resp = nfcA.transceive(cmd)
                if (resp != null && resp.isNotEmpty() && (resp[0].toInt() and 0x0F) != 0x0A) {
                    return Result.failure(IOException("書き込み拒否 (page ${START_PAGE + i})"))
                }
            }
            for (offsetPage in 0 until PAGE_COUNT step 4) {
                val readBack = nfcA.transceive(byteArrayOf(0x30, (START_PAGE + offsetPage).toByte()))
                if (readBack == null || readBack.size < 16) {
                    return Result.failure(IOException("Verify読み戻し失敗 (page ${START_PAGE + offsetPage})"))
                }
                val pagesToCheck = minOf(4, PAGE_COUNT - offsetPage)
                for (j in 0 until pagesToCheck * 4) {
                    if (payload[offsetPage * 4 + j] != readBack[j]) {
                        return Result.failure(IOException("Verify不一致 (page ${START_PAGE + offsetPage + j / 4})"))
                    }
                }
            }
            Result.success(uidHex)
        } catch (e: Exception) {
            Result.failure(IOException("NFC-A書き込みに失敗しました: ${e.message}", e))
        } finally {
            runCatching { nfcA.close() }
        }
    }
}
