package com.aisling.somawatch

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.health.connect.client.PermissionController
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class CompanionTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Rounded.Dashboard),
    SLEEP("Sleep", Icons.Rounded.NightsStay),
    CARDIO("Cardio", Icons.AutoMirrored.Rounded.DirectionsRun),
    STUDIO("Studio", Icons.Rounded.Watch)
}

private object CompanionColors {
    val Bg = Color(0xFF05070C)
    val NavBar = Color(0xFF090D16)
    val CardBg = Color(0xFF0C121E)
    val CardInner = Color(0xFF111A2B)
    val CardBorder = Color(0xFF1C273D)
    val Cyan = Color(0xFF38BDF8)
    val Indigo = Color(0xFF6366F1)
    val Emerald = Color(0xFF10B981)
    val Coral = Color(0xFFF43F5E)
    val Purple = Color(0xFFA855F7)
    val SlateButton = Color(0xFF1B263B)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)
}

class MobileMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val db = SomaHealthDb.get(this)
        val cachedBio = MobileBiometricsStore.loadLastSummary(this)
        if (cachedBio != null) {
            // If cached summary is from an earlier calendar day, immediately roll over 7d load from local SQLite
            // (and live `/soma/request_weekly_sync` will also reconcile with the watch right away!).
            val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            val isStaleDay = cachedBio.timestamp > 0L &&
                dayFmt.format(Date(cachedBio.timestamp)) != dayFmt.format(Date())
            if (isStaleDay) {
                val rolling = db.computeRolling7dFromWorkouts()
                val refreshed = MobileBiometricsStore.updateRollingWeeklyTotals(
                    context = this,
                    weeklyZ2Min = rolling.z2Min,
                    weeklyZ3Min = rolling.z3Min,
                    weeklyVigMin = rolling.vigMin,
                    weeklyCardioLoadMin = rolling.loadMin
                )
                SomaMobileState.setLastBioSummary(refreshed)
            } else {
                SomaMobileState.setLastBioSummary(cachedBio)
            }
        }
        SomaMobileState.refreshFromDb(db)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = CompanionColors.Bg
                ) {
                    SomaCompanionScreen()
                }
            }
        }
    }
}

