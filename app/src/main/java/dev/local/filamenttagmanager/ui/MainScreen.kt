package dev.local.filamenttagmanager.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import dev.local.filamenttagmanager.data.ScanMode
import dev.local.filamenttagmanager.model.ColorByteOrder
import dev.local.filamenttagmanager.model.FieldSource
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.MaterialNormalizer
import dev.local.filamenttagmanager.model.ReadinessLevel
import dev.local.filamenttagmanager.model.WriteReadiness
import dev.local.filamenttagmanager.model.WriteReadinessEvaluator
import dev.local.filamenttagmanager.model.WriteTarget
import dev.local.filamenttagmanager.model.parseColorHex

enum class AppScreen {
    HOME,
    SCAN,
    LIBRARY,
    VIEW,
    EDIT
}

data class WriteDialogState(
    val target: WriteTarget,
    val targetCount: Int,
    val writtenCount: Int,
    val firstUidHex: String? = null,
    val message: String = "",
    val isComplete: Boolean = false
)

data class WriterPrefsState(
    val showAnycubicWriter: Boolean = true,
    val showTigerTagWriter: Boolean = false,
    val showOpenPrintTagWriter: Boolean = false,
    val simulateNoNfcV: Boolean = false,
    val colorByteOrder: ColorByteOrder = ColorByteOrder.ABGR
)

