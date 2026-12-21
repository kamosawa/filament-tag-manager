package dev.local.filamenttagmanager

import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.local.filamenttagmanager.data.AppPrefs
import dev.local.filamenttagmanager.data.QrResolveResult
import dev.local.filamenttagmanager.data.QrResolver
import dev.local.filamenttagmanager.data.ScanMode
import dev.local.filamenttagmanager.model.FieldSource
import dev.local.filamenttagmanager.model.FilamentProfile
import dev.local.filamenttagmanager.model.TagFormat
import dev.local.filamenttagmanager.model.WriteReadinessEvaluator
import dev.local.filamenttagmanager.model.WriteTarget
import dev.local.filamenttagmanager.nfc.TagDetector
import dev.local.filamenttagmanager.nfc.encoder.AceTagEncoder
import dev.local.filamenttagmanager.ui.AppScreen
import dev.local.filamenttagmanager.ui.MainScreen
import dev.local.filamenttagmanager.ui.WriteDialogState
import dev.local.filamenttagmanager.ui.WriterPrefsState

class MainActivity : ComponentActivity(), NfcAdapter.ReaderCallback {
    private var nfcAdapter: NfcAdapter? = null
    private lateinit var prefs: AppPrefs
    private lateinit var qrResolver: QrResolver

    private var currentScreen by mutableStateOf(AppScreen.HOME)
    private var backStack by mutableStateOf<List<AppScreen>>(emptyList())
    private var statusMessage by mutableStateOf("")
    private var currentProfile by mutableStateOf<FilamentProfile?>(null)
    private var libraryProfiles by mutableStateOf<List<FilamentProfile>>(emptyList())
    private var scanMode by mutableStateOf(ScanMode.SINGLE)
    private var highlightedKeys by mutableStateOf<Set<String>>(emptySet())
    private var writerPrefs by mutableStateOf(WriterPrefsState())
    private var writeDialog by mutableStateOf<WriteDialogState?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        nfcAdapter = NfcAdapter.getDefaultAdapter(this)
        prefs = AppPrefs(this)

        scanMode = prefs.lastScanMode
        writerPrefs = WriterPrefsState(
            showAnycubicWriter = prefs.showAnycubicWriter,
            showTigerTagWriter = prefs.showTigerTagWriter,
            showOpenPrintTagWriter = prefs.showOpenPrintTagWriter,
            simulateNoNfcV = prefs.simulateNoNfcV,
            colorByteOrder = prefs.colorByteOrder
        )
        qrResolver = QrResolver(this)
        libraryProfiles = qrResolver.loadAllProfiles()

