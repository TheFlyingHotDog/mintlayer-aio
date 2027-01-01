# Alerts History Chronological Sorting & Plain-English Copy Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ensure Alerts History always displays live and background alerts in a single unified newest-to-oldest timeline with a one-tap `↓ Newest` / `↑ Oldest` toggle, consistent filtering/counts, and consumer-friendly plain-English labels (zero `BG` / developer jargon).

**Architecture:** Fix chronological ordering at both data sources (`MintlayerRepository._alerts` and `OnChainAlertRuleStore`), introduce a pure unified timeline builder (`AlertHistorySortOrder`, `AlertHistoryEntry`, `matchesBackgroundAlertFilter`, `buildAlertHistoryEntries`) in `AlertsScreen.kt`, update the History filter bar and card badges to plain-English copy, and validate every behavior with unit and Compose Robolectric tests before releasing `v2.2.11`.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Android WorkManager/SharedPreferences, JUnit 4 + Robolectric + Compose UI Test.

**Spec:** [2026-12-31-alerts-history-chronological-sort-design.md](../specs/2026-12-31-alerts-history-chronological-sort-design.md)

## Global Constraints

- Preserve all existing Compose `testTag`s (`alerts_history_filter_selector`, `alerts_history_filter_drawer`, `filter_alert_type_*`, `filter_saved_alerts_btn`, `alerts_history_filter_reset_btn`, `alerts_list`) and native-onchain CEX exclusion (`isNativeOnChainAlertVisible`).
- Never display cryptic `BG` or `Vib` abbreviations in Alerts Hub UI.
- Never auto-scroll to index 0 on live alert arrival while `sortOrder == AlertHistorySortOrder.OLDEST_FIRST`.
- Compile-check with `.\gradlew.bat compileDebugKotlin --console=plain`, pass full `.\gradlew.bat testDebugUnitTest --console=plain`, pass `.\gradlew.bat lintDebug --console=plain` (0 errors), and verify signed R8 release APKs with `.\gradlew.bat assembleRelease --console=plain`.

## Review Focus

1. **Out-of-order previously persisted `OnChainAlertRuleStore` history:** `loadTriggeredHistory` must normalize legacy unsorted JSON arrays to newest-first so existing installs fix themselves on first open without clearing user data.
2. **Duplicate timestamps across live and background records:** Deterministic tie-breaking (`thenBy { it.id }`) prevents Compose `LazyColumn` jitter or flaky reordering when two items share the same millisecond timestamp.
3. **Zero or missing timestamps (`timestampMs == 0L`):** Records with `0L` timestamp sort at the bottom in `NEWEST_FIRST` and top in `OLDEST_FIRST` without crashing or jumping ahead of real timestamps.
4. **Filter + sort interaction & narrow-screen overflow:** Selecting a long type filter + `Saved` + `↑ Oldest` + `Reset` on narrow screens keeps all chips visible (`TextOverflow.Ellipsis` on selector) and resets scroll to index `0` when toggling sort order.
5. **Background alert saved-wallet case insensitivity:** `Saved` filter must match `BackgroundAlertRecord.targetIdentifier` against tracked addresses case-insensitively and exclude blank-target network pulses when `Saved` is active.

---

### Task 1: Source-Layer Chronological Ordering (`OnChainAlertRuleStore` & `MintlayerRepository`)

**Files:**
- Modify: `app/src/main/java/com/example/data/local/OnChainAlertRuleStore.kt:295-345`
- Modify: `app/src/main/java/com/example/data/repository/MintlayerRepository.kt:800-806,5478-5484,5614-5620,5671-5677,5704-5710,5740-5746`
- Test: `app/src/test/java/com/example/AlertsHistoryChronologicalSortTest.kt` (Create)

**Interfaces:**
- Produces: `OnChainAlertRuleStore.loadTriggeredHistory` & `appendTriggeredHistory` guaranteed descending by `timestampMs`; `MintlayerRepository.emitCustomAlert` & internal alert emitters maintaining `_alerts` sorted descending by `timestamp` (max 100, deduplicated by `id`).

