package dev.local.filamenttagmanager.nfc

import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NfcA
import android.nfc.tech.NfcV
import dev.local.filamenttagmanager.model.ColorByteOrder
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.toHexString
import dev.local.filamenttagmanager.nfc.decoder.AnycubicAceDecoder
import dev.local.filamenttagmanager.nfc.decoder.MifareClassicDecoder
import dev.local.filamenttagmanager.nfc.decoder.OpenPrintTagDecoder
import dev.local.filamenttagmanager.nfc.decoder.OpenSpoolDecoder
import dev.local.filamenttagmanager.nfc.decoder.TigerTagDecoder

/**
 * 検出されたNFCタグの物理層から規格を自動判別し、FilamentProfile へデコードする。
 */
object TagDetector {
    fun detectAndDecode(
        tag: Tag,
        aceColorOrder: ColorByteOrder = ColorByteOrder.ABGR
    ): Result<FilamentProfile> {
        val techs = tag.techList.toSet()

        // 1. ISO 15693 / NFC-V (OpenPrintTag)
        if (techs.contains(NfcV::class.java.name)) {
            return OpenPrintTagDecoder.decodeStub(tag)
        }

        // 2. MIFARE Classic (Bambu Lab / Creality CFS)
        if (techs.contains(MifareClassic::class.java.name)) {
            return MifareClassicDecoder.decodeStub(tag)
        }

        // 3. NDEF JSON (OpenSpool)
        if (techs.contains(Ndef::class.java.name)) {
            val ndefResult = tryDecodeOpenSpool(tag)
            if (ndefResult != null) return ndefResult
        }

        // 4. NFC-A / MifareUltralight (TigerTag / Anycubic ACE)
        if (techs.contains(MifareUltralight::class.java.name) || techs.contains(NfcA::class.java.name)) {
            val raw = readPagesFromTag(tag, startPage = 4, totalBytes = 144)
                ?: return Result.failure(IllegalArgumentException("NTAG/Ultralightタグのページ読み取りに失敗しました"))

            if (TigerTagDecoder.isTigerTagHeader(raw)) {
                return TigerTagDecoder.decode(tag.id, raw)
            }
            if (AnycubicAceDecoder.isAnycubicAceHeader(raw)) {
                return AnycubicAceDecoder.decode(tag.id, raw, aceColorOrder)
            }
        }

        val uidHex = tag.id?.toHexString() ?: "UNKNOWN"
        return Result.failure(
            IllegalArgumentException(
                "未対応または空白のタグです (UID: $uidHex)。手動入力から作成するか、NTAG213への書き込みへ進んでください。"
            )
        )
    }

    private fun tryDecodeOpenSpool(tag: Tag): Result<FilamentProfile>? {
        val ndef = Ndef.get(tag) ?: return null
        return try {
            ndef.connect()
            val msg = ndef.cachedNdefMessage ?: ndef.ndefMessage ?: return null
            for (record in msg.records) {
                val payloadText = record.payload.toString(Charsets.UTF_8)
                val jsonStart = payloadText.indexOf('{')
                if (jsonStart >= 0) {
                    val json = payloadText.substring(jsonStart)
                    if (json.contains("openspool", ignoreCase = true)) {
                        return OpenSpoolDecoder.decodeJson(tag.id, json)
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        } finally {
            runCatching { ndef.close() }
        }
    }

    private fun readPagesFromTag(tag: Tag, startPage: Int, totalBytes: Int): ByteArray? {
        val pages = (totalBytes + 3) / 4
        val out = ByteArray(pages * 4)

        val ul = MifareUltralight.get(tag)
        if (ul != null) {
            return try {
                ul.connect()
                var offsetPage = 0
                while (offsetPage < pages) {
                    val chunk = ul.readPages(startPage + offsetPage)
                    val copyBytes = minOf(chunk.size, out.size - offsetPage * 4)
                    System.arraycopy(chunk, 0, out, offsetPage * 4, copyBytes)
                    offsetPage += 4
                }
                out
            } catch (_: Exception) {
                null
            } finally {
                runCatching { ul.close() }
            }
        }

        val nfcA = NfcA.get(tag) ?: return null
        return try {
            nfcA.connect()
            nfcA.timeout = 800
            var offsetPage = 0
            while (offsetPage < pages) {
                val chunk = nfcA.transceive(byteArrayOf(0x30, (startPage + offsetPage).toByte()))
                if (chunk == null || chunk.size < 16) break
                val copyBytes = minOf(chunk.size, out.size - offsetPage * 4)
                System.arraycopy(chunk, 0, out, offsetPage * 4, copyBytes)
                offsetPage += 4
            }
            out
        } catch (_: Exception) {
            null
        } finally {
            runCatching { nfcA.close() }
        }
    }
}
