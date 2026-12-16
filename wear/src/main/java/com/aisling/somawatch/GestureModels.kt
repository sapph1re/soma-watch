package com.aisling.somawatch

enum class GestureAction(val id: String, val label: String) {
    TEST_HAPTIC("test_haptic", "Haptic Test"),
    TOGGLE_DANCE("toggle_dance", "Toggle Dance"),
    START_HRR("start_hrr", "HRR Cooldown"),
    VOICE_IDEA("voice_idea", "Voice Idea"),
    BOOKMARK("bookmark", "Log Bookmark"),
    SPOTIFY_SLOT_1("spotify_1", "Music Slot 1"),
    SPOTIFY_SLOT_2("spotify_2", "Music Slot 2");

    companion object {
        fun fromId(id: String?): GestureAction =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: TEST_HAPTIC
    }
}

enum class GestureBgMode(val id: String, val label: String) {
    OFF("off", "Off"),
    WAKE_WINDOW("wake_window", "Wake 6s"),
    CONTINUOUS("continuous", "Always On");

    companion object {
        fun fromId(id: String?): GestureBgMode =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: WAKE_WINDOW
    }
}

enum class GestureSensitivity(val id: String, val label: String, val thresholdMultiplier: Float) {
    STRICT("strict", "Strict", 0.80f),
    BALANCED("balanced", "Balanced", 1.00f),
    SENSITIVE("sensitive", "Sensitive", 1.24f);

    companion object {
        fun fromId(id: String?): GestureSensitivity =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: BALANCED
    }
}

data class CustomGesture(
    val id: String,
    val name: String,
    val action: GestureAction = GestureAction.TEST_HAPTIC,
    val templates: List<FloatArray> = emptyList(),
    val intraDistance: Float = 0.45f,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val sampleCount: Int get() = templates.size
    val isTrained: Boolean get() = templates.size >= 3
}

data class GestureMatchResult(
    val gestureId: String,
    val gestureName: String,
    val action: GestureAction,
    val distance: Float,
    val threshold: Float,
    val confidencePct: Int,
    val matched: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

data class GestureEngineUiState(
    val gestures: List<CustomGesture> = emptyList(),
    val bgMode: GestureBgMode = GestureBgMode.WAKE_WINDOW,
    val sensitivity: GestureSensitivity = GestureSensitivity.BALANCED,
    val isListening: Boolean = false,
    val isTestModeActive: Boolean = false,
    val recordingGestureId: String? = null,
    val recordingTakeCount: Int = 0,
    val recordingTargetTakes: Int = 5,
    val isCapturingStroke: Boolean = false,
    val liveEnergy: Float = 0f,
    val lastMatch: GestureMatchResult? = null,
    val statusText: String = "Ready"
)
