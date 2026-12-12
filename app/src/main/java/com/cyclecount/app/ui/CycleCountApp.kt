package com.cyclecount.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cyclecount.app.data.DumpStateReport
import com.cyclecount.app.data.LiveBatteryInfo
import com.cyclecount.app.data.LiveBatteryReader
import com.cyclecount.app.data.ReportHistoryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val SYSDUMP_CODE = "*#9900#"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CycleCountApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val historyStore = remember(context) { ReportHistoryStore(context) }

    var liveInfo by remember { mutableStateOf(LiveBatteryReader.read(context)) }
    var history by remember { mutableStateOf(historyStore.loadHistory()) }
    var latestReport by remember { mutableStateOf(history.firstOrNull()) }
    var savedFolderUri by remember { mutableStateOf(historyStore.getSavedLogFolderUri()) }

    var isScanning by remember { mutableStateOf(false) }
    var linesScanned by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showRawLines by remember { mutableStateOf(false) }

    fun runScan(block: suspend (onProgress: (Int) -> Unit) -> DumpStateReport) {
        scope.launch {
            isScanning = true
            linesScanned = 0
            errorMessage = null
            try {
                val report = withContext(Dispatchers.IO) {
                    block { count -> linesScanned = count }
                }
                if (!report.hasBatteryData) {
                    errorMessage = "Scanned ${report.linesScanned} lines in ${report.sourceFileName}, " +
                        "but no mSavedBatteryAsoc or mSavedBatteryUsages entries were found."
                } else {
                    latestReport = report
                    history = historyStore.saveReport(report)
                    snackbarHostState.showSnackbar("Parsed ${report.sourceFileName} (${report.linesScanned} lines)")
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "Failed to read dumpState file."
            } finally {
                isScanning = false
            }
        }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            historyStore.saveLogFolderUri(uri)
            savedFolderUri = uri
            runScan { onProgress ->
                DumpFileScanner.scanLogFolderForLatestDump(context, uri, onProgress)
            }
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runScan { onProgress ->
                DumpFileScanner.scanSingleFile(context, uri, onProgress)
            }
        }
    }

    LaunchedEffect(Unit) {
        liveInfo = LiveBatteryReader.read(context)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("CycleCount", fontWeight = FontWeight.Bold)
                        Text(
                            text = "${liveInfo.manufacturer} ${liveInfo.deviceModel} • Android ${liveInfo.androidVersion}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        enabled = !isScanning,
                        onClick = {
                            liveInfo = LiveBatteryReader.read(context)
                            val folderUri = savedFolderUri
                            if (folderUri != null) {
                                runScan { onProgress ->
                                    DumpFileScanner.scanLogFolderForLatestDump(context, folderUri, onProgress)
                                }
                            } else {
                                scope.launch {
                                    snackbarHostState.showSnackbar("Live battery telemetry refreshed")
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh battery stats and rescan log folder")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { Spacer(Modifier.height(2.dp)) }

            if (isScanning) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "Scanning dumpState log…",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                "${String.format(Locale.US, "%,d", linesScanned)} lines scanned",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }

            errorMessage?.let { msg ->
                item {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer
                        )
                    ) {
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }

            liveInfo.nativeCycleCount?.let { nativeCycles ->
                item {
                    InstantOsCycleCard(
                        cycles = nativeCycles,
                        deviceLabel = "${liveInfo.manufacturer} ${liveInfo.deviceModel}"
                    )
                }
            }

            latestReport?.let { report ->
                item {
                    ReportHeroCard(
                        report = report,
                        showRawLines = showRawLines,
                        onToggleRawLines = { showRawLines = !showRawLines }
                    )
                }
            }

            item {
                if (liveInfo.isSamsung) {
                    SysDumpWizardCard(
                        hasSavedFolder = savedFolderUri != null,
                        onOpenDialer = { openDialerWithSysDump(context) },
                        onCopyCode = {
                            copyToClipboard(context, "SysDump Code", SYSDUMP_CODE)
                            scope.launch {
                                snackbarHostState.showSnackbar("Copied $SYSDUMP_CODE to clipboard")
                            }
                        },
                        onOpenDeviceInfo = { openDeviceInfoSettings(context) },
                        onRescanSavedFolder = {
                            savedFolderUri?.let { uri ->
                                runScan { onProgress ->
                                    DumpFileScanner.scanLogFolderForLatestDump(context, uri, onProgress)
                                }
                            }
                        },
                        onSelectLogFolder = {
                            openFolderLauncher.launch(defaultLogFolderInitialUri())
                        },
                        onPickFileDirectly = {
                            openFileLauncher.launch(arrayOf("*/*"))
                        }
                    )
                } else {
                    PixelAndAndroidWizardCard(
                        isPixel = liveInfo.isPixel,
                        onOpenDeviceInfo = { openDeviceInfoSettings(context) },
                        onPickBugReport = {
                            openFileLauncher.launch(arrayOf("*/*"))
                        }
                    )
                }
            }

            item {
                AdbFallbackCard(
                    onCopyAdb = {
                        val cmd = "adb shell dumpsys battery"
                        copyToClipboard(context, "ADB Command", cmd)
                        scope.launch {
                            snackbarHostState.showSnackbar("Copied \"$cmd\" to clipboard")
                        }
                    }
                )
            }

            item {
                LiveBatteryCard(liveInfo = liveInfo)
            }

            if (history.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Scan History",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        TextButton(
                            onClick = {
                                historyStore.clearHistory()
                                history = emptyList()
                                latestReport = null
                            }
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Clear")
                        }
                    }
                }

                items(history, key = { "${it.sourceFileName}-${it.parsedAtEpochMs}" }) { item ->
                    HistoryRowCard(
                        report = item,
                        onClick = { latestReport = item }
                    )
                }
            }

            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReportHeroCard(
    report: DumpStateReport,
    showRawLines: Boolean,
    onToggleRawLines: () -> Unit
) {
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Samsung Battery Report",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = formatTimestamp(report.parsedAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    modifier = Modifier.weight(1f),
                    label = "Battery Health",
                    sublabel = report.healthSourceKey ?: "mSavedBatteryAsoc",
                    value = report.batteryHealthPercent?.let { "$it%" } ?: "—",
                    accentColor = healthColor(report.batteryHealthPercent)
                )
                MetricTile(
                    modifier = Modifier.weight(1f),
                    label = "Cycle Count",
                    sublabel = report.cycleSourceKey ?: "Not in dumpState",
                    value = report.cycleCount?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                    accentColor = MaterialTheme.colorScheme.primary
                )
            }

            if (report.cycleCount == null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "Why Cycle Count is \"—\": This device's dumpState log did not include mSavedBatteryUsages (common on some Galaxy Tab / One UI builds). Expand \"Show raw log lines\" below to inspect what Samsung logged.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                report.rawBatteryUsages?.let {
                    AssistChip(onClick = {}, label = { Text("Raw usages: $it") })
                }
                report.maxTempCelsius?.let {
                    AssistChip(onClick = {}, label = { Text("Peak temp: ${String.format(Locale.US, "%.1f", it)}°C") })
                }
                report.maxCurrentMa?.let {
                    AssistChip(onClick = {}, label = { Text("Peak current: $it mA") })
                }
            }

            Text(
                text = "Source: ${report.sourceFileName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (report.matchedLines.isNotEmpty()) {
                TextButton(
                    onClick = onToggleRawLines,
                    modifier = Modifier.align(Alignment.Start)
                ) {
                    Text(if (showRawLines) "Hide raw log lines" else "Show raw log lines")
                    Icon(
                        imageVector = if (showRawLines) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null
                    )
                }
                AnimatedVisibility(visible = showRawLines) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            report.matchedLines.forEach { line ->
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    modifier: Modifier = Modifier,
    label: String,
    sublabel: String,
    value: String,
    accentColor: Color
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = accentColor
            )
            Text(sublabel, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun InstantOsCycleCard(cycles: Int, deviceLabel: String) {
    ElevatedCard(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "OS-Reported Cycle Count",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = "Read directly from $deviceLabel (Android 14+ API)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Text(
                text = "$cycles",
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun SysDumpWizardCard(
    hasSavedFolder: Boolean,
    onOpenDialer: () -> Unit,
    onCopyCode: () -> Unit,
    onOpenDeviceInfo: () -> Unit,
    onRescanSavedFolder: () -> Unit,
    onSelectLogFolder: () -> Unit,
    onPickFileDirectly: () -> Unit
) {
    ElevatedCard(shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Samsung SysDump Method (3 Steps)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )

            Text(
                text = "On One UI 7+ (select regions), Battery Health & Cycle Count may also appear natively in Settings → About phone → Battery information.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onOpenDeviceInfo, modifier = Modifier.fillMaxWidth()) {
                Text("Check About Phone Settings")
            }

            HorizontalDivider()

            Text(
                text = "1. Open SysDump",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "Dial *#9900# in the Samsung Phone app. If it doesn't open, turn off Auto Blocker temporarily (Settings → Security and privacy → Auto Blocker).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = onOpenDialer, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Dialpad, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Dialer")
                }
                OutlinedButton(onClick = onCopyCode) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy *#9900#")
                }
            }

            HorizontalDivider()

            Text(
                text = "2. Export Dump in SysDump",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "• Tap \"Run dumpstate/logcat\" (takes 2–3 min, then tap OK)\n" +
                    "• Tap \"Copy to sdcard (include CP Ramdump)\" (wait, tap OK)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            HorizontalDivider()

            Text(
                text = "3. Auto-Scan dumpState Log",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "No third-party log viewer needed. Select Internal storage → log once, and CycleCount will automatically find and parse your newest dumpState_* file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (hasSavedFolder) {
                Button(
                    onClick = onRescanSavedFolder,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Re-scan Saved log Folder")
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val folderModifier = Modifier.weight(1f)
                if (hasSavedFolder) {
                    OutlinedButton(onClick = onSelectLogFolder, modifier = folderModifier) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Change Folder")
                    }
                } else {
                    Button(onClick = onSelectLogFolder, modifier = folderModifier) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Select log Folder")
                    }
                }
                OutlinedButton(onClick = onPickFileDirectly) {
                    Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Pick File")
                }
            }
        }
    }
}

