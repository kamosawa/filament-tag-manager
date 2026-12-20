package dev.local.filamenttagmanager.nfc.decoder

import android.nfc.Tag
import android.nfc.tech.MifareClassic
import android.nfc.tech.NfcV
import dev.local.filamenttagmanager.model.FilamentProfile

/**
 * M3（OpenTag3D / OpenPrintTag）および M4（MIFARE Classic: Bambu Lab / Creality CFS）向けの拡張フック。
 */
object OpenPrintTagDecoder {
    fun decodeStub(tag: Tag): Result<FilamentProfile> {
        val nfcV = NfcV.get(tag)
            ?: return Result.failure(IllegalArgumentException("この端末またはタグは NFC-V (ISO 15693) に非対応です"))
        return try {
            nfcV.connect()
            Result.failure(
                UnsupportedOperationException(
                    "OpenPrintTag (NFC-V / ISO 15693) タグを検出しました。詳細デコードは M3 で実装予定です。現在は手動入力またはHEX上書きをご利用ください。"
                )
            )
        } finally {
            runCatching { nfcV.close() }
        }
    }
}

object OpenTag3DDecoder {
    fun unsupportedMessage(): String =
        "OpenTag3D 形式のデコードは M3 で実装予定です（OpenRFID v2.0 パーサー参照）。"
}

object MifareClassicDecoder {
    fun decodeStub(tag: Tag): Result<FilamentProfile> {
        val mc = MifareClassic.get(tag)
            ?: return Result.failure(
                UnsupportedOperationException(
                    "お使いのAndroid端末は MIFARE Classic（Bambu Lab / Creality CFS等）のハードウェア読み取りに非対応です。手動入力をご利用ください。"
                )
            )
        return try {
            mc.connect()
            Result.failure(
                UnsupportedOperationException(
                    "MIFARE Classic 1K タグを検出しました。Bambu Lab / Creality CFS の鍵導出・復号は M4 で実装予定です。"
                )
            )
        } finally {
            runCatching { mc.close() }
        }
    }
}
