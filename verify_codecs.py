#!/usr/bin/env python3
"""
TigerTag v2.3 -> Anycubic ACE (Page 4..31 = 112 B) 変換ロジックの単体検証スクリプト。
Android実機テスト前に、バイトオフセットとエンディアンをPC上で検証できる。
"""
import struct
import unittest


def encode_ace(
    material: str,
    color_argb: int,
    nozzle_min: int,
    nozzle_max: int,
    bed_min: int,
    bed_max: int,
    weight_g: int,
    sku: str = "AHPLLB-103",
    diameter_mm: float = 1.75,
    color_order: str = "ABGR",
) -> bytes:
    buf = bytearray(28 * 4)  # Page 4..31
    # Page 4: v2 marker
    buf[0:4] = bytes([0x7B, 0x00, 0x65, 0x00])
    # Page 5-7: SKU (12 B ASCII)
    sku_b = sku.encode("ascii")[:12]
    buf[4 : 4 + len(sku_b)] = sku_b
    # Page 10-14: Brand ("AC")
    buf[24:26] = b"AC"
    # Page 15-18: Material
    mat_b = material.upper().encode("ascii")[:16]
    buf[44 : 44 + len(mat_b)] = mat_b
    # Page 20: Color (offset = (20-4)*4 = 64)
    a = (color_argb >> 24) & 0xFF
    r = (color_argb >> 16) & 0xFF
    g = (color_argb >> 8) & 0xFF
    b = color_argb & 0xFF
    if color_order == "ABGR":
        buf[64:68] = bytes([a, b, g, r])
    elif color_order == "ARGB":
        buf[64:68] = bytes([a, r, g, b])
    else:
        raise ValueError(f"Unknown color_order: {color_order}")
    # Page 24: Nozzle min/max LE (offset = 80)
    struct.pack_into("<HH", buf, 80, nozzle_min, nozzle_max)
    # Page 29: Bed min/max LE (offset = 100)
    struct.pack_into("<HH", buf, 100, bed_min, bed_max)
    # Page 30: Diameter*100, Length(m) (offset = 104)
    length_m = max(1, min(2000, int(weight_g * 330 / 1000)))
    struct.pack_into("<HH", buf, 104, int(diameter_mm * 100), length_m)
    # Page 31: Weight(g) (offset = 108)
    struct.pack_into("<HH", buf, 108, weight_g, 0)
    return bytes(buf)


def decode_ace(payload: bytes, color_order: str = "ABGR") -> dict:
    assert len(payload) >= 112
    assert payload[0:3] == bytes([0x7B, 0x00, 0x65])
    sku = payload[4:16].split(b"\x00", 1)[0].decode("ascii")
    brand = payload[24:44].split(b"\x00", 1)[0].decode("ascii")
    material = payload[44:60].split(b"\x00", 1)[0].decode("ascii")
    c0, c1, c2, c3 = payload[64:68]
    if color_order == "ABGR":
        color_argb = (c0 << 24) | (c3 << 16) | (c2 << 8) | c1
    else:
        color_argb = (c0 << 24) | (c1 << 16) | (c2 << 8) | c3
    nozzle_min, nozzle_max = struct.unpack_from("<HH", payload, 80)
    bed_min, bed_max = struct.unpack_from("<HH", payload, 100)
    diam_raw, length_m = struct.unpack_from("<HH", payload, 104)
    weight_g, _ = struct.unpack_from("<HH", payload, 108)
    return {
        "sku": sku,
        "brand": brand,
        "material": material,
        "color_argb": color_argb,
        "nozzle_min": nozzle_min,
        "nozzle_max": nozzle_max,
        "bed_min": bed_min,
        "bed_max": bed_max,
        "diameter_mm": diam_raw / 100.0,
        "length_m": length_m,
        "weight_g": weight_g,
    }