@Composable
fun SomaCompanionScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val connectedWatch by SomaMobileState.connectedWatchName.collectAsState()
    val lastWatchMessage by SomaMobileState.lastWatchMessage.collectAsState()
    val agentStatus by SomaMobileState.julesStatus.collectAsState()
    val otaStatus by SomaMobileState.otaStatus.collectAsState()
    val otaProgress by SomaMobileState.otaProgress.collectAsState()
    val latestRelease by SomaMobileState.latestRelease.collectAsState()
    val lastBio by SomaMobileState.lastBioSummary.collectAsState()
    val dbStats by SomaMobileState.healthDbStats.collectAsState()
    val sleepNights by SomaMobileState.sleepNights.collectAsState()
    val recoveryAgg by SomaMobileState.recoveryAggregate.collectAsState()
    val recentWorkouts by SomaMobileState.recentWorkouts.collectAsState()
    val dailyHrvTrend by SomaMobileState.dailyHrvTrend.collectAsState()
    val watchLogs by SomaMobileState.watchEventLogs.collectAsState()
    val gestureConfig by SomaMobileState.gestureConfig.collectAsState()
    val gestureEvents by SomaMobileState.gestureEvents.collectAsState()
    val hcStatus by SomaMobileState.healthConnectStatus.collectAsState()
    val localApiUrl by SomaLocalApiServer.runningUrl.collectAsState()
    val isBusy by SomaMobileState.isBusy.collectAsState()

    var selectedTab by remember { mutableStateOf(CompanionTab.TODAY) }

    val savedGoals = remember { MobileBiometricsStore.loadGoals(context) }
    var maxHrInput by remember { mutableStateOf(savedGoals.first.toString()) }
    var z2GoalInput by remember { mutableStateOf(savedGoals.second.toString()) }
    var vigGoalInput by remember { mutableStateOf(savedGoals.third.toString()) }
    var noiseDbInput by remember { mutableStateOf(MobileBiometricsStore.loadNoiseThreshold(context).toString()) }

    var isSyncingHc by remember { mutableStateOf(false) }

    val hcPermLauncher = rememberLauncherForActivityResult(
        contract = PermissionController.createRequestPermissionResultContract()
    ) { granted ->
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        scope.launch {
            // Also ask Galaxy Watch 8 to flush any archived overnight BioActive HR/HRV samples
            requestWatchSleepSync(context)
            try {
                if (granted.isNotEmpty() || HealthConnectManager.hasReadablePermissions(context)) {
                    SomaMobileState.setHealthConnectStatus("[$ts] Permissions granted — syncing 29 days of sleep & HRV...")
                    val res = HealthConnectManager.syncLast30Days(context)
                    SomaMobileState.refreshFromDb(SomaHealthDb.get(context))
                    SomaMobileState.setHealthConnectStatus(
                        res.fold(onSuccess = { it }, onFailure = { it.localizedMessage ?: "Sync error" })
                    )
                } else {
                    SomaMobileState.setHealthConnectStatus(
                        "[$ts] Permission popup blocked or denied — tap the gear button (⚙) → App permissions → Soma Watch → Allow all"
                    )
                }
            } finally {
                isSyncingHc = false
            }
        }
    }

    var promptDraft by remember { mutableStateOf("") }
    var tokenInput by remember { mutableStateOf(GitHubJulesClient.getSavedToken(context)) }
    var tokenSavedNotice by remember { mutableStateOf(tokenInput.isNotEmpty()) }
    var geminiKeyInput by remember { mutableStateOf(GeminiVoiceClient.getSavedApiKey(context)) }
    var geminiSavedNotice by remember { mutableStateOf(geminiKeyInput.isNotEmpty()) }
    var showKeysSection by remember { mutableStateOf(!(tokenSavedNotice && geminiSavedNotice)) }

    var mapPackInfo by remember { mutableStateOf(OfflineMapPackManager.loadSavedInfo(context)) }
    var mapStyle by remember { mutableStateOf(mapPackInfo?.style ?: "voyager") }
    var mapSyncStatus by remember { mutableStateOf("") }
    var isSyncingMap by remember { mutableStateOf(false) }
    var danceAudioDebug by remember {
        mutableStateOf(
            context.getSharedPreferences("soma_mobile_prefs", Context.MODE_PRIVATE)
                .getBoolean("dance_audio_debug", false)
        )
    }

    fun launchOfflineMapSync() {
        if (isSyncingMap) return
        isSyncingMap = true
        mapSyncStatus = "Starting offline map sync..."
        scope.launch {
            val res = OfflineMapPackManager.downloadAndSyncArea(
                context = context,
                style = mapStyle,
                onProgress = { msg -> mapSyncStatus = msg }
            )
            res.fold(
                onSuccess = { info ->
                    mapPackInfo = info
                    val kb = info.sizeBytes / 1024
                    mapSyncStatus = "Synced ${info.tileCount} tiles (${kb} KB) to Galaxy Watch 8 ✓"
                },
                onFailure = { err ->
                    mapSyncStatus = "Map sync error: ${err.localizedMessage}"
                }
            )
            isSyncingMap = false
        }
    }

    val mapLocPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) {
            launchOfflineMapSync()
        } else {
            mapSyncStatus = "Location permission needed to cache your running area"
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            val spoken = matches?.firstOrNull()?.trim()
            if (!spoken.isNullOrEmpty()) {
                promptDraft = spoken
            }
        }
    }

    LaunchedEffect(Unit) {
        // One-shot cleanup of Dec 20 false pre-sleep window (20:00 -> Dec 21 00:35) before hardware sleep detection
        val prefs = context.getSharedPreferences("soma_mobile_prefs", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("auto_trimmed_dec20_presleep_v1", false)) {
            val fromCal = java.util.Calendar.getInstance().apply {
                set(2026, java.util.Calendar.DECEMBER, 20, 20, 0, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val toCal = java.util.Calendar.getInstance().apply {
                set(2026, java.util.Calendar.DECEMBER, 21, 0, 35, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
            val fromMs = fromCal.timeInMillis
            val toMs = toCal.timeInMillis
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val db = SomaHealthDb.get(context)
                val deleted = db.pruneWatchSamplesInRange(fromMs, toMs)
                if (deleted > 0) {
                    db.writeExportFile(context)
                    SomaMobileState.refreshFromDb(db)
                }
                pushPruneSleepRangesToWatch(context, listOf(fromMs to toMs))
            }
            prefs.edit().putBoolean("auto_trimmed_dec20_presleep_v1", true).apply()
        }
        refreshConnectedWatch(context)
        requestWatchGestureState(context)
        requestWatchWeeklySync(context)
    }

    fun triggerHealthConnectSync() {
        if (isSyncingHc) return
        isSyncingHc = true
        val ts = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        SomaMobileState.setHealthConnectStatus("[$ts] Checking Health Connect...")
        scope.launch {
            // Also ask Galaxy Watch 8 to flush any archived overnight BioActive HR/HRV samples
            requestWatchSleepSync(context)
            try {
                val sdk = HealthConnectManager.sdkStatus(context)
                if (sdk != androidx.health.connect.client.HealthConnectClient.SDK_AVAILABLE) {
                    SomaMobileState.setHealthConnectStatus("[$ts] Health Connect unavailable (SDK code $sdk) — install/update from Google Play")
                    isSyncingHc = false
                    return@launch
                }
                if (HealthConnectManager.hasReadablePermissions(context)) {
                    SomaMobileState.setHealthConnectStatus("[$ts] Syncing sleep & HRV from Health Connect...")
                    val res = HealthConnectManager.syncLast30Days(context)
                    SomaMobileState.refreshFromDb(SomaHealthDb.get(context))
                    SomaMobileState.setHealthConnectStatus(
                        res.fold(onSuccess = { it }, onFailure = { it.localizedMessage ?: "Sync error" })
                    )
                    isSyncingHc = false
                } else {
                    SomaMobileState.setHealthConnectStatus("[$ts] Requesting Health Connect read permissions...")
                    try {
                        hcPermLauncher.launch(HealthConnectManager.REQUIRED_PERMISSIONS)
                    } catch (e: Exception) {
                        SomaMobileState.setHealthConnectStatus(
                            "[$ts] Could not open permission popup (${e.javaClass.simpleName}) — tap gear icon (⚙) to grant Soma Watch manually"
                        )
                        isSyncingHc = false
                    }
                }
            } catch (e: Exception) {
                SomaMobileState.setHealthConnectStatus("[$ts] HC error (${e.javaClass.simpleName}): ${e.localizedMessage}")
                isSyncingHc = false
            }
        }
    }

    SomaCompanionScaffold(
        selectedTab = selectedTab,
        onSelectTab = { selectedTab = it },
        connectedWatch = connectedWatch,
        lastWatchMessage = lastWatchMessage,
        agentStatus = agentStatus,
        otaStatus = otaStatus,
        otaProgress = otaProgress,
        latestRelease = latestRelease,
        lastBio = lastBio,
        dbStats = dbStats,
        sleepNights = sleepNights,
        recoveryAgg = recoveryAgg,
        recentWorkouts = recentWorkouts,
        dailyHrvTrend = dailyHrvTrend,
        watchLogs = watchLogs,
        gestureConfig = gestureConfig,
        gestureEvents = gestureEvents,
        onUpdateGestureConfig = { newCfg ->
            SomaMobileState.setGestureConfig(newCfg)
            scope.launch { pushGestureConfigToWatch(context, newCfg) }
        },
        onRefreshGestures = {
            scope.launch { requestWatchGestureState(context) }
        },
        hcStatus = hcStatus,
        isSyncingHc = isSyncingHc,
        localApiUrl = localApiUrl,
        isBusy = isBusy,
        maxHrInput = maxHrInput,
        onMaxHrChange = { maxHrInput = it.filter { c -> c.isDigit() }.take(3) },
        z2GoalInput = z2GoalInput,
        onZ2GoalChange = { z2GoalInput = it.filter { c -> c.isDigit() }.take(3) },
        vigGoalInput = vigGoalInput,
        onVigGoalChange = { vigGoalInput = it.filter { c -> c.isDigit() }.take(3) },
        noiseDbInput = noiseDbInput,
        onNoiseDbChange = { noiseDbInput = it.filter { c -> c.isDigit() }.take(3) },
        onSaveGoals = {
            val maxHr = (maxHrInput.toIntOrNull() ?: 190).coerceIn(130, 225)
            val z2Goal = (z2GoalInput.toIntOrNull() ?: 150).coerceIn(30, 600)
            val vigGoal = (vigGoalInput.toIntOrNull() ?: 75).coerceIn(15, 300)
            val noiseDb = (noiseDbInput.toIntOrNull() ?: 85).coerceIn(65, 110)
            MobileBiometricsStore.saveGoals(context, maxHr, z2Goal, vigGoal, noiseDb)
            scope.launch { syncGoalsToWatch(context, maxHr, z2Goal, vigGoal, noiseDb) }
        },
        onSyncHealthConnect = { triggerHealthConnectSync() },
        onTrimSleepNight = { origStart, origEnd, newStart, newEnd ->
            scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val db = SomaHealthDb.get(context)
                val prunedRanges = db.trimOrDeleteSleepNight(origStart, origEnd, newStart, newEnd)
                db.writeExportFile(context)
                SomaMobileState.refreshFromDb(db)
                if (prunedRanges.isNotEmpty()) {
                    pushPruneSleepRangesToWatch(context, prunedRanges)
                }
            }
        },
        onOpenHealthConnectSettings = {
            runCatching { context.startActivity(HealthConnectManager.createHealthConnectSettingsIntent()) }
        },
        onRefreshWatch = {
            scope.launch {
                refreshConnectedWatch(context)
                requestWatchWeeklySync(context)
            }
        },
        onPingWatch = { scope.launch { pingWatch(context) } },
        danceAudioDebug = danceAudioDebug,
        onToggleDanceAudioDebug = { enabled ->
            danceAudioDebug = enabled
            context.getSharedPreferences("soma_mobile_prefs", Context.MODE_PRIVATE)
                .edit().putBoolean("dance_audio_debug", enabled).apply()
            scope.launch { pushDanceAudioDebugToggle(context, enabled) }
        },
        mapPackInfo = mapPackInfo,
        mapStyle = mapStyle,
        onMapStyleChange = { mapStyle = it },
        mapSyncStatus = mapSyncStatus,
        isSyncingMap = isSyncingMap,
        onDownloadMap = {
            val hasLoc = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (hasLoc) {
                launchOfflineMapSync()
            } else {
                mapLocPermLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        },
        promptDraft = promptDraft,
        onPromptDraftChange = { promptDraft = it },
        onVoicePrompt = {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Describe a feature or metric for Soma Watch")
            }
            speechLauncher.launch(intent)
        },
        onSendIssue = {
            val text = promptDraft.trim()
            if (text.isNotEmpty()) {
                promptDraft = ""
                scope.launch { GitHubJulesClient.createJulesIssue(context, text, source = "Phone") }
            }
        },
        onCheckOta = { scope.launch { GitHubOtaManager.checkLatestRelease() } },
        onPushWatchOta = { url, tag ->
            scope.launch { GitHubOtaManager.pushWearOtaToWatch(context, url, tag) }
        },
        onInstallPhoneOta = { url, _ ->
            scope.launch { GitHubOtaManager.downloadAndInstallMobileOta(context, url) }
        },
        onToggleLocalApi = { enabled ->
            if (enabled) SomaLocalApiServer.start(context) else SomaLocalApiServer.stop()
        },
        onShareExport = {
            scope.launch {
                val file = SomaHealthDb.get(context).writeExportFile(context)
                val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Soma Watch Health Export (for Claude Code)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share Health JSON"))
            }
        },
        tokenInput = tokenInput,
        onTokenChange = { tokenInput = it; tokenSavedNotice = false },
        tokenSavedNotice = tokenSavedNotice,
        geminiKeyInput = geminiKeyInput,
        onGeminiKeyChange = { geminiKeyInput = it; geminiSavedNotice = false },
        geminiSavedNotice = geminiSavedNotice,
        showKeysSection = showKeysSection,
        onToggleKeysSection = { showKeysSection = !showKeysSection },
        onSaveKeys = {
            GitHubJulesClient.saveToken(context, tokenInput)
            GeminiVoiceClient.saveApiKey(context, geminiKeyInput)
            tokenSavedNotice = tokenInput.isNotBlank()
            geminiSavedNotice = geminiKeyInput.isNotBlank()
            if (tokenSavedNotice && geminiSavedNotice) showKeysSection = false
            SomaMobileState.setJulesStatus("Keys saved locally!")
        }
    )
}

@Composable
fun SomaCompanionScaffold(
    selectedTab: CompanionTab,
    onSelectTab: (CompanionTab) -> Unit,
    connectedWatch: String,
    lastWatchMessage: String,
    agentStatus: String,
    otaStatus: String,
    otaProgress: Float?,
    latestRelease: GitHubReleaseInfo?,
    lastBio: SyncedBiometricsSummary?,
    dbStats: HealthDbStats,
    sleepNights: List<SleepNightDetail>,
    recoveryAgg: RecoveryAggregate,
    recentWorkouts: List<WorkoutRecord>,
    dailyHrvTrend: List<DailyHrvPoint>,
    watchLogs: List<WatchLogEntry>,
    gestureConfig: MobileGestureConfig = MobileGestureConfig(),
    gestureEvents: List<MobileGestureEvent> = emptyList(),
    onUpdateGestureConfig: (MobileGestureConfig) -> Unit = {},
    onRefreshGestures: () -> Unit = {},
    hcStatus: String,
    isSyncingHc: Boolean = false,
    localApiUrl: String?,
    isBusy: Boolean,
    maxHrInput: String = "190",
    onMaxHrChange: (String) -> Unit = {},
    z2GoalInput: String = "150",
    onZ2GoalChange: (String) -> Unit = {},
    vigGoalInput: String = "75",
    onVigGoalChange: (String) -> Unit = {},
    noiseDbInput: String = "85",
    onNoiseDbChange: (String) -> Unit = {},
    onSaveGoals: () -> Unit = {},
    onSyncHealthConnect: () -> Unit = {},
    onTrimSleepNight: (Long, Long, Long?, Long?) -> Unit = { _, _, _, _ -> },
    onOpenHealthConnectSettings: () -> Unit = {},
    onRefreshWatch: () -> Unit = {},
    onPingWatch: () -> Unit = {},
    danceAudioDebug: Boolean = false,
    onToggleDanceAudioDebug: (Boolean) -> Unit = {},
    mapPackInfo: OfflineMapPackInfo? = null,
    mapStyle: String = "voyager",
    onMapStyleChange: (String) -> Unit = {},
    mapSyncStatus: String = "",
    isSyncingMap: Boolean = false,
    onDownloadMap: () -> Unit = {},
    promptDraft: String = "",
    onPromptDraftChange: (String) -> Unit = {},
    onVoicePrompt: () -> Unit = {},
    onSendIssue: () -> Unit = {},
    onCheckOta: () -> Unit = {},
    onPushWatchOta: (String, String) -> Unit = { _, _ -> },
    onInstallPhoneOta: (String, String) -> Unit = { _, _ -> },
    onToggleLocalApi: (Boolean) -> Unit = {},
    onShareExport: () -> Unit = {},
    tokenInput: String = "",
    onTokenChange: (String) -> Unit = {},
    tokenSavedNotice: Boolean = true,
    geminiKeyInput: String = "",
    onGeminiKeyChange: (String) -> Unit = {},
    geminiSavedNotice: Boolean = true,
    showKeysSection: Boolean = false,
    onToggleKeysSection: () -> Unit = {},
    onSaveKeys: () -> Unit = {}
) {
    val isWatchConnected = !connectedWatch.startsWith("Not connected") &&
        !connectedWatch.startsWith("Searching") &&
        !connectedWatch.startsWith("Data Layer error")

    Scaffold(
        containerColor = CompanionColors.Bg,
        bottomBar = {
            Column(modifier = Modifier.background(CompanionColors.NavBar)) {
                HorizontalDivider(color = CompanionColors.CardBorder, thickness = 1.dp)
                NavigationBar(
                    containerColor = CompanionColors.NavBar,
                    tonalElevation = 0.dp,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    CompanionTab.entries.forEach { tab ->
                        val active = selectedTab == tab
                        NavigationBarItem(
                            selected = active,
                            onClick = { onSelectTab(tab) },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.label,
                                    modifier = Modifier.size(22.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = tab.label,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                                )
                            },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = CompanionColors.Cyan,
                                selectedTextColor = CompanionColors.Cyan,
                                unselectedIconColor = CompanionColors.TextMuted,
                                unselectedTextColor = CompanionColors.TextMuted,
                                indicatorColor = CompanionColors.Cyan.copy(alpha = 0.14f)
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(CompanionColors.Bg)
                .statusBarsPadding()
                .padding(bottom = innerPadding.calculateBottomPadding())
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sleek Brand Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "SOMA",
                            color = CompanionColors.TextPrimary,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 2.sp
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = CompanionColors.CardInner,
                            border = BorderStroke(1.dp, CompanionColors.CardBorder)
                        ) {
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                color = CompanionColors.TextMuted,
                                fontSize = 10.sp,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = when (selectedTab) {
                            CompanionTab.TODAY -> "Daily Readiness & Longevity"
                            CompanionTab.SLEEP -> "Sleep & Overnight HRV Lab"
                            CompanionTab.CARDIO -> "Cardio Zones & Recovery Kinetics"
                            CompanionTab.STUDIO -> "Watch Studio & Cloud Dev"
                        },
                        color = CompanionColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }

                // Live Watch Pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isWatchConnected) CompanionColors.Emerald.copy(alpha = 0.12f) else CompanionColors.CardBg,
                    border = BorderStroke(
                        1.dp,
                        if (isWatchConnected) CompanionColors.Emerald.copy(alpha = 0.4f) else CompanionColors.CardBorder
                    ),
                    modifier = Modifier.clickable { onSelectTab(CompanionTab.STUDIO) }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(if (isWatchConnected) CompanionColors.Emerald else CompanionColors.TextMuted)
                        )
                        Text(
                            text = if (isWatchConnected) "Watch 8" else "Offline",
                            color = if (isWatchConnected) CompanionColors.Emerald else CompanionColors.TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            when (selectedTab) {
                CompanionTab.TODAY -> TodayTabContent(
                    lastBio = lastBio,
                    dbStats = dbStats,
                    sleepNights = sleepNights,
                    recoveryAgg = recoveryAgg,
                    latestRelease = latestRelease,
                    onOpenCardio = { onSelectTab(CompanionTab.CARDIO) },
                    onOpenSleep = { onSelectTab(CompanionTab.SLEEP) },
                    onOpenStudio = { onSelectTab(CompanionTab.STUDIO) },
                    onSyncHealthConnect = {
                        onSelectTab(CompanionTab.SLEEP)
                        onSyncHealthConnect()
                    }
                )

                CompanionTab.SLEEP -> SleepTabContent(
                    sleepNights = sleepNights,
                    dailyHrvTrend = dailyHrvTrend,
                    hcStatus = hcStatus,
                    isSyncingHc = isSyncingHc,
                    onSyncHealthConnect = onSyncHealthConnect,
                    onTrimSleepNight = onTrimSleepNight,
                    onOpenHealthConnectSettings = onOpenHealthConnectSettings
                )

                CompanionTab.CARDIO -> CardioTabContent(
                    lastBio = lastBio,
                    recoveryAgg = recoveryAgg,
                    recentWorkouts = recentWorkouts,
                    maxHrInput = maxHrInput,
                    onMaxHrChange = onMaxHrChange,
                    z2GoalInput = z2GoalInput,
                    onZ2GoalChange = onZ2GoalChange,
                    vigGoalInput = vigGoalInput,
                    onVigGoalChange = onVigGoalChange,
                    noiseDbInput = noiseDbInput,
                    onNoiseDbChange = onNoiseDbChange,
                    onSaveGoals = onSaveGoals
                )

                CompanionTab.STUDIO -> StudioTabContent(
                    connectedWatch = connectedWatch,
                    lastWatchMessage = lastWatchMessage,
                    watchLogs = watchLogs,
                    gestureConfig = gestureConfig,
                    gestureEvents = gestureEvents,
                    onUpdateGestureConfig = onUpdateGestureConfig,
                    onRefreshGestures = onRefreshGestures,
                    onRefreshWatch = onRefreshWatch,
                    onPingWatch = onPingWatch,
                    danceAudioDebug = danceAudioDebug,
                    onToggleDanceAudioDebug = onToggleDanceAudioDebug,
                    mapPackInfo = mapPackInfo,
                    mapStyle = mapStyle,
                    onMapStyleChange = onMapStyleChange,
                    mapSyncStatus = mapSyncStatus,
                    isSyncingMap = isSyncingMap,
                    onDownloadMap = onDownloadMap,
                    agentStatus = agentStatus,
                    promptDraft = promptDraft,
                    onPromptDraftChange = onPromptDraftChange,
                    onVoicePrompt = onVoicePrompt,
                    onSendIssue = onSendIssue,
                    otaStatus = otaStatus,
                    otaProgress = otaProgress,
                    latestRelease = latestRelease,
                    isBusy = isBusy,
                    onCheckOta = onCheckOta,
                    onPushWatchOta = onPushWatchOta,
                    onInstallPhoneOta = onInstallPhoneOta,
                    localApiUrl = localApiUrl,
                    onToggleLocalApi = onToggleLocalApi,
                    onShareExport = onShareExport,
                    tokenInput = tokenInput,
                    onTokenChange = onTokenChange,
                    tokenSavedNotice = tokenSavedNotice,
                    geminiKeyInput = geminiKeyInput,
                    onGeminiKeyChange = onGeminiKeyChange,
                    geminiSavedNotice = geminiSavedNotice,
                    showKeysSection = showKeysSection,
                    onToggleKeysSection = onToggleKeysSection,
                    onSaveKeys = onSaveKeys
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun TodayTabContent(
    lastBio: SyncedBiometricsSummary?,
    dbStats: HealthDbStats,
    sleepNights: List<SleepNightDetail>,
    recoveryAgg: RecoveryAggregate,
    latestRelease: GitHubReleaseInfo?,
    onOpenCardio: () -> Unit,
    onOpenSleep: () -> Unit,
    onOpenStudio: () -> Unit,
    onSyncHealthConnect: () -> Unit
) {
    val latestNight = sleepNights.firstOrNull()
    val sleepHrv = latestNight?.analysis?.hrvCleanAvgMs ?: latestNight?.avgHrvMs ?: dbStats.avgHrv7d

    // 1. Hero 7-Day Blueprint Load Ring
    BlueprintHeroCard(summary = lastBio, onClick = onOpenCardio)

    // 2. Color-Coded Core Biomarkers Strip
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TierKpiTile(
            title = "Sleep HRV",
            value = sleepHrv?.let { "${it}ms" } ?: "--",
            subtitle = SomaTierColors.hrvLabel(sleepHrv, isSleep = true),
            color = SomaTierColors.forHrv(sleepHrv, isSleep = true),
            modifier = Modifier
                .weight(1f)
                .clickable { onOpenSleep() }
        )
        TierKpiTile(
            title = "7d Avg τ",
            value = recoveryAgg.avgTau7d?.let { "${it}s" } ?: "--",
            subtitle = SomaTierColors.tauLabel(recoveryAgg.avgTau7d),
            color = SomaTierColors.forTau(recoveryAgg.avgTau7d),
            modifier = Modifier
                .weight(1f)
                .clickable { onOpenCardio() }
        )
        TierKpiTile(
            title = "HRR-1",
            value = recoveryAgg.latestHrr1?.let { "-$it" } ?: "--",
            subtitle = SomaTierColors.hrrLabel(recoveryAgg.latestHrr1),
            color = SomaTierColors.forHrr60(recoveryAgg.latestHrr1),
            modifier = Modifier
                .weight(1f)
                .clickable { onOpenCardio() }
        )
    }

    // 3. Latest Sleep Snapshot Card (taps into full Sleep Lab)
    val clockFmt = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val dayFmt = remember { SimpleDateFormat("EEE, MMM dd", Locale.US) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenSleep() },
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.NightsStay,
                        contentDescription = null,
                        tint = CompanionColors.Purple,
                        modifier = Modifier.size(19.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (latestNight != null) "Last Night • ${dayFmt.format(Date(latestNight.endMs))}" else "Overnight Sleep & HRV",
                        color = CompanionColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = "Open Sleep Lab",
                    tint = CompanionColors.TextSecondary
                )
            }

            if (latestNight == null) {
                Text(
                    text = "Tap to sync Health Connect or view Soma Watch's overnight BioActive HR & HRV curves.",
                    color = CompanionColors.TextSecondary,
                    fontSize = 12.sp
                )
            } else {
                val hrs = latestNight.durationMin / 60
                val mins = latestNight.durationMin % 60
                val patColor = SomaTierColors.forTierName(latestNight.analysis.hrPatternTier)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${hrs}h ${mins}m",
                            color = CompanionColors.TextPrimary,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "Min ${latestNight.minHr ?: "--"} • Avg ${latestNight.avgHr ?: "--"} bpm • ${latestNight.source}",
                            color = CompanionColors.TextSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = patColor.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, patColor.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = latestNight.analysis.nadirPctOfNight?.let { "Nadir @ $it%" } ?: "Analyzed",
                            color = patColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                val ep = latestNight.analysis.elevatedEpisodes.firstOrNull()
                if (ep != null) {
                    val sClock = clockFmt.format(Date(latestNight.startMs + ep.startOffsetMin * 60_000L))
                    val eClock = clockFmt.format(Date(latestNight.startMs + ep.endOffsetMin * 60_000L))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = SomaTierColors.Fair.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, SomaTierColors.Fair.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = SomaTierColors.Fair,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "Mid-night HR elevation $sClock–$eClock (+${ep.deltaAboveBaseline} bpm)",
                                color = CompanionColors.TextPrimary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // 4. Compact Quick Actions Row
    val hasUpdate = latestRelease != null && latestRelease.remoteVersionCode > BuildConfig.VERSION_CODE
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Button(
            onClick = onSyncHealthConnect,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = CompanionColors.CardInner,
                contentColor = CompanionColors.TextPrimary
            ),
            border = BorderStroke(1.dp, CompanionColors.CardBorder)
        ) {
            Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = CompanionColors.Purple, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Sync Sleep", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        Button(
            onClick = onOpenStudio,
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (hasUpdate) CompanionColors.Emerald else CompanionColors.CardInner,
                contentColor = if (hasUpdate) Color.Black else CompanionColors.TextPrimary
            ),
            border = if (hasUpdate) null else BorderStroke(1.dp, CompanionColors.CardBorder)
        ) {
            Icon(
                Icons.Rounded.SystemUpdate,
                contentDescription = null,
                tint = if (hasUpdate) Color.Black else CompanionColors.Cyan,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                if (hasUpdate) "Update Ready" else "Watch Studio",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun SleepTabContent(
    sleepNights: List<SleepNightDetail>,
    dailyHrvTrend: List<DailyHrvPoint>,
    hcStatus: String,
    isSyncingHc: Boolean = false,
    onSyncHealthConnect: () -> Unit,
    onTrimSleepNight: (Long, Long, Long?, Long?) -> Unit = { _, _, _, _ -> },
    onOpenHealthConnectSettings: () -> Unit
) {
    OvernightSleepDynamicsCard(nights = sleepNights, onTrimNight = onTrimSleepNight)

    Sleep30DayTrendCard(dailyHrv = dailyHrvTrend, nights = sleepNights)

    // Sync & Watch Overnight Logger Status Card
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, contentDescription = null, tint = CompanionColors.Purple, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Sleep Data Sources",
                    color = CompanionColors.TextPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = hcStatus,
                color = if (hcStatus.startsWith("[")) CompanionColors.Cyan else CompanionColors.TextSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp
            )
            Text(
                text = "Soma Watch logs BioActive optical HR & RMSSD HRV every 15 min overnight (releasing continuous HR so Samsung Health sleep HRV also works).",
                color = CompanionColors.TextMuted,
                fontSize = 11.sp,
                lineHeight = 16.sp
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSyncHealthConnect,
                    enabled = !isSyncingHc,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CompanionColors.Purple,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (isSyncingHc) "Syncing..." else "Sync Sleep (HC + Watch)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Button(
                    onClick = onOpenHealthConnectSettings,
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CompanionColors.SlateButton,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Health Connect Settings", modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun CardioTabContent(
    lastBio: SyncedBiometricsSummary?,
    recoveryAgg: RecoveryAggregate,
    recentWorkouts: List<WorkoutRecord>,
    maxHrInput: String,
    onMaxHrChange: (String) -> Unit,
    z2GoalInput: String,
    onZ2GoalChange: (String) -> Unit,
    vigGoalInput: String,
    onVigGoalChange: (String) -> Unit,
    noiseDbInput: String,
    onNoiseDbChange: (String) -> Unit,
    onSaveGoals: () -> Unit
) {
    var showGoals by remember { mutableStateOf(false) }

    BlueprintHeroCard(summary = lastBio)

    RecoveryKineticsCard(aggregate = recoveryAgg, initialExpanded = false)

    WorkoutHistoryCard(workouts = recentWorkouts)

    // Collapsible Goals & Zones Configuration
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showGoals = !showGoals },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, tint = CompanionColors.Cyan, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Cardio Zones & Noise Goals",
                        color = CompanionColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                Icon(
                    imageVector = if (showGoals) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = "Toggle goals",
                    tint = CompanionColors.TextSecondary
                )
            }

            if (showGoals) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxHrInput,
                        onValueChange = onMaxHrChange,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        label = { Text("Max HR", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = z2GoalInput,
                        onValueChange = onZ2GoalChange,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        label = { Text("Z2 Goal", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = vigGoalInput,
                        onValueChange = onVigGoalChange,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        label = { Text("HIIT", fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = noiseDbInput,
                    onValueChange = onNoiseDbChange,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    label = { Text("Noise Alert Limit (dB, e.g. 85)", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )

                Button(
                    onClick = onSaveGoals,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CompanionColors.Emerald,
                        contentColor = Color.Black
                    )
                ) {
                    Text("Save & Sync to Watch", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun StudioTabContent(
    connectedWatch: String,
    lastWatchMessage: String,
    watchLogs: List<WatchLogEntry>,
    gestureConfig: MobileGestureConfig,
    gestureEvents: List<MobileGestureEvent>,
    onUpdateGestureConfig: (MobileGestureConfig) -> Unit,
    onRefreshGestures: () -> Unit,
    onRefreshWatch: () -> Unit,
    onPingWatch: () -> Unit,
    danceAudioDebug: Boolean,
    onToggleDanceAudioDebug: (Boolean) -> Unit,
    mapPackInfo: OfflineMapPackInfo?,
    mapStyle: String,
    onMapStyleChange: (String) -> Unit,
    mapSyncStatus: String,
    isSyncingMap: Boolean,
    onDownloadMap: () -> Unit,
    agentStatus: String,
    promptDraft: String,
    onPromptDraftChange: (String) -> Unit,
    onVoicePrompt: () -> Unit,
    onSendIssue: () -> Unit,
    otaStatus: String,
    otaProgress: Float?,
    latestRelease: GitHubReleaseInfo?,
    isBusy: Boolean,
    onCheckOta: () -> Unit,
    onPushWatchOta: (String, String) -> Unit,
    onInstallPhoneOta: (String, String) -> Unit,
    localApiUrl: String?,
    onToggleLocalApi: (Boolean) -> Unit,
    onShareExport: () -> Unit,
    tokenInput: String,
    onTokenChange: (String) -> Unit,
    tokenSavedNotice: Boolean,
    geminiKeyInput: String,
    onGeminiKeyChange: (String) -> Unit,
    geminiSavedNotice: Boolean,
    showKeysSection: Boolean,
    onToggleKeysSection: () -> Unit,
    onSaveKeys: () -> Unit
) {
    var showWatchLogs by remember { mutableStateOf(false) }
    val logFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    // 1. Galaxy Watch 8 Link & Diagnostic Event Log
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Watch, contentDescription = null, tint = CompanionColors.Emerald, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Galaxy Watch 8 Link", color = CompanionColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text(connectedWatch, color = CompanionColors.Cyan, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(lastWatchMessage, color = CompanionColors.TextSecondary, fontSize = 12.sp)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRefreshWatch,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.SlateButton, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Refresh", fontSize = 12.sp)
                }
                Button(
                    onClick = onPingWatch,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.Emerald.copy(alpha = 0.2f), contentColor = CompanionColors.Emerald)
                ) {
                    Text("Ping + Vibrate", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Expandable Watch Auto-Cardio / Sleep Event Log
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CompanionColors.CardInner,
                border = BorderStroke(1.dp, CompanionColors.CardBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showWatchLogs = !showWatchLogs }
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Terminal, contentDescription = null, tint = CompanionColors.Cyan, modifier = Modifier.size(15.dp))
                            Text(
                                text = "Watch Auto-Cardio Event Log (${watchLogs.size})",
                                color = CompanionColors.TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Icon(
                            imageVector = if (showWatchLogs) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = CompanionColors.TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (showWatchLogs) {
                        if (watchLogs.isEmpty()) {
                            Text("No watch diagnostic events synced yet.", color = CompanionColors.TextMuted, fontSize = 11.sp)
                        } else {
                            watchLogs.take(12).forEach { entry ->
                                Text(
                                    text = "${logFmt.format(Date(entry.timestamp))} • ${entry.message}",
                                    color = CompanionColors.TextSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            // Optional Dance Audio Debug WAV capture toggle (developer setting)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Dance Audio Debug (3.5s WAV)",
                        color = CompanionColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Save short club mic clips during Dance for BPM tuning",
                        color = CompanionColors.TextMuted,
                        fontSize = 10.sp
                    )
                }
                Switch(checked = danceAudioDebug, onCheckedChange = onToggleDanceAudioDebug)
            }
        }
    }

    // 2. Custom Gesture Studio (6-Axis IMU Vocabulary + Live Debug Feed)
    GestureStudioCard(
        config = gestureConfig,
        recentEvents = gestureEvents,
        onUpdateConfig = onUpdateGestureConfig,
        onRefreshFromWatch = onRefreshGestures
    )

    // 3. Offline Running Map Pack
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Map, contentDescription = null, tint = CompanionColors.Cyan, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Offline Running Map", color = CompanionColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                text = mapPackInfo?.let {
                    "Cached ${it.tileCount} tiles (${it.sizeBytes / 1024} KB) • ${if (it.style == "dark") "Dark OLED" else "Daylight OSM"}"
                } ?: "Download 3.5 km radius tiles around you for phone-free GPS runs.",
                color = CompanionColors.TextSecondary,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StyleChoiceChip(
                    label = "Daylight OSM",
                    selected = mapStyle == "voyager",
                    onClick = { onMapStyleChange("voyager") },
                    modifier = Modifier.weight(1f)
                )
                StyleChoiceChip(
                    label = "Dark OLED",
                    selected = mapStyle == "dark",
                    onClick = { onMapStyleChange("dark") },
                    modifier = Modifier.weight(1f)
                )
            }
            if (mapSyncStatus.isNotBlank()) {
                Text(mapSyncStatus, color = CompanionColors.Cyan, fontSize = 12.sp)
            }
            Button(
                onClick = onDownloadMap,
                enabled = !isSyncingMap,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.Cyan, contentColor = Color.Black)
            ) {
                Text(if (isSyncingMap) "Syncing Map..." else "Download & Send Map to Watch", fontWeight = FontWeight.Bold)
            }
        }
    }

    // 3. Soma Watch Evolution (Voice / Text -> GitHub Issue)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = CompanionColors.Indigo, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Soma Evolution (Voice → Issue)", color = CompanionColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text(agentStatus, color = CompanionColors.Cyan, fontSize = 12.sp)
            OutlinedTextField(
                value = promptDraft,
                onValueChange = onPromptDraftChange,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(13.dp),
                placeholder = { Text("Describe a new feature or metric...", color = CompanionColors.TextMuted) },
                minLines = 2
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onVoicePrompt,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.SlateButton, contentColor = Color.White)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Voice")
                }
                Button(
                    onClick = onSendIssue,
                    enabled = promptDraft.isNotBlank(),
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.Indigo, contentColor = Color.White)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Create GitHub Issue", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }

    // 4. Cloud OTA Updater
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CloudDownload, contentDescription = null, tint = CompanionColors.Cyan, modifier = Modifier.size(19.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Cloud OTA Updater", color = CompanionColors.TextPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            Text(otaStatus, color = CompanionColors.TextSecondary, fontSize = 12.sp)
            if (otaProgress != null) {
                LinearProgressIndicator(
                    progress = { otaProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)),
                    color = CompanionColors.Cyan,
                    trackColor = CompanionColors.CardInner
                )
            }
            Button(
                onClick = onCheckOta,
                enabled = !isBusy,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(13.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.SlateButton, contentColor = Color.White)
            ) {
                Text("Check Cloud Release", fontWeight = FontWeight.SemiBold)
            }
            latestRelease?.let { rel ->
                val isNewer = rel.remoteVersionCode > BuildConfig.VERSION_CODE
                Text("Latest: ${rel.name} (${rel.tagName})", color = CompanionColors.Emerald, fontSize = 12.sp)
                rel.wearApkUrl?.let { url ->
                    Button(
                        onClick = { onPushWatchOta(url, rel.tagName) },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.Emerald, contentColor = Color.Black)
                    ) {
                        Text("Push APK to Galaxy Watch 8", fontWeight = FontWeight.Bold)
                    }
                }
                if (isNewer && rel.mobileApkUrl != null) {
                    Button(
                        onClick = { onInstallPhoneOta(rel.mobileApkUrl, rel.tagName) },
                        enabled = !isBusy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.Cyan, contentColor = Color.Black)
                    ) {
                        Text("Update Phone App (${rel.tagName})", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Text("Phone app is up to date ✓", color = CompanionColors.TextMuted, fontSize = 11.sp)
                }
            }
        }
    }

    // 5. Claude Code Wi-Fi API & Export
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Hub, contentDescription = null, tint = CompanionColors.Cyan, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text("Claude Code Wi-Fi API", color = CompanionColors.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text(localApiUrl ?: "Port 8787 (/api/health, /api/summary.md)", color = CompanionColors.TextSecondary, fontSize = 11.sp)
                    }
                }
                Switch(checked = localApiUrl != null, onCheckedChange = onToggleLocalApi)
            }
            Button(
                onClick = onShareExport,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.SlateButton, contentColor = Color.White)
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export Full Health JSON", fontSize = 13.sp)
            }
        }
    }

    // 6. Collapsible API Keys
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, CompanionColors.CardBorder),
        colors = CardDefaults.cardColors(containerColor = CompanionColors.CardBg)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleKeysSection() },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = if (tokenSavedNotice && geminiSavedNotice) Icons.Rounded.CheckCircle else Icons.Rounded.Key,
                        contentDescription = null,
                        tint = if (tokenSavedNotice && geminiSavedNotice) CompanionColors.Emerald else CompanionColors.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (tokenSavedNotice && geminiSavedNotice) "API Keys Configured ✓" else "Configure API Keys",
                        color = CompanionColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Icon(
                    imageVector = if (showKeysSection) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = CompanionColors.TextSecondary
                )
            }
            if (showKeysSection) {
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = onTokenChange,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    label = { Text(if (tokenSavedNotice) "GitHub Token ✓" else "GitHub Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = geminiKeyInput,
                    onValueChange = onGeminiKeyChange,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    label = { Text(if (geminiSavedNotice) "Gemini API Key ✓" else "Gemini API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
                Button(
                    onClick = onSaveKeys,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionColors.SlateButton, contentColor = Color.White)
                ) {
                    Text("Save Keys")
                }
            }
        }
    }
}