@Composable
fun MainScreen(
    currentScreen: AppScreen,
    nfcAvailable: Boolean,
    nfcEnabled: Boolean,
    statusMessage: String,
    profile: FilamentProfile?,
    libraryProfiles: List<FilamentProfile>,
    scanMode: ScanMode,
    highlightedKeys: Set<String>,
    writerPrefs: WriterPrefsState,
    writeDialog: WriteDialogState?,
    onNavigate: (AppScreen) -> Unit,
    onScanModeChange: (ScanMode) -> Unit,
    onSelectProfile: (FilamentProfile) -> Unit,
    onProfileChange: (FilamentProfile) -> Unit,
    onStartManual: () -> Unit,
    onStartAutoFill: () -> Unit,
    onConfirmEdit: (FilamentProfile) -> Unit,
    onWriterPrefsChange: (WriterPrefsState) -> Unit,
    onStartWrite: (target: WriteTarget, count: Int) -> Unit,
    onCancelWrite: () -> Unit,
    onExitApp: () -> Unit = {}
) {
    var showSettings by remember { mutableStateOf(false) }
    var activeInfoReadiness by remember { mutableStateOf<WriteReadiness?>(null) }
    var lastBackPressMs by remember { mutableStateOf(0L) }
    val context = LocalContext.current

    // 端末の戻るボタン／ジェスチャーをアプリ内ナビゲーションに統一。
    // ホーム画面では誤終了を防ぎつつ、2秒以内の連続タップで通常終了する。
    BackHandler(enabled = true) {
        when {
            showSettings -> showSettings = false
            activeInfoReadiness != null -> activeInfoReadiness = null
            writeDialog != null -> onCancelWrite()
            currentScreen == AppScreen.EDIT -> {
                if (profile != null) onNavigate(AppScreen.VIEW) else onNavigate(AppScreen.HOME)
            }
            currentScreen != AppScreen.HOME -> onNavigate(AppScreen.HOME)
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs < 2000L) {
                    onExitApp()
                } else {
                    lastBackPressMs = now
                    Toast.makeText(context, "もう一度押すと終了します", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF8FAFC)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // App Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (currentScreen != AppScreen.HOME) {
                        TextButton(
                            onClick = {
                                if (currentScreen == AppScreen.EDIT && profile != null) onNavigate(AppScreen.VIEW)
                                else onNavigate(AppScreen.HOME)
                            }
                        ) {
                            Text("← 戻る")
                        }
                    }
                    Column {
                        Text(
                            text = when (currentScreen) {
                                AppScreen.HOME -> "Filament Converter"
                                AppScreen.SCAN -> "QR／バーコード読取"
                                AppScreen.LIBRARY -> "保存済み・履歴"
                                AppScreen.VIEW -> "確認・書込み"
                                AppScreen.EDIT -> "編集・自動補完プレビュー"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                OutlinedButton(onClick = { showSettings = true }) {
                    Text("設定")
                }
            }

            if (!nfcAvailable) {
                StatusBanner("この端末はNFC非対応です（QR・手動確認は利用できます）。", isError = true)
            } else if (!nfcEnabled) {
                StatusBanner("端末設定でNFCを有効にしてください。", isError = true)
            } else if (statusMessage.isNotBlank()) {
                StatusBanner(statusMessage, isError = statusMessage.startsWith("エラー"))
            }

            when (currentScreen) {
                AppScreen.HOME -> HomeView(
                    onOpenScan = { onNavigate(AppScreen.SCAN) },
                    onOpenLibrary = { onNavigate(AppScreen.LIBRARY) },
                    onStartManual = onStartManual
                )

                AppScreen.SCAN -> ScanPlaceholderView(
                    scanMode = scanMode,
                    onScanModeChange = onScanModeChange,
                    onOpenLibrary = { onNavigate(AppScreen.LIBRARY) }
                )

                AppScreen.LIBRARY -> LibraryView(
                    profiles = libraryProfiles,
                    onSelect = onSelectProfile
                )

                AppScreen.VIEW -> {
                    if (profile != null) {
                        ProfileViewCard(
                            profile = profile,
                            writerPrefs = writerPrefs,
                            onOpenEdit = { onNavigate(AppScreen.EDIT) },
                            onRescan = { onNavigate(AppScreen.HOME) },
                            onWriteReady = { target -> onStartWrite(target, 2) },
                            onShowReadinessSheet = { readiness -> activeInfoReadiness = readiness }
                        )
                    }
                }

                AppScreen.EDIT -> {
                    if (profile != null) {
                        ProfileEditScreen(
                            profile = profile,
                            highlightedKeys = highlightedKeys,
                            onProfileChange = onProfileChange,
                            onCancel = { onNavigate(AppScreen.VIEW) },
                            onConfirm = { updated -> onConfirmEdit(updated) }
                        )
                    }
                }
            }
        }
    }

    // 設定ダイアログ（Preference）
    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("表示設定（Preference）") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrefSwitchRow("Anycubic ACE 書込みボタン", writerPrefs.showAnycubicWriter) {
                        onWriterPrefsChange(writerPrefs.copy(showAnycubicWriter = it))
                    }
                    PrefSwitchRow("TigerTag 書込みボタン", writerPrefs.showTigerTagWriter) {
                        onWriterPrefsChange(writerPrefs.copy(showTigerTagWriter = it))
                    }
                    PrefSwitchRow("OpenPrintTag 書込みボタン", writerPrefs.showOpenPrintTagWriter) {
                        onWriterPrefsChange(writerPrefs.copy(showOpenPrintTagWriter = it))
                    }
                    PrefSwitchRow("NFC-V 非搭載端末をシミュレート", writerPrefs.simulateNoNfcV) {
                        onWriterPrefsChange(writerPrefs.copy(simulateNoNfcV = it))
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("色バイト順（ACE Page 20 実機確認用）", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ColorByteOrder.entries.forEach { order ->
                            FilterChip(
                                selected = writerPrefs.colorByteOrder == order,
                                onClick = { onWriterPrefsChange(writerPrefs.copy(colorByteOrder = order)) },
                                label = { Text(order.name) }
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showSettings = false }) { Text("完了") }
            }
        )
    }

    // 赤／黄／緑ボタンの詳細・自動補完シート
    activeInfoReadiness?.let { r ->
        AlertDialog(
            onDismissRequest = { activeInfoReadiness = null },
            title = {
                Text(
                    when (r.level) {
                        ReadinessLevel.BLOCKED -> "書込み不可：${r.target.displayName}"
                        ReadinessLevel.INCOMPLETE -> "あと ${r.missingKeys.size} 項目：${r.target.displayName}"
                        ReadinessLevel.READY -> "書込み可：${r.target.displayName}"
                    }
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (r.level) {
                        ReadinessLevel.BLOCKED -> {
                            Text(r.blockerReason ?: "この条件では書き込めません。")
                        }
                        ReadinessLevel.INCOMPLETE -> {
                            Text("不足・未確認（仮補完）の項目：", fontWeight = FontWeight.SemiBold)
                            r.missingKeys.forEach { key ->
                                Text("・${WriteReadinessEvaluator.labelFor(key)}", style = MaterialTheme.typography.bodySmall)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "「自動補完」を押すと補完箇所を強調表示した編集画面へ移動します。確認して確定すると緑になります。",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF475569)
                            )
                        }
                        ReadinessLevel.READY -> {
                            Text(r.target.tagGuide, fontWeight = FontWeight.SemiBold)
                            if (r.lossyNotes.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text("この規格に格納されない保持データ：", style = MaterialTheme.typography.labelMedium)
                                r.lossyNotes.forEach { note ->
                                    Text("・$note", style = MaterialTheme.typography.bodySmall, color = Color(0xFF475569))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                when (r.level) {
                    ReadinessLevel.INCOMPLETE -> {
                        Button(
                            onClick = {
                                activeInfoReadiness = null
                                onStartAutoFill()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706))
                        ) {
                            Text("自動補完")
                        }
                    }
                    ReadinessLevel.READY -> {
                        Button(
                            onClick = {
                                val t = r.target
                                activeInfoReadiness = null
                                onStartWrite(t, 2)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                        ) {
                            Text("書込み待機へ")
                        }
                    }
                    ReadinessLevel.BLOCKED -> {
                        TextButton(onClick = { activeInfoReadiness = null }) { Text("閉じる") }
                    }
                }
            },
            dismissButton = {
                if (r.level != ReadinessLevel.BLOCKED) {
                    TextButton(onClick = { activeInfoReadiness = null }) { Text("閉じる") }
                }
            }
        )
    }

    // 連続書込みモーダル
    if (writeDialog != null) {
        AlertDialog(
            onDismissRequest = onCancelWrite,
            title = {
                Text(
                    if (writeDialog.isComplete) "書き込み完了"
                    else "${writeDialog.target.displayName} (${writeDialog.writtenCount + 1} / ${writeDialog.targetCount})"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(writeDialog.message)
                    if (!writeDialog.isComplete) {
                        Text(
                            text = "※ロックバイトには書き込まないため、使用後に上書き再利用できます。",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF64748B)
                        )
                    }
                }
            },
            confirmButton = {
                if (writeDialog.isComplete) {
                    Button(onClick = onCancelWrite) { Text("閉じる") }
                }
            },
            dismissButton = {
                if (!writeDialog.isComplete) {
                    TextButton(onClick = onCancelWrite) { Text("キャンセル") }
                }
            }
        )
    }
}

@Composable
private fun HomeView(
    onOpenScan: () -> Unit,
    onOpenLibrary: () -> Unit,
    onStartManual: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF6FF))
    ) {
        Column(
            modifier = Modifier.padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("元スプールのタグをかざしてください", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "TigerTag / OpenSpool / Anycubic ACE を自動判別します（NFCは常時待機中）。",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF475569)
            )
        }
    }

    Button(onClick = onOpenScan, modifier = Modifier.fillMaxWidth().height(54.dp)) {
        Text("QR／バーコードを読む", fontWeight = FontWeight.Bold)
    }
    OutlinedButton(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth().height(50.dp)) {
        Text("保存済み・履歴から選ぶ（exact_cache.json）")
    }
    OutlinedButton(onClick = onStartManual, modifier = Modifier.fillMaxWidth().height(50.dp)) {
        Text("手動でプロファイルを作成")
    }
}