- [ ] **Step 1: Write failing unit tests for store and repository chronological ordering**
  Create `AlertsHistoryChronologicalSortTest.kt` testing:
  - `OnChainAlertRuleStore.appendTriggeredHistory` with out-of-order records and `loadTriggeredHistory` with legacy unsorted SharedPreferences JSON both return strictly newest-first (`timestampMs` descending) and retain the 50 newest records when capped.
  - `MintlayerRepository.emitCustomAlert` invoked in newest-first batch order (simulating explorer batch emission `[ts=3000, ts=2000, ts=1000]`) keeps `repository.alerts.value` strictly newest-first `[3000, 2000, 1000]` instead of inverting to `[1000, 2000, 3000]`, and preserves newer alerts when exceeding 100 entries.

- [ ] **Step 2: Run targeted tests to verify RED**
  Run: `.\gradlew.bat testDebugUnitTest --tests "com.example.AlertsHistoryChronologicalSortTest" --console=plain`
  Expected: FAIL on unsorted store & inverted repository alert order.

- [ ] **Step 3: Implement source-layer chronological sorting**
  - In `OnChainAlertRuleStore.kt`: sort parsed records in `loadTriggeredHistory` by `timestampMs` descending; sort merged records in `appendTriggeredHistory` by `timestampMs` descending before `.take(MAX_HISTORY_RECORDS)`.
  - In `MintlayerRepository.kt`: add private helper `prependAlertSorted(alert: SurveillanceAlert)` performing `(listOf(alert) + current).distinctBy { it.id }.sortedByDescending { it.timestamp }.take(100)` and route all 6 `_alerts.update { ... }` call sites through it.

- [ ] **Step 4: Run targeted tests to verify GREEN**
  Run: `.\gradlew.bat testDebugUnitTest --tests "com.example.AlertsHistoryChronologicalSortTest" --console=plain`
  Expected: PASS.

---

### Task 2: Unified History Timeline, Sort Toggle & Plain-English Alerts Hub Copy

**Files:**
- Modify: `app/src/main/java/com/example/ui/screens/AlertsScreen.kt:155-180,210-240,330-420,505-770`
- Modify: `app/src/main/java/com/example/data/model/Models.kt:1692-1756`
- Modify: `app/src/main/java/com/example/ui/components/BackgroundAlertDeliverySettingsCard.kt:400-445`
- Modify: `app/src/main/java/com/example/ui/components/OnChainAlertRulesPanel.kt:240-255`
- Test: `app/src/test/java/com/example/AlertsHistoryChronologicalSortTest.kt`

**Interfaces:**
- Produces in `com.example.ui.screens`:
  - `internal enum class AlertHistorySortOrder { NEWEST_FIRST, OLDEST_FIRST }`
  - `internal sealed interface AlertHistoryEntry { val id: String; val timestampMs: Long }` with `Live(val alert: SurveillanceAlert)` and `Background(val record: BackgroundAlertRecord)`
  - `internal fun matchesBackgroundAlertFilter(record: BackgroundAlertRecord, selectedTxTypeFilter: AlertTransactionType?, filterSavedOnly: Boolean, trackedAddressesLower: Set<String>): Boolean`
  - `internal fun buildAlertHistoryEntries(nativeAlerts: List<SurveillanceAlert>, bgRecords: List<BackgroundAlertRecord>, selectedTxTypeFilter: AlertTransactionType?, filterSavedOnly: Boolean, trackedAddressesLower: Set<String>, sortOrder: AlertHistorySortOrder): List<AlertHistoryEntry>`

- [ ] **Step 1: Add failing unit & Compose UI tests to `AlertsHistoryChronologicalSortTest.kt`**
  Cover:
  - Unified merging of newer live alerts + older background alerts into newest-first default order and oldest-first reversed order, including equal-timestamp deterministic tie-breaking and `0L` timestamp handling.
  - Background category matching (`STAKING_REWARDS` ↔ `STAKING_OR_DELEGATION`, `ORDER_SWAP_BRIDGE` ↔ `BUYING_COINS`/`SELLING_COINS`/`HTLC_ATOMIC_SWAP`, `WALLET_TX` ↔ `WALLET_TO_WALLET_TRANSFER`/`WITHDRAWING_FROM_EXCHANGE`, `NETWORK_EXPLORER` with target ↔ `WALLET_TO_WALLET_TRANSFER`, blank-target pulse excluded under `Saved`).
  - Case-insensitive `Saved` filtering across tracked addresses.
  - Compose UI test on `AlertsScreen` History tab verifying:
    - Newer live alert renders ABOVE older background alert by default (`↓ Newest` active).
    - `HISTORY (N)` and `ALL TYPES (N)` counts match the merged total.
    - Tapping `alerts_history_sort_toggle_btn` flips label to `↑ Oldest` and reverses card vertical order (`topY` of older background card < `topY` of newer live card).
    - Background cards display plain-English `STAKING` + `BACKGROUND` badges and never display cryptic `BG •`.
    - Plain-English `AlertTransactionType.shortTag`s (`RECEIVED`, `STAKING`, `TRANSFER`, `LARGE VOLUME`, `NEW MARKET`) and Settings card (`RECENT BACKGROUND ALERTS`, `Vibrate`) render without developer shorthand.

