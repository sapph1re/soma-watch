# Soma Watch (`:wear` + `:mobile`)

**Soma Watch** — персональная открытая платформа биометрии, долголетия и самоэволюции для **Samsung Galaxy Watch 8 (Wear OS 6 / Android 16)** и Android-компаньона.

## Архитектура
- **`applicationId`:** `com.aisling.somawatch` (ОБЯЗАТЕЛЬНО одинаковый в `:wear` и `:mobile` для работы Wearable Data Layer API).
- **`:wear`** — Jetpack Compose for Wear OS (`WearMainActivity.kt`), голосовая диктовка задач прямо с запястья (`/soma/voice_prompt`), приём OTA APK по Bluetooth (`WearDataLayerService.kt` → `WearOtaInstaller.kt`), оффлайн GPS-карта (`OfflineMapScreen.kt`), непрерывный трекер восстановления (`ContinuousHrrTracker.kt`, `RecoveryHistoryScreen.kt`).
- **`:mobile`** — Material 3 компаньон (`MobileMainActivity.kt`), создание GitHub Issues с лейблом `soma-agent` (`GitHubJulesClient.kt`), проверка GitHub Releases и пересылка OTA APK на часы (`GitHubOtaManager.kt`), Health Connect динамика сна HR/HRV и кинетика восстановления (`HealthConnectManager.kt`, `SleepDynamicsAnalyzer.kt`, `BiometricsInsightsCards.kt`), локальный Wi-Fi API для Claude Code (`SomaLocalApiServer.kt`).
- **`.github/workflows/build-ota.yml`** — при каждом пуше в `main` собирает оба релизных APK с инкрементальным `versionCode`, подписывает общим `debug.keystore` (секрет `DEBUG_KEYSTORE_BASE64`) и публикует в GitHub Releases.

## Правила для агентов (Локально, Antigravity Remote & Scheduled Automation)
1. **Не меняй `applicationId`** (`com.aisling.somawatch`) и `pathPrefix="/soma"` в манифестах.
2. **Не удаляй OTA-модуль и голосовой пайплайн** (`WearDataLayerService`, `WearOtaInstaller`, `GitHubOtaManager`, `GitHubJulesClient`, `GeminiVoiceClient`) — это основа самообновления.
3. **Никогда не коммить секреты и токены** (репозиторий публичный).
4. **Цветовая шкала метрик (`SomaTierColors`):**
   - Athletic Top = светло-голубой (`#38BDF8`)
   - Good = зелёный (`#10B981`)
   - Fair = жёлтый (`#F59E0B`)
   - Poor = красный (`#F43F5E`)
5. **ОБЯЗАТЕЛЬНАЯ автоматическая визуальная проверка вёрстки (Visual Reasoning Gate — перед любым UI-коммитом!):**
   - После ЛЮБЫХ изменений UI в `:wear` или `:mobile` запусти headless-рендер Compose-экранов (работает без эмулятора и в облаке, и локально):
     ```bash
     ./gradlew :wear:testDebugUnitTest :mobile:testDebugUnitTest
     ```
   - **ОБЯЗАТЕЛЬНО открой каждый отрендеренный PNG** через `read_file` и проведи визуальный аудит:
     - `wear/build/ui_previews/wear_active_workout.png`
     - `wear/build/ui_previews/wear_hrr_recovery.png`
     - `wear/build/ui_previews/wear_dashboard.png`
     - `wear/build/ui_previews/wear_recovery_history.png`
     - `mobile/build/ui_previews/mobile_recovery_and_sleep.png`
   - Проверь глазами: нет ли обрезания круглым безелем Galaxy Watch 8 (`450×450`), наложения текста, слишком мелких шрифтов, плохого контраста или дисбаланса отступов. Если видишь косяк — поправь вёрстку и перерендери ДО коммита!
   - Если добавляешь новый экран — добавь его рендер в `WearUiPreviewTest.kt` или `MobileUiPreviewTest.kt`.
6. **Проверка релизной сборки (обязательно перед PR/коммитом):**
   ```bash
   ./gradlew :wear:assembleRelease :mobile:assembleRelease
   ```
7. **Локальная верификация на физических устройствах (если ADB доступен):**
   `./scripts/deploy_and_verify.sh` для установки по Wireless ADB и снятия живого скриншота.