@Composable
private fun ScanPlaceholderView(
    scanMode: ScanMode,
    onScanModeChange: (ScanMode) -> Unit,
    onOpenLibrary: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FilterChip(
            selected = scanMode == ScanMode.SINGLE,
            onClick = { onScanModeChange(ScanMode.SINGLE) },
            label = { Text("単体スキャン") },
            modifier = Modifier.weight(1f)
        )
        FilterChip(
            selected = scanMode == ScanMode.MULTI,
            onClick = { onScanModeChange(ScanMode.MULTI) },
            label = { Text("複数まとめ撮り") },
            modifier = Modifier.weight(1f)
        )
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = if (scanMode == ScanMode.SINGLE) "単体スキャンモード（カメラ連携準備中）"
                else "複数まとめ撮りモード（高解像度一括解析準備中）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "選択したモードは次回起動時にも保持されます。M6でCameraX + ML Kit Barcode Scanningを接続すると実カメラから直接読み取れます。",
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFF475569)
            )
            Button(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) {
                Text("同梱の実スプール初期キャッシュを試す")
            }
        }
    }
}

@Composable
private fun LibraryView(
    profiles: List<FilamentProfile>,
    onSelect: (FilamentProfile) -> Unit
) {
    if (profiles.isEmpty()) {
        Text("保存済みキャッシュがありません。", color = Color(0xFF64748B))
        return
    }
    profiles.forEach { p ->
        val hasMissingOrGuess = p.fieldSources.values.any { it == FieldSource.MISSING || it == FieldSource.DEFAULT_GUESSED }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onSelect(p) },
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .background(Color(p.colorArgb), RoundedCornerShape(10.dp))
                        .border(1.dp, Color.Gray.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${p.brand} · ${p.materialDetail ?: if (p.isMaterialMissing()) "未確定" else p.material}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${p.sourceRef ?: ""} · ${p.colorHex()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF64748B)
                    )
                }
                Text(
                    text = if (hasMissingOrGuess) "要確認" else "L1済",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (hasMissingOrGuess) Color(0xFFB45309) else Color(0xFF15803D)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProfileViewCard(
    profile: FilamentProfile,
    writerPrefs: WriterPrefsState,
    onOpenEdit: () -> Unit,
    onRescan: () -> Unit,
    onWriteReady: (WriteTarget) -> Unit,
    onShowReadinessSheet: (WriteReadiness) -> Unit
) {
    var detailsExpanded by remember { mutableStateOf(false) }

    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${profile.sourceFormat.label} · ${profile.brand}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    val ref = profile.sourceUidHex?.let { "UID: $it" } ?: profile.sourceRef
                    if (ref != null) {
                        Text(ref, style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
                    }
                }
                TextButton(onClick = onOpenEdit) { Text("編集") }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(Color(profile.colorArgb), RoundedCornerShape(10.dp))
                        .border(1.dp, Color.Gray.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                )
                Column {
                    val matLabel = if (profile.isMaterialMissing()) "素材未確定" else (profile.materialDetail ?: profile.material)
                    Text("$matLabel (${profile.colorHex()})", fontWeight = FontWeight.Bold)
                    Text(
                        "ノズル ${profile.nozzleTempMinC}–${profile.nozzleTempMaxC}°C / ベッド ${profile.bedTempMinC}–${profile.bedTempMaxC}°C / ${profile.weightGrams}g",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF475569)
                    )
                }
            }

            if (profile.warnings.isNotEmpty()) {
                profile.warnings.forEach { w ->
                    Text("・$w", style = MaterialTheme.typography.bodySmall, color = Color(0xFF92400E))
                }
            }

            TextButton(onClick = { detailsExpanded = !detailsExpanded }) {
                Text(if (detailsExpanded) "▲ 詳細項目を閉じる" else "▼ 詳細項目（ロスレス保持データ）を展開")
            }
            if (detailsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("SKU: ${profile.skuOverride ?: profile.resolvedSku()}", style = MaterialTheme.typography.bodySmall)
                    Text("GTIN/EAN: ${profile.gtin ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("材料密度: ${profile.densityGcm3?.let { "$it g/cm³" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("残量: ${profile.remainingWeightGrams?.let { "$it g" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("乾燥条件: ${profile.dryingTempC?.let { "$it°C / ${profile.dryingTimeHours ?: 0}h" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("HueForge TD: ${profile.transmissionDistanceMm?.let { "$it mm" } ?: "—"}", style = MaterialTheme.typography.bodySmall)
                    Text("サムネイル参照: ${profile.thumbFile ?: "なし"}", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    // 書込みボタン群（赤 / 黄 / 緑）
    val visibleTargets = buildList {
        if (writerPrefs.showAnycubicWriter) add(WriteTarget.ANYCUBIC_ACE)
        if (writerPrefs.showTigerTagWriter) add(WriteTarget.TIGER_TAG)
        if (writerPrefs.showOpenPrintTagWriter) add(WriteTarget.OPEN_PRINT_TAG)
    }

    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("書込み先", style = MaterialTheme.typography.labelLarge, color = Color(0xFF475569))
                Text("長押しで詳細ガイド", style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
            }
            if (visibleTargets.isEmpty()) {
                Text("右上の「設定」から書込みボタンを表示できます。", style = MaterialTheme.typography.bodySmall, color = Color(0xFF64748B))
            } else {
                visibleTargets.forEach { target ->
                    val r = WriteReadinessEvaluator.evaluate(target, profile, writerPrefs.simulateNoNfcV)
                    val bgColor = when (r.level) {
                        ReadinessLevel.READY -> Color(0xFF16A34A)
                        ReadinessLevel.INCOMPLETE -> Color(0xFFEAB308)
                        ReadinessLevel.BLOCKED -> Color(0xFFDC2626)
                    }
                    val fgColor = if (r.level == ReadinessLevel.INCOMPLETE) Color(0xFF422006) else Color.White
                    val subColor = when (r.level) {
                        ReadinessLevel.READY -> Color(0xFF15803D)
                        ReadinessLevel.INCOMPLETE -> Color(0xFFB45309)
                        ReadinessLevel.BLOCKED -> Color(0xFFB91C1C)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bgColor, RoundedCornerShape(12.dp))
                                .combinedClickable(
                                    onClick = {
                                        if (r.level == ReadinessLevel.READY) {
                                            if (target == WriteTarget.ANYCUBIC_ACE) onWriteReady(target)
                                            else onShowReadinessSheet(r)
                                        } else {
                                            onShowReadinessSheet(r)
                                        }
                                    },
                                    onLongClick = { onShowReadinessSheet(r) }
                                )
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(target.displayName, color = fgColor, fontWeight = FontWeight.Bold)
                                Text(
                                    text = when (r.level) {
                                        ReadinessLevel.READY -> target.tagShort
                                        ReadinessLevel.INCOMPLETE -> "あと${r.missingKeys.size}項目"
                                        ReadinessLevel.BLOCKED -> "不可"
                                    },
                                    color = fgColor,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                        Text(r.shortCaption, color = subColor, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            TextButton(onClick = onRescan) { Text("ホームへ戻る") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileEditScreen(
    profile: FilamentProfile,
    highlightedKeys: Set<String>,
    onProfileChange: (FilamentProfile) -> Unit,
    onCancel: () -> Unit,
    onConfirm: (FilamentProfile) -> Unit
) {
    var showOtherMaterials by remember { mutableStateOf(false) }
    var hexInput by remember(profile.colorArgb) { mutableStateOf(profile.colorHex()) }
    var nozzleMin by remember(profile.nozzleTempMinC) { mutableStateOf(profile.nozzleTempMinC.toString()) }
    var nozzleMax by remember(profile.nozzleTempMaxC) { mutableStateOf(profile.nozzleTempMaxC.toString()) }
    var bedMin by remember(profile.bedTempMinC) { mutableStateOf(profile.bedTempMinC.toString()) }
    var bedMax by remember(profile.bedTempMaxC) { mutableStateOf(profile.bedTempMaxC.toString()) }
    var weightText by remember(profile.weightGrams) { mutableStateOf(profile.weightGrams.toString()) }

    val matMissing = profile.isMaterialMissing()
    val applyMaterial: (String) -> Unit = { mat ->
        val def = MaterialNormalizer.defaultsFor(mat)
        val newSources = profile.fieldSources.toMutableMap()
        newSources[FilamentProfile.KEY_MATERIAL] = FieldSource.USER_EDITED
        onProfileChange(
            profile.copy(
                material = mat,
                nozzleTempMinC = def.nozzleMin,
                nozzleTempMaxC = def.nozzleMax,
                bedTempMinC = def.bedMin,
                bedTempMaxC = def.bedMax,
                densityGcm3 = profile.densityGcm3 ?: def.density,
                fieldSources = newSources
            )
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7))
    ) {
        Text(
            text = if (matMissing) {
                "素材が未確定のため、PLAを勝手に決め打ちしていません。下の素材チップを選択してください。"
            } else {
                "薄黄色で強調された項目が自動補完／要確認箇所です。「この内容で確定」で元の画面に戻ると緑になります。"
            },
            modifier = Modifier.padding(12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF78350F)
        )
    }

    // 素材チップ（約2σ上位7種 + その他 ▾）
    val isOtherSelected = !matMissing && !MaterialNormalizer.PRIMARY_MATERIALS.contains(profile.material)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("素材（必須）", style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MaterialNormalizer.PRIMARY_MATERIALS.forEach { mat ->
                FilterChip(
                    selected = !matMissing && profile.material == mat,
                    onClick = { applyMaterial(mat) },
                    label = { Text(mat) }
                )
            }
            FilterChip(
                selected = isOtherSelected,
                onClick = { showOtherMaterials = true },
                label = { Text(if (isOtherSelected) "${profile.material} ▾" else "その他 ▾") }
            )
        }
    }

    HighlightFieldBox(highlightedKeys.contains(FilamentProfile.KEY_COLOR), "色 HEX") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color(profile.colorArgb), RoundedCornerShape(8.dp))
                    .border(1.dp, Color.Gray, RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.width(10.dp))
            OutlinedTextField(
                value = hexInput,
                onValueChange = { v ->
                    hexInput = v
                    parseColorHex(v)?.let { onProfileChange(profile.copy(colorArgb = it)) }
                },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HighlightFieldBox(highlightedKeys.contains(FilamentProfile.KEY_NOZZLE_MIN), "ノズル下限℃", Modifier.weight(1f)) {
            OutlinedTextField(
                value = nozzleMin,
                onValueChange = { v ->
                    nozzleMin = v
                    v.toIntOrNull()?.let { onProfileChange(profile.copy(nozzleTempMinC = it)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        }
        HighlightFieldBox(highlightedKeys.contains(FilamentProfile.KEY_NOZZLE_MAX), "ノズル上限℃", Modifier.weight(1f)) {
            OutlinedTextField(
                value = nozzleMax,
                onValueChange = { v ->
                    nozzleMax = v
                    v.toIntOrNull()?.let { onProfileChange(profile.copy(nozzleTempMaxC = it)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HighlightFieldBox(highlightedKeys.contains(FilamentProfile.KEY_BED_MIN), "ベッド下限℃", Modifier.weight(1f)) {
            OutlinedTextField(
                value = bedMin,
                onValueChange = { v ->
                    bedMin = v
                    v.toIntOrNull()?.let { onProfileChange(profile.copy(bedTempMinC = it)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        }
        HighlightFieldBox(highlightedKeys.contains(FilamentProfile.KEY_BED_MAX), "ベッド上限℃", Modifier.weight(1f)) {
            OutlinedTextField(
                value = bedMax,
                onValueChange = { v ->
                    bedMax = v
                    v.toIntOrNull()?.let { onProfileChange(profile.copy(bedTempMaxC = it)) }
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        }
    }

    HighlightFieldBox(highlightedKeys.contains(FilamentProfile.KEY_WEIGHT), "重量 (g)") {
        OutlinedTextField(
            value = weightText,
            onValueChange = { v ->
                weightText = v
                v.toIntOrNull()?.let { onProfileChange(profile.copy(weightGrams = it)) }
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f)) {
            Text("戻る")
        }
        Button(onClick = { onConfirm(profile) }, modifier = Modifier.weight(1f)) {
            Text("この内容で確定")
        }
    }

    if (showOtherMaterials) {
        AlertDialog(
            onDismissRequest = { showOtherMaterials = false },
            title = { Text("その他の素材を選択") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MaterialNormalizer.OTHER_MATERIAL_GROUPS.forEach { group ->
                        Text(group.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            group.items.forEach { item ->
                                FilterChip(
                                    selected = !matMissing && profile.material.equals(item, ignoreCase = true),
                                    onClick = {
                                        applyMaterial(item)
                                        showOtherMaterials = false
                                    },
                                    label = { Text(item) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showOtherMaterials = false }) { Text("閉じる") }
            }
        )
    }
}

@Composable
private fun HighlightFieldBox(
    isHighlighted: Boolean,
    label: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val bg = if (isHighlighted) Color(0xFFFEF3C7) else Color.White
    val borderColor = if (isHighlighted) Color(0xFFF59E0B) else Color(0xFFE2E8F0)
    val borderWidth = if (isHighlighted) 2.dp else 1.dp
    Column(
        modifier = modifier
            .background(bg, RoundedCornerShape(12.dp))
            .border(borderWidth, borderColor, RoundedCornerShape(12.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFF475569))
            if (isHighlighted) {
                Text("自動補完", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB45309))
            }
        }
        content()
    }
}

@Composable
private fun PrefSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun StatusBanner(text: String, isError: Boolean) {
    val bg = if (isError) Color(0xFFFEE2E2) else Color(0xFFEFF6FF)
    val fg = if (isError) Color(0xFF991B1B) else Color(0xFF1E3A8A)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text = text, color = fg, style = MaterialTheme.typography.bodyMedium)
    }
}