@Composable
private fun StyleChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) CompanionColors.Cyan.copy(alpha = 0.16f) else CompanionColors.CardInner,
        border = BorderStroke(1.dp, if (selected) CompanionColors.Cyan else CompanionColors.CardBorder),
        modifier = modifier.clickable { onClick() }
    ) {
        Box(
            modifier = Modifier.padding(vertical = 9.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = if (selected) CompanionColors.Cyan else CompanionColors.TextSecondary,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            )
        }
    }
}

private suspend fun syncGoalsToWatch(context: Context, maxHr: Int, z2Goal: Int, vigGoal: Int, noiseDb: Int) {
    try {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) {
            SomaMobileState.recordWatchMessage("Watch not found")
            return
        }
        val payload = "$maxHr|$z2Goal|$vigGoal|$noiseDb|true"
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/update_goals", payload.toByteArray(Charsets.UTF_8))
                .await()
        }
        SomaMobileState.recordWatchMessage("Synced: MaxHR $maxHr, Z2 ${z2Goal}m, HIIT ${vigGoal}m, Noise >${noiseDb}dB")
    } catch (e: Exception) {
        SomaMobileState.recordWatchMessage("Error: ${e.localizedMessage}")
    }
}

private suspend fun refreshConnectedWatch(context: Context) {
    try {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) {
            SomaMobileState.setConnectedWatch("Not connected (check Bluetooth)")
        } else {
            SomaMobileState.setConnectedWatch(nodes.joinToString { "${it.displayName} (${it.id})" })
        }
    } catch (e: Exception) {
        SomaMobileState.setConnectedWatch("Data Layer error: ${e.localizedMessage}")
    }
}

