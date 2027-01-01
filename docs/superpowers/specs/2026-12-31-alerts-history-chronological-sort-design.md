# Alerts History Chronological Sorting, Time-Order Toggle & Plain-English Copy Design

**Date:** 2026-12-31
**App:** Mintlayer AIO (`C:\Mintlayer\mintlayer AIO`)
**Size:** Small cohesive change (Alerts History unified timeline + sort toggle + repository/store ordering + consumer-friendly Alerts Hub copy + tests)

---

## Intent & Why

On the Alerts Hub **HISTORY** tab, users expect the newest alerts at the top of the list, a clear way to switch chronological order (Newest → Oldest vs. Oldest → Newest), and plain, everyday labels that any non-technical person understands immediately. Today, four UX issues get in the way:

1. **Unmerged list order (`AlertsScreen.kt`):** All stored background alerts are always rendered above all live alerts regardless of timestamp. If background rules are paused (leaving older stored background alerts) while live alerts are fresh, old `24d+ ago` cards bury newer alerts at the bottom.
2. **Reversed batch ordering (`MintlayerRepository.kt`):** Newest-first batches of explorer flows and DEX fills are prepended one-by-one into `_alerts`, inverting each batch to oldest-first, and `AlertsScreen` never sorts by timestamp.
3. **Filter count & category mismatch (`AlertsScreen.kt`):** The filter button count (`ALL TYPES (14)`) counts only live alerts rather than the combined History total (`27`), and selecting any type filter drops all background alert cards instead of matching them by category.
4. **Developer-facing shorthand (`AlertsScreen.kt`, `Models.kt`, `BackgroundAlertDeliverySettingsCard.kt`, `OnChainAlertRulesPanel.kt`):** Cryptic labels like `BG • STAKING`, `VOL THRESHOLD`, `P2P TRANSFER`, `SELF-CUSTODY IN`, `RECENT BACKGROUND TRIGGERS`, and `Vib` confuse everyday users.

## Goals, Non-Goals & Anti-Goals

- **Goals**
  - Merge live `SurveillanceAlert` items and `BackgroundAlertRecord` items into one unified chronological `HISTORY` timeline sorted **Newest → Oldest** by default.
  - Add a one-tap inline sort toggle (`↓ Newest` / `↑ Oldest`) in the History filter bar so users can flip chronological order at any time and return to the top of the list.
  - Fix ordering at the source in `MintlayerRepository` (`_alerts`) and `OnChainAlertRuleStore` (`triggeredHistory`) so both stores remain newest-first.
  - Align `HISTORY (N)`, `ALL TYPES (N)`, type filters, and `Saved` filtering across both live and background alerts.
  - Replace all cryptic abbreviations across the Alerts Hub with plain, professional English (clean category-only badges like `STAKING`, `WALLET`, `TRADE`, `NETWORK` in History with zero `BG` or `BACKGROUND` tag clutter, plus `RECEIVED`, `STAKING`, `TRANSFER`, `LARGE VOLUME`, `NEW MARKET`, `RECENT BACKGROUND ALERTS`, `Vibrate`, and aligned `Custom Alert` helper text).
- **Non-Goals**
  - Adding time-window range filters (`24h` / `7d` / `30d`) or persisting the sort toggle across app restarts.
  - Changing the top-bar notification bell badge (`MainScreen.kt`) or background alert evaluation rules.
- **Anti-Goals**
  - Never allow background alerts and live alerts to split into separate unmerged sections again.
  - Never display raw developer acronyms like `BG` or `Vib` in user-facing Alerts Hub cards or settings.
  - Never auto-scroll to index 0 when a new live alert arrives while the user is browsing in `↑ Oldest` mode.
  - Never clip or crowd the compact History filter bar on narrow mobile screens (`~360dp`).

## Constraints

- Preserve all existing Compose `testTag`s (`alerts_history_filter_selector`, `alerts_history_filter_drawer`, `filter_alert_type_*`, `filter_saved_alerts_btn`, `alerts_history_filter_reset_btn`, `alerts_list`) and native-onchain CEX exclusion (`isNativeOnChainAlertVisible`).
- Compile-check with `.\gradlew.bat compileDebugKotlin --console=plain`, pass the full unit/Robolectric suite (`.\gradlew.bat testDebugUnitTest --console=plain`), pass `lintDebug` with 0 errors, and verify signed R8 release APKs (`.\gradlew.bat assembleRelease --console=plain`).

## Approaches Considered

1. **Unified timeline + inline `↓ Newest` / `↑ Oldest` toggle chip + plain-English Alerts Hub polish *(Selected)*:** Merge live + background records chronologically (default Newest → Oldest), fix source ordering in repository & store, align category/`Saved` filtering + counts, put a one-tap sort chip directly in the filter bar next to `Saved`, and replace cryptic `BG` / developer labels with clean consumer copy.
2. **Sort toggle inside collapsible filter drawer:** Keeps the top row to 2 controls, but hides the active sort order and adds an extra tap to switch.
3. **Inline sort chip + time-window chips (`24h` / `7d` / `30d`) in drawer:** Extra scope not requested; can be added cleanly later if needed.

## Design Details