- [ ] **Step 2: Run tests to verify RED**
  Run: `.\gradlew.bat testDebugUnitTest --tests "com.example.AlertsHistoryChronologicalSortTest" --console=plain`
  Expected: FAIL (missing symbols / old labels / unmerged ordering).

- [ ] **Step 3: Implement unified timeline, filter bar sort toggle, and plain-English copy**
  - Update `Models.kt` `AlertTransactionType.shortTag` values to plain English.
  - Update `AlertsScreen.kt`:
    - Add `AlertHistorySortOrder`, `AlertHistoryEntry`, `matchesBackgroundAlertFilter`, and `buildAlertHistoryEntries`.
    - Add `var historySortOrder by remember { mutableStateOf(AlertHistorySortOrder.NEWEST_FIRST) }`.
    - Compute unified `historyEntries`, update `HISTORY (${historyEntries.size})`, selector `ALL TYPES (${historyEntries.size})` / `${activeType.shortTag} (${historyEntries.size})` with `TextOverflow.Ellipsis`, and drawer `ALL (${totalUnfilteredHistoryCount})`.
    - Add `AlertFilterChip` sort toggle (`alerts_history_sort_toggle_btn`) showing `↓ Newest` / `↑ Oldest` right beside `Saved`; flipping resets scroll to index `0` and collapses the filter drawer.
    - Guard live-arrival auto-scroll to `historySortOrder == AlertHistorySortOrder.NEWEST_FIRST`.
    - Render single `items(historyEntries, key = { it.id })` dispatching to `AlertCard` or clean plain-English `BackgroundAlertHistoryCard` (`STAKING` + `BACKGROUND` badges, `testTag("bg_alert_card_${rec.id}")`).
  - Update `BackgroundAlertDeliverySettingsCard.kt` (`RECENT BACKGROUND ALERTS`, `Vibrate`) and `OnChainAlertRulesPanel.kt` (`Tap Custom Alert above...`).

- [ ] **Step 4: Run targeted tests to verify GREEN**
  Run: `.\gradlew.bat testDebugUnitTest --tests "com.example.AlertsHistoryChronologicalSortTest" --console=plain`
  Expected: PASS.

---

### Task 3: Full Verification, Audit, Release Prep (`v2.2.11`) & GitHub Upload

**Files:**
- Modify: `app/build.gradle.kts` (`versionCode = 45`, `versionName = "2.2.11"`)
- Modify: `README.md` (update example APK filename to `v2.2.11`)

- [ ] **Step 1: Compile-check and run full test suite + Android Lint**
  Run:
  - `.\gradlew.bat compileDebugKotlin --console=plain`
  - `.\gradlew.bat testDebugUnitTest --console=plain`
  - `.\gradlew.bat lintDebug --console=plain`
  Expected: 0 compile errors, 100% unit/Robolectric tests passing, 0 lint errors.

- [ ] **Step 2: Independent code audit & diff review**
  Inspect full `git diff` against every spec constraint, review focus item, and user-facing copy requirement; fix any issue found and re-run verification.

- [ ] **Step 3: Version bump (`v2.2.11`), signed R8 release APK build & SHA-256 verification**
  Bump `versionCode` to `45`, `versionName` to `"2.2.11"`, update `README.md`, run `.\gradlew.bat assembleRelease --console=plain`, and verify signed `arm64-v8a` and `armeabi-v7a` APKs + SHA-256 checksums.

- [ ] **Step 4: Commit, tag `v2.2.11`, push to GitHub, and publish GitHub Release**
  Commit all changes cleanly, create annotated/lightweight tag `v2.2.11`, push `main` and `v2.2.11` to `origin`, and upload signed APKs + `SHA256SUMS.txt` as GitHub Release `v2.2.11` if `gh` is authenticated.
