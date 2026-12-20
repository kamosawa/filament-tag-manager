package dev.local.filamenttagmanager

import dev.local.filamenttagmanager.model.ColorByteOrder
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.nfc.decoder.AnycubicAceDecoder
import dev.local.filamenttagmanager.nfc.decoder.TigerTagDecoder
import dev.local.filamenttagmanager.nfc.encoder.AceTagEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CodecTest {
    @Test
    fun aceEncodeDecodeRoundTrip_abgr() {
        val src = FilamentProfile(
            sourceFormat = TagFormat.MANUAL,
            material = "PETG",
            colorArgb = 0xFF112233.toInt(),
            nozzleTempMinC = 230,
            nozzleTempMaxC = 250,
            bedTempMinC = 70,
            bedTempMaxC = 80,
            weightGrams = 750
        )
        val encoded = AceTagEncoder.encode(src, ColorByteOrder.ABGR)
        val decoded = AnycubicAceDecoder.decode(null, encoded, ColorByteOrder.ABGR).getOrThrow()

        assertEquals("PETG", decoded.material)
        assertEquals(0xFF112233.toInt(), decoded.colorArgb)
        assertEquals(230, decoded.nozzleTempMinC)
        assertEquals(250, decoded.nozzleTempMaxC)
        assertEquals(70, decoded.bedTempMinC)
        assertEquals(80, decoded.bedTempMaxC)
        assertEquals(750, decoded.weightGrams)
    }

    @Test
    fun tigerTagDecode_rosa3dRedPla() {
        val p = ByteArray(80)
        // ID TigerTag: 0x5BF59264
        p[0] = 0x5B; p[1] = 0xF5.toByte(); p[2] = 0x92.toByte(); p[3] = 0x64
        // ID Product: 0xFFFFFFFF
        p[4] = 0xFF.toByte(); p[5] = 0xFF.toByte(); p[6] = 0xFF.toByte(); p[7] = 0xFF.toByte()
        // Material PLA: 0x954B
        p[8] = 0x95.toByte(); p[9] = 0x4B
        // Type Filament: 0x8E, Diameter 1.75mm: 0x38, Brand Rosa3D: 0x4E19
        p[12] = 0x8E.toByte(); p[13] = 0x38; p[14] = 0x4E; p[15] = 0x19
        // Color RGBA: FF 00 00 FF
        p[16] = 0xFF.toByte(); p[17] = 0x00; p[18] = 0x00; p[19] = 0xFF.toByte()
        // Measure 1000g (0x0003E8), Unit g (0x15)
        p[20] = 0x00; p[21] = 0x03; p[22] = 0xE8.toByte(); p[23] = 0x15
        // Nozzle 195-230
        p[24] = 0x00; p[25] = 0xC3.toByte(); p[26] = 0x00; p[27] = 0xE6.toByte()
        // Dry 50C / 5h, Bed 50-60
        p[28] = 50; p[29] = 5; p[30] = 50; p[31] = 60
        // Available 820g
        p[76] = 0x00; p[77] = 0x03; p[78] = 0x34

        val profile = TigerTagDecoder.decode(null, p).getOrThrow()
        assertEquals("Rosa3D", profile.brand)
        assertEquals("PLA", profile.material)
        assertEquals(0xFFFF0000.toInt(), profile.colorArgb)
        assertEquals(820, profile.weightGrams)
        assertEquals(195, profile.nozzleTempMinC)
        assertEquals(230, profile.nozzleTempMaxC)
        assertEquals(50, profile.bedTempMinC)
        assertEquals(60, profile.bedTempMaxC)
    }

    @Test
    fun tigerTagDecode_rejectsResin() {
        val p = ByteArray(80)
        p[0] = 0x5B; p[1] = 0xF5.toByte(); p[2] = 0x92.toByte(); p[3] = 0x64
        p[12] = 0xAD.toByte() // Resin
        assertTrue(TigerTagDecoder.decode(null, p).isFailure)
    }
}