def decode_tigertag(payload: bytes) -> dict:
    assert len(payload) >= 80
    magic = struct.unpack_from(">I", payload, 0)[0]
    assert magic in (0x5BF59264, 0xBC0FCB97), f"Unsupported magic: {hex(magic)}"
    type_id = payload[12]
    if type_id == 0xAD:
        raise ValueError("Resin TigerTag is not supported")
    assert type_id == 0x8E
    mat_id = struct.unpack_from(">H", payload, 8)[0]
    diam_id = payload[13]
    brand_id = struct.unpack_from(">H", payload, 14)[0]
    r, g, b, a = payload[16:20]
    measure = int.from_bytes(payload[20:23], "big")
    unit_id = payload[23]
    nozzle_min, nozzle_max = struct.unpack_from(">HH", payload, 24)
    dry_temp, dry_time, bed_min, bed_max = payload[28:32]
    avail = int.from_bytes(payload[76:79], "big")
    weight = avail if avail > 0 else (measure * 1000 if unit_id == 0x23 else measure)
    return {
        "material_id": mat_id,
        "brand_id": brand_id,
        "diameter_mm": 1.75 if diam_id == 0x38 else 2.85,
        "color_argb": ((0xFF if a == 0 else a) << 24) | (r << 16) | (g << 8) | b,
        "nozzle_min": nozzle_min,
        "nozzle_max": nozzle_max,
        "bed_min": bed_min,
        "bed_max": bed_max,
        "dry_temp": dry_temp,
        "dry_time": dry_time,
        "weight_g": weight,
    }


class TestFilamentCodecs(unittest.TestCase):
    def test_ace_roundtrip_abgr(self):
        raw = encode_ace("PETG", 0xFF112233, 230, 250, 70, 80, 750, color_order="ABGR")
        self.assertEqual(len(raw), 112)
        parsed = decode_ace(raw, color_order="ABGR")
        self.assertEqual(parsed["material"], "PETG")
        self.assertEqual(parsed["color_argb"], 0xFF112233)
        self.assertEqual(parsed["nozzle_min"], 230)
        self.assertEqual(parsed["nozzle_max"], 250)
        self.assertEqual(parsed["bed_min"], 70)
        self.assertEqual(parsed["bed_max"], 80)
        self.assertEqual(parsed["weight_g"], 750)

    def test_ace_roundtrip_argb(self):
        raw = encode_ace("PLA", 0xFFFF0000, 190, 220, 50, 60, 1000, color_order="ARGB")
        parsed = decode_ace(raw, color_order="ARGB")
        self.assertEqual(parsed["color_argb"], 0xFFFF0000)

    def test_tigertag_to_ace_pipeline(self):
        tt = bytearray(80)
        struct.pack_into(">II", tt, 0, 0x5BF59264, 0xFFFFFFFF)
        struct.pack_into(">H", tt, 8, 0x954B)  # PLA
        tt[12] = 0x8E  # Filament
        tt[13] = 0x38  # 1.75mm
        struct.pack_into(">H", tt, 14, 0x4E19)  # Rosa3D
        tt[16:20] = bytes([0xFF, 0x00, 0x00, 0xFF])  # Red RGBA
        tt[20:23] = (1000).to_bytes(3, "big")
        tt[23] = 0x15  # g
        struct.pack_into(">HH", tt, 24, 195, 230)
        tt[28:32] = bytes([50, 5, 50, 60])
        tt[76:79] = (820).to_bytes(3, "big")

        info = decode_tigertag(bytes(tt))
        self.assertEqual(info["weight_g"], 820)
        self.assertEqual(info["color_argb"], 0xFFFF0000)

        ace_bytes = encode_ace(
            "PLA",
            info["color_argb"],
            info["nozzle_min"],
            info["nozzle_max"],
            info["bed_min"],
            info["bed_max"],
            info["weight_g"],
            color_order="ABGR",
        )
        out = decode_ace(ace_bytes, color_order="ABGR")
        self.assertEqual(out["color_argb"], 0xFFFF0000)
        self.assertEqual(out["nozzle_min"], 195)
        self.assertEqual(out["nozzle_max"], 230)
        self.assertEqual(out["weight_g"], 820)

    def test_tigertag_rejects_resin(self):
        tt = bytearray(80)
        struct.pack_into(">II", tt, 0, 0x5BF59264, 0xFFFFFFFF)
        tt[12] = 0xAD  # Resin
        with self.assertRaises(ValueError):
            decode_tigertag(bytes(tt))


if __name__ == "__main__":
    unittest.main(verbosity=2)
