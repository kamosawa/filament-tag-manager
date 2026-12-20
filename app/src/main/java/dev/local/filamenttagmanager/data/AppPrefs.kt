package dev.local.filamenttagmanager.data

import android.content.Context
import dev.local.filamenttagmanager.model.ColorByteOrder

enum class ScanMode {
    SINGLE,
    MULTI
}

/**
 * 書込みボタン表示切替・前回選択したQRスキャンモード・色バイト順を保持する軽量設定ストア。
 * 追加Gradle依存なしで動作するよう SharedPreferences を使用。
 */
class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ace_rfid_prefs", Context.MODE_PRIVATE)

    var showAnycubicWriter: Boolean
        get() = prefs.getBoolean("show_ace", true)
        set(value) = prefs.edit().putBoolean("show_ace", value).apply()

    var showTigerTagWriter: Boolean
        get() = prefs.getBoolean("show_tiger", false)
        set(value) = prefs.edit().putBoolean("show_tiger", value).apply()

    var showOpenPrintTagWriter: Boolean
        get() = prefs.getBoolean("show_opt", false)
        set(value) = prefs.edit().putBoolean("show_opt", value).apply()

    var simulateNoNfcV: Boolean
        get() = prefs.getBoolean("sim_no_nfcv", false)
        set(value) = prefs.edit().putBoolean("sim_no_nfcv", value).apply()

    var lastScanMode: ScanMode
        get() = when (prefs.getString("last_scan_mode", ScanMode.SINGLE.name)) {
            ScanMode.MULTI.name -> ScanMode.MULTI
            else -> ScanMode.SINGLE
        }
        set(value) = prefs.edit().putString("last_scan_mode", value.name).apply()

    var colorByteOrder: ColorByteOrder
        get() = when (prefs.getString("color_byte_order", ColorByteOrder.ABGR.name)) {
            ColorByteOrder.ARGB.name -> ColorByteOrder.ARGB
            else -> ColorByteOrder.ABGR
        }
        set(value) = prefs.edit().putString("color_byte_order", value.name).apply()
}
