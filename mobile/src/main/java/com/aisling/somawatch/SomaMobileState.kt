package com.aisling.somawatch

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GitHubReleaseInfo(
    val tagName: String,
    val name: String,
    val publishedAt: String,
    val remoteVersionCode: Int,
    val wearApkUrl: String?,
    val mobileApkUrl: String?
)

object SomaMobileState {
    private val _connectedWatchName = MutableStateFlow("Searching for Galaxy Watch 8...")
    val connectedWatchName: StateFlow<String> = _connectedWatchName

    private val _lastWatchMessage = MutableStateFlow("No messages yet")
    val lastWatchMessage: StateFlow<String> = _lastWatchMessage

    private val _julesStatus = MutableStateFlow("Ready to create GitHub Issues")
    val julesStatus: StateFlow<String> = _julesStatus

    private val _otaStatus = MutableStateFlow("OTA ready (${BuildConfig.GITHUB_REPO})")
    val otaStatus: StateFlow<String> = _otaStatus

    private val _otaProgress = MutableStateFlow<Float?>(null)
    val otaProgress: StateFlow<Float?> = _otaProgress

    private val _latestRelease = MutableStateFlow<GitHubReleaseInfo?>(null)
    val latestRelease: StateFlow<GitHubReleaseInfo?> = _latestRelease

    private val _lastBioSummary = MutableStateFlow<SyncedBiometricsSummary?>(null)
    val lastBioSummary: StateFlow<SyncedBiometricsSummary?> = _lastBioSummary

    private val _healthDbStats = MutableStateFlow(HealthDbStats())
    val healthDbStats: StateFlow<HealthDbStats> = _healthDbStats

    private val _sleepNights = MutableStateFlow<List<SleepNightDetail>>(emptyList())
    val sleepNights: StateFlow<List<SleepNightDetail>> = _sleepNights

    private val _recoveryAggregate = MutableStateFlow(RecoveryAggregate())
    val recoveryAggregate: StateFlow<RecoveryAggregate> = _recoveryAggregate

    private val _recentWorkouts = MutableStateFlow<List<WorkoutRecord>>(emptyList())
    val recentWorkouts: StateFlow<List<WorkoutRecord>> = _recentWorkouts

    private val _dailyHrvTrend = MutableStateFlow<List<DailyHrvPoint>>(emptyList())
    val dailyHrvTrend: StateFlow<List<DailyHrvPoint>> = _dailyHrvTrend

    private val _watchEventLogs = MutableStateFlow<List<WatchLogEntry>>(emptyList())
    val watchEventLogs: StateFlow<List<WatchLogEntry>> = _watchEventLogs

    private val _gestureConfig = MutableStateFlow(MobileGestureConfig())
    val gestureConfig: StateFlow<MobileGestureConfig> = _gestureConfig

    private val _gestureEvents = MutableStateFlow<List<MobileGestureEvent>>(emptyList())
    val gestureEvents: StateFlow<List<MobileGestureEvent>> = _gestureEvents

    private val _healthConnectStatus = MutableStateFlow("Health Connect ready (Sleep + HRV from Samsung Health)")
    val healthConnectStatus: StateFlow<String> = _healthConnectStatus

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy

    fun setLastBioSummary(summary: SyncedBiometricsSummary?) {
        _lastBioSummary.value = summary
    }

    fun setHealthDbStats(stats: HealthDbStats) {
        _healthDbStats.value = stats
    }

    fun setSleepNights(nights: List<SleepNightDetail>) {
        _sleepNights.value = nights
    }

    fun setRecoveryAggregate(agg: RecoveryAggregate) {
        _recoveryAggregate.value = agg
    }

    fun setRecentWorkouts(workouts: List<WorkoutRecord>) {
        _recentWorkouts.value = workouts
    }

    fun setDailyHrvTrend(points: List<DailyHrvPoint>) {
        _dailyHrvTrend.value = points
    }

    fun setWatchEventLogs(logs: List<WatchLogEntry>) {
        _watchEventLogs.value = logs
    }

    fun setGestureConfig(cfg: MobileGestureConfig) {
        _gestureConfig.value = cfg
    }

    fun recordGestureEvent(ev: MobileGestureEvent) {
        _gestureEvents.value = (listOf(ev) + _gestureEvents.value).take(20)
    }

    fun refreshFromDb(db: SomaHealthDb) {
        _healthDbStats.value = db.loadStats()
        _sleepNights.value = db.loadRecentSleepNights(14)
        _recoveryAggregate.value = db.loadRecoveryAggregate()
        _recentWorkouts.value = db.loadRecentWorkouts(30)
        _dailyHrvTrend.value = db.loadDailyHrvTrend(30)
        _watchEventLogs.value = db.loadRecentWatchLogs(30)
    }

    fun setHealthConnectStatus(status: String) {
        _healthConnectStatus.value = status
    }

    fun setConnectedWatch(name: String) {
        _connectedWatchName.value = name
    }

    fun recordWatchMessage(msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _lastWatchMessage.value = "[$time] $msg"
    }

    fun setJulesStatus(status: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _julesStatus.value = "[$time] $status"
    }

    fun setOtaStatus(status: String) {
        _otaStatus.value = status
    }

    fun setOtaProgress(progress: Float?) {
        _otaProgress.value = progress
    }

    fun setLatestRelease(info: GitHubReleaseInfo?) {
        _latestRelease.value = info
    }

    fun setBusy(busy: Boolean) {
        _isBusy.value = busy
    }
}