private suspend fun requestWatchSleepSync(context: Context) {
    runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/request_sleep_sync", "sync".toByteArray(Charsets.UTF_8))
                .await()
        }
    }
}

private suspend fun pushGestureConfigToWatch(context: Context, cfg: MobileGestureConfig) {
    runCatching {
        val payload = MobileGestureCodec.encodeConfig(cfg).toByteArray(Charsets.UTF_8)
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/gestures_config", payload)
                .await()
        }
        SomaMobileState.recordWatchMessage("Synced ${cfg.gestures.size} custom gesture(s) to Galaxy Watch 8")
    }
}

private suspend fun requestWatchWeeklySync(context: Context) {
    runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/request_weekly_sync", "sync".toByteArray(Charsets.UTF_8))
                .await()
        }
    }
}

private suspend fun requestWatchGestureState(context: Context) {
    runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/gestures_request_state", "req".toByteArray(Charsets.UTF_8))
                .await()
        }
    }
}

private suspend fun pushDanceAudioDebugToggle(context: Context, enabled: Boolean) {
    runCatching {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/dance_debug_toggle", enabled.toString().toByteArray(Charsets.UTF_8))
                .await()
        }
        SomaMobileState.recordWatchMessage("Dance Audio Debug WAV: ${if (enabled) "ON" else "OFF"}")
    }
}

private suspend fun pushPruneSleepRangesToWatch(context: Context, ranges: List<Pair<Long, Long>>) {
    runCatching {
        val arr = org.json.JSONArray()
        ranges.forEach { (from, to) ->
            arr.put(org.json.JSONArray().put(from).put(to))
        }
        val payload = org.json.JSONObject().put("ranges", arr).toString()
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/prune_sleep_samples", payload.toByteArray(Charsets.UTF_8))
                .await()
        }
        SomaMobileState.recordWatchMessage("Trimmed sleep window & synced prune to Watch 8")
    }
}

private suspend fun pingWatch(context: Context) {
    try {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) {
            SomaMobileState.recordWatchMessage("Watch not found")
            return
        }
        val payload = "Ping from phone (v${BuildConfig.VERSION_NAME})"
        nodes.forEach { node ->
            Wearable.getMessageClient(context)
                .sendMessage(node.id, "/soma/ping", payload.toByteArray(Charsets.UTF_8))
                .await()
        }
        SomaMobileState.recordWatchMessage("Ping sent to ${nodes.first().displayName}")
    } catch (e: Exception) {
        SomaMobileState.recordWatchMessage("Ping error: ${e.localizedMessage}")
    }
}