@Composable
private fun PixelAndAndroidWizardCard(
    isPixel: Boolean,
    onOpenDeviceInfo: () -> Unit,
    onPickBugReport: () -> Unit
) {
    ElevatedCard(shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isPixel) "Google Pixel Battery Methods" else "Android Battery Methods",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "1. Check Native OS Readout\n" +
                    "On Android 14+ (Pixel 6 and newer), Cycle Count is shown automatically above if exposed by the OS, or under Settings → About phone → Battery information.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FilledTonalButton(onClick = onOpenDeviceInfo, modifier = Modifier.fillMaxWidth()) {
                Text("Open About Phone Settings")
            }

            HorizontalDivider()

            Text(
                text = "2. Scan Android Bug Report (.zip / .txt)\n" +
                    "Enable Developer options → Take bug report, then select the generated bugreport-*.zip file here to extract Cycle count and State of health.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(onClick = onPickBugReport, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Rounded.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Pick bugreport-*.zip or .txt")
            }
        }
    }
}

@Composable
private fun AdbFallbackCard(onCopyAdb: () -> Unit) {
    ElevatedCard(shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                    text = "PC / ADB Fallback (All Devices)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = "If your device hides cycle count from SysDump or Android APIs, connect to a PC with USB Debugging and run:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(onClick = onCopyAdb, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("Copy: adb shell dumpsys battery", fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun LiveBatteryCard(liveInfo: LiveBatteryInfo) {
    ElevatedCard(shape = RoundedCornerShape(20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Rounded.BatteryChargingFull,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    "Live Battery Telemetry",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            InfoRow("Charge Level", "${liveInfo.levelPercent}% (${liveInfo.statusLabel})")
            InfoRow("Temperature", "${String.format(Locale.US, "%.1f", liveInfo.temperatureCelsius)}°C")
            InfoRow("Voltage", "${liveInfo.voltageMv} mV")
            InfoRow("OS Health Status", liveInfo.healthLabel)
            liveInfo.chargeCounterMah?.let {
                InfoRow("Current Charge Counter", "$it mAh")
            }
            liveInfo.nativeCycleCount?.let {
                InfoRow("Android 14+ Native Cycle Count", "$it cycles")
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun HistoryRowCard(
    report: DumpStateReport,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = report.sourceFileName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = formatTimestamp(report.parsedAtEpochMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = report.batteryHealthPercent?.let { "$it% health" } ?: "—",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = healthColor(report.batteryHealthPercent)
                )
                Text(
                    text = report.cycleCount?.let { "${String.format(Locale.US, "%.2f", it)} cycles" } ?: "—",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

private fun healthColor(percent: Int?): Color = when {
    percent == null -> Color.Gray
    percent >= 90 -> Color(0xFF0D8A5A)
    percent >= 80 -> Color(0xFFD97706)
    else -> Color(0xFFDC2626)
}

private fun openDialerWithSysDump(context: Context) {
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:*%239900%23"))
    context.startActivity(intent)
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
}

private fun openDeviceInfoSettings(context: Context) {
    runCatching {
        context.startActivity(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
    }
}

private fun defaultLogFolderInitialUri(): Uri? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
    return DocumentsContract.buildDocumentUri(
        "com.android.externalstorage.documents",
        "primary:log"
    )
}

private fun formatTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.getDefault()).format(Date(epochMs))
}