### 1. Source Ordering (`MintlayerRepository.kt`, `OnChainAlertRuleStore.kt`)
- **`MintlayerRepository`**: Route all `_alerts` updates through a single internal/private helper `appendAlertSorted(alert: SurveillanceAlert)` that merges/deduplicates by `id`, sorts descending by `timestamp` (newest first, with newer arrival winning ties), and retains `.take(100)`.
- **`OnChainAlertRuleStore`**: Sort `BackgroundAlertRecord` lists by `timestampMs` descending in both `appendTriggeredHistory` (before `.take(MAX_HISTORY_RECORDS)`) and `loadTriggeredHistory` (normalizing any previously persisted out-of-order records).

### 2. Unified History Timeline & Filtering (`AlertsScreen.kt`)
- Introduce pure, testable types and builder:
  - `internal enum class AlertHistorySortOrder { NEWEST_FIRST, OLDEST_FIRST }`
  - `internal sealed interface AlertHistoryEntry { val id: String; val timestampMs: Long }` (`Live(alert)` with `timestampMs = alert.timestamp`, `Background(record)` with `id = "bg_${record.id}"` and `timestampMs = record.timestampMs`).
  - `internal fun matchesBackgroundAlertFilter(record: BackgroundAlertRecord, selectedTxTypeFilter: AlertTransactionType?, filterSavedOnly: Boolean, trackedAddressesLower: Set<String>): Boolean`
  - `internal fun buildAlertHistoryEntries(...)`: filters both live alerts (via `isNativeOnChainAlertVisible`, type, saved) and background records, merges them into one list, and sorts deterministically by `timestampMs` descending (`NEWEST_FIRST`) or ascending (`OLDEST_FIRST`) with `id` tie-breaker.
- **Category & Saved mapping for background records:**
  - `STAKING_REWARDS` ↔ `STAKING_OR_DELEGATION`
  - `ORDER_SWAP_BRIDGE` ↔ `BUYING_COINS`, `SELLING_COINS`, `HTLC_ATOMIC_SWAP`
  - `WALLET_TX` ↔ `WALLET_TO_WALLET_TRANSFER`, `WITHDRAWING_FROM_EXCHANGE`
  - `NETWORK_EXPLORER` (when `targetIdentifier.isNotBlank()`) ↔ `WALLET_TO_WALLET_TRANSFER`
  - When `filterSavedOnly` is enabled, include background records whose `targetIdentifier` matches any tracked Address Book address (case-insensitive).

### 3. History Filter Bar, Sort Control & Scroll Behavior (`AlertsScreen.kt`)
- Single-row filter bar:
  ```text
  [ ALL TYPES (27) ▼ ]  [ ↓ Newest ]  [ Saved ]
  ```
- Selector uses `maxLines = 1` with `TextOverflow.Ellipsis` and displays `ALL TYPES (${historyEntries.size})` or `${activeType.shortTag} (${historyEntries.size})`; drawer's `ALL (N)` chip shows total unfiltered count (`nativeAlerts.size + recentBgAlertHistory.size`).
- Sort chip (`testTag("alerts_history_sort_toggle_btn")`): displays `↓ Newest` (default) or `↑ Oldest` (highlighted in `NeonCyan` when flipped to `OLDEST_FIRST`). Tapping flips `sortOrder`, collapses the filter drawer if open, and scrolls the list to index `0`.
- Auto-scroll on newly arriving alerts runs only when `sortOrder == NEWEST_FIRST` and `isAutoScrollEnabled == true`.

### 4. Plain-English, Consumer-Friendly Alerts Hub Copy
- **`AlertsScreen.kt` (Alert History Card)**: Replace `"BG • ${rec.category.shortBadge}"` with only the clean category accent pill `${rec.category.shortBadge}` (`STAKING`, `WALLET`, `TRADE`, `NETWORK`) — no `BG` or `BACKGROUND` tag in History — tagged `bg_alert_card_${rec.id}`.
- **`Models.kt` (`AlertTransactionType.shortTag`)**:
  - `WITHDRAWING_FROM_EXCHANGE`: `"RECEIVED"` (was `"SELF-CUSTODY IN"`)
  - `STAKING_OR_DELEGATION`: `"STAKING"` (was `"DELEGATION / POOL"`)
  - `WALLET_TO_WALLET_TRANSFER`: `"TRANSFER"` (was `"P2P TRANSFER"`)
  - `VOLUME_THRESHOLD_EXCEEDED`: `"LARGE VOLUME"` (was `"VOL THRESHOLD"`)
  - `NEW_EXCHANGE_LISTING`: `"NEW MARKET"` (was `"NEW DEX PAIR"`)
- **`BackgroundAlertDeliverySettingsCard.kt`**:
  - `"RECENT BACKGROUND TRIGGERS (N)"` → `"RECENT BACKGROUND ALERTS (N)"`
  - `"Vib"` → `"Vibrate"`
- **`OnChainAlertRulesPanel.kt`**:
  - Empty-state hint `"Tap New Alert above..."` → `"Tap Custom Alert above..."` (matches the `"CUSTOM ALERT"` button).

## Left to the Builder

- Exact chip spacing and `TextOverflow.Ellipsis` tuning for narrow mobile screens.
- Comprehensive TDD tests covering repository batch ordering, store history ordering, unified `buildAlertHistoryEntries` merging/sorting/filtering, Compose UI History ordering & `↓ Newest`/`↑ Oldest` toggling, and plain-English label verification (no `"BG •"`, `"BACKGROUND"`, or `"Vib"` regressions in History/Settings).
- Version bump (`v2.2.11` / `v2.2.12`), README update, full audit, signed release build verification, and GitHub commit/tag/push/release upload.