        setContent {
            MaterialTheme {
                MainScreen(
                    currentScreen = currentScreen,
                    nfcAvailable = nfcAdapter != null,
                    nfcEnabled = nfcAdapter?.isEnabled == true,
                    statusMessage = statusMessage,
                    profile = currentProfile,
                    libraryProfiles = libraryProfiles,
                    scanMode = scanMode,
                    qrResolver = qrResolver,
                    highlightedKeys = highlightedKeys,
                    writerPrefs = writerPrefs,
                    writeDialog = writeDialog,
                    onNavigate = { screen ->
                        if (screen == AppScreen.HOME) {
                            backStack = emptyList()
                            currentScreen = AppScreen.HOME
                        } else {
                            navigateTo(screen)
                        }
                        if (screen != AppScreen.EDIT) highlightedKeys = emptySet()
                    },
                    onBack = {
                        navigateBack()
                    },
                    onScanModeChange = { mode ->
                        scanMode = mode
                        prefs.lastScanMode = mode
                    },
                    onSingleQrDetected = { result ->
                        vibrateShort()
                        when (result) {
                            is QrResolveResult.Matched -> {
                                currentProfile = result.profile
                                highlightedKeys = emptySet()
                                statusMessage = "${result.matchLevel}一致：${result.profile.brand} (${result.rawCode})"
                                navigateTo(AppScreen.VIEW)
                            }
                            is QrResolveResult.Unknown -> {
                                currentProfile = result.profile
                                highlightedKeys = emptySet()
                                statusMessage = "未登録コード：${result.rawCode}（編集して確定すると次回から自動一致）"
                                navigateTo(AppScreen.EDIT)
                            }
                            is QrResolveResult.Ignored -> {
                                statusMessage = "ノイズQRを除外：${result.reason}"
                            }
                        }
                    },
                    onSelectBatchProfile = { selected, badge ->
                        currentProfile = selected
                        highlightedKeys = emptySet()
                        statusMessage = "$badge：${selected.brand} (${selected.sourceRef ?: ""})"
                        if (selected.isMaterialMissing()) navigateTo(AppScreen.EDIT)
                        else navigateTo(AppScreen.VIEW)
                    },
                    onSelectProfile = { selected ->
                        currentProfile = selected
                        highlightedKeys = emptySet()
                        statusMessage = "読み込み：${selected.brand} (${selected.sourceRef ?: selected.sourceFormat.label})"
                        navigateTo(AppScreen.VIEW)
                    },
                    onProfileChange = { currentProfile = it },
                    onStartManual = {
                        currentProfile = FilamentProfile(
                            sourceFormat = TagFormat.MANUAL,
                            brand = "Generic",
                            material = "PLA",
                            colorArgb = 0xFFFF0000.toInt(),
                            fieldSources = mapOf(
                                FilamentProfile.KEY_MATERIAL to FieldSource.MISSING,
                                FilamentProfile.KEY_COLOR to FieldSource.DEFAULT_GUESSED,
                                FilamentProfile.KEY_DIAMETER to FieldSource.DEFAULT_GUESSED,
                                FilamentProfile.KEY_NOZZLE_MIN to FieldSource.MISSING,
                                FilamentProfile.KEY_NOZZLE_MAX to FieldSource.MISSING,
                                FilamentProfile.KEY_BED_MIN to FieldSource.MISSING,
                                FilamentProfile.KEY_BED_MAX to FieldSource.MISSING,
                                FilamentProfile.KEY_WEIGHT to FieldSource.DEFAULT_GUESSED
                            )
                        )
                        highlightedKeys = emptySet()
                        statusMessage = "手動入力モードです。素材を選ぶと温度候補が自動入力されます。"
                        navigateTo(AppScreen.EDIT)
                    },
                    onStartAutoFill = {
                        val active = currentProfile ?: return@MainScreen
                        val (filled, keys) = WriteReadinessEvaluator.applyAutoFill(active)
                        currentProfile = filled
                        highlightedKeys = keys
                        navigateTo(AppScreen.EDIT)
                    },
                    onConfirmEdit = { edited ->
                        val updatedSources = edited.fieldSources.toMutableMap()
                        val requiredKeys = listOf(
                            FilamentProfile.KEY_COLOR,
                            FilamentProfile.KEY_DIAMETER,
                            FilamentProfile.KEY_NOZZLE_MIN,
                            FilamentProfile.KEY_NOZZLE_MAX,
                            FilamentProfile.KEY_BED_MIN,
                            FilamentProfile.KEY_BED_MAX,
                            FilamentProfile.KEY_WEIGHT
                        )
                        requiredKeys.forEach { k ->
                            updatedSources[k] = when {
                                highlightedKeys.contains(k) -> FieldSource.AUTO_ACCEPTED
                                updatedSources[k] in setOf(FieldSource.MISSING, FieldSource.DEFAULT_GUESSED) -> FieldSource.USER_EDITED
                                else -> updatedSources[k] ?: FieldSource.USER_EDITED
                            }
                        }
                        if (!edited.isMaterialMissing()) {
                            updatedSources[FilamentProfile.KEY_MATERIAL] =
                                updatedSources[FilamentProfile.KEY_MATERIAL] ?: FieldSource.USER_EDITED
                        }
                        val confirmed = edited.copy(fieldSources = updatedSources)
                        if (confirmed.sourceFormat == TagFormat.QR_CODE || confirmed.sourceFormat == TagFormat.BARCODE) {
                            if (qrResolver.saveOrUpdateEntry(confirmed)) {
                                libraryProfiles = qrResolver.loadAllProfiles()
                            }
                        }
                        currentProfile = confirmed
                        highlightedKeys = emptySet()
                        if (backStack.lastOrNull() == AppScreen.VIEW) {
                            backStack = backStack.dropLast(1)
                        }
                        currentScreen = AppScreen.VIEW
                    },
                    onWriterPrefsChange = { next ->
                        writerPrefs = next
                        prefs.showAnycubicWriter = next.showAnycubicWriter
                        prefs.showTigerTagWriter = next.showTigerTagWriter
                        prefs.showOpenPrintTagWriter = next.showOpenPrintTagWriter
                        prefs.simulateNoNfcV = next.simulateNoNfcV
                        prefs.colorByteOrder = next.colorByteOrder
                    },
                    onStartWrite = { target, count ->
                        writeDialog = WriteDialogState(
                            target = target,
                            targetCount = count,
                            writtenCount = 0,
                            message = "1枚目の空白NTAG213 / 215シールをかざしてください。"
                        )
                    },
                    onCancelWrite = {
                        writeDialog = null
                    },
                    onExitApp = {
                        finish()
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
        nfcAdapter?.enableReaderMode(this, this, flags, null)
    }

    override fun onPause() {
        super.onPause()
        nfcAdapter?.disableReaderMode(this)
    }

    override fun onTagDiscovered(tag: Tag) {
        val activeWrite = writeDialog
        val activeProfile = currentProfile

        if (activeWrite != null && !activeWrite.isComplete && activeProfile != null) {
            if (activeWrite.target != WriteTarget.ANYCUBIC_ACE) {
                runOnUiThread {
                    writeDialog = activeWrite.copy(
                        message = "この規格の書込み（${activeWrite.target.displayName}）はM7で実装予定です。"
                    )
                }
                return
            }

            val result = AceTagEncoder.writeAndVerify(
                tag = tag,
                profile = activeProfile,
                colorOrder = writerPrefs.colorByteOrder,
                disallowedUidHex = activeWrite.firstUidHex
            )
            runOnUiThread {
                result.onSuccess { uidHex ->
                    vibrateShort()
                    val newCount = activeWrite.writtenCount + 1
                    if (newCount >= activeWrite.targetCount) {
                        writeDialog = activeWrite.copy(
                            writtenCount = newCount,
                            firstUidHex = activeWrite.firstUidHex ?: uidHex,
                            message = "全${activeWrite.targetCount}枚の書き込みとVerifyが完了しました。",
                            isComplete = true
                        )
                        statusMessage = "書き込み完了（${activeProfile.material} ${activeProfile.colorHex()}）"
                    } else {
                        writeDialog = activeWrite.copy(
                            writtenCount = newCount,
                            firstUidHex = uidHex,
                            message = "1枚目 OK ($uidHex)。続けて反対側用の2枚目のNTAG213をかざしてください。"
                        )
                    }
                }.onFailure { err ->
                    writeDialog = activeWrite.copy(
                        message = "エラー: ${err.message}"
                    )
                }
            }
            return
        }

        // 通常スキャンモード
        val decoded = TagDetector.detectAndDecode(tag, writerPrefs.colorByteOrder)
        runOnUiThread {
            decoded.onSuccess { profile ->
                vibrateShort()
                currentProfile = profile
                highlightedKeys = emptySet()
                navigateTo(AppScreen.VIEW)
                statusMessage = "読み取り成功：${profile.sourceFormat.label} (${profile.material} ${profile.colorHex()})"
            }.onFailure { err ->
                statusMessage = "エラー: ${err.message}"
            }
        }
    }

    private fun navigateTo(screen: AppScreen) {
        if (currentScreen == screen) return
        backStack = backStack + currentScreen
        currentScreen = screen
    }

    private fun navigateBack() {
        val previous = backStack.lastOrNull()
        if (previous != null) {
            backStack = backStack.dropLast(1)
            if (currentScreen == AppScreen.EDIT) highlightedKeys = emptySet()
            currentScreen = previous
        } else {
            currentScreen = AppScreen.HOME
        }
    }

    private fun vibrateShort() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager
            vm.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }
        vibrator.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}
