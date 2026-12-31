# Address Book Pinning & Unified Search Shortcuts Design

**Date:** 2026-12-30
**App:** Mintlayer AIO (`C:\Mintlayer\mintlayer AIO`)
**Size:** Small cohesive change (Room v4 → v5 migration + Address Book & Search UI + tests)

---

## Intent & Why

Users with a large Address Book (for example, 12 operated staking pools + 12 self-delegations imported via ML PoolOps `SYNC WATCHLIST` plus personal wallets) have two related friction points:

1. **No way to keep key addresses at the top:** `TrackedWalletDao.getAllTrackedWallets()` orders strictly by `savedTimestamp DESC`, so newly synced PoolOps entries bury frequently used wallets.
2. **Opaque, uneditable `SAVED SHORTCUTS` in Search:** `MainScreen.kt` populates `LOOK UP ADDRESS OR POOL` shortcuts with `trackedWallets.take(4)`. Whatever 4 entries were inserted most recently (e.g., Pool #11, Pool #12, and their self-delegations) silently take over Search shortcuts, with no UI to add or remove them. Meanwhile, the Search field advertises `"or nickname"` without resolving saved nicknames.

## Goals, Non-Goals & Anti-Goals

- **Goals**
  - Let users pin/unpin any saved Address Book wallet, pool, or delegation with one tap, keeping pinned entries at the top across all Address Book filters (`All`, `Wallets`, `Pools`, and a new auto-shown `Pinned` filter).
  - Unify **Address Book Pins** and **Search Shortcuts** into a single mental model (`PINNED SHORTCUTS` in Search shows only explicitly pinned entries — never unpinned or newly synced PoolOps entries).
  - Let users add and remove Search shortcuts directly inside `LOOK UP ADDRESS OR POOL` (`×` to unpin a chip, `+ Pin` to pick from saved Address Book entries).
  - Make Search's `"or nickname"` promise real: live-filter Address Book entries as the user types (pinned first, with 1-tap inspect and inline pin toggle) and resolve saved nicknames on submit.
  - Persist pin state non-destructively in Room (`tracked_wallets`) and preserve it across app restarts, edits, and PoolOps `SYNC WATCHLIST` / `IMPORT JSON` pulls.
  - Make it immediately obvious in the PoolOps section that syncing/importing the PoolOps watchlist adds operated pools, self-delegations, and PoolOps wallets into the Address Book.
- **Non-Goals**
  - Changing ML PoolOps's `buildWatchlistBundle()` payload or preventing PoolOps from importing self-delegations.
  - Adding drag-and-drop or manual numeric reordering of pinned items.
  - Separating Address Book pins from Search shortcuts into two independent lists.
- **Anti-Goals**
  - Never auto-populate Search shortcuts with unpinned entries when zero entries are pinned.
  - Never lose or overwrite existing pin state when PoolOps re-syncs, a cached balance refreshes, or a wallet's nickname/notes are edited.
  - Never wipe user data on DB upgrade (must use an additive non-destructive Room migration with exported schema).

## Constraints

- Strict Mainnet-only invariant (`trackedWallets` filters out testnet addresses).
- Existing Room migration chain `1 -> 2 -> 3 -> 4` and exported schema tests in `Wave3DataAndWorkerAuditTest.kt` must remain intact and extend cleanly to v5 (`schemas/.../5.json`).
- Mobile narrow-screen ergonomics: card action rows must remain comfortable to tap (adequate touch targets, clean wrapping via `FlowRow`), and expanded lists inside `AlertDialog` must be bounded/scrollable so `Cancel` and `INSPECT` stay visible.
- Must compile cleanly with `.\gradlew.bat compileDebugKotlin --console=plain` and pass unit/Robolectric tests.

## Approaches Considered

1. **Approach 1 — Focused Pin Toggle + Clean Pinned Shortcuts:** Add Room pin columns, pin toggles on cards/dialogs, and pinned-only chips + `+ Pin` picker in Search. Minimal scope, but leaves Search's `"or nickname"` text unresolved.
2. **Approach 2 — Unified Pins + Live Nickname Matching in Search *(Selected)*:** Everything in Approach 1, plus live Address Book filtering & nickname resolution in Search and an auto-appearing `Pinned (N)` filter pill in Address Book. Small incremental effort (~100 lines) for a much better UX on 20+ entry Address Books.
3. **Approach 3 — Manual Pin Ordering (Drag / Up-Down Controls):** Adds custom ordering UI on already dense mobile cards; rejected as unnecessary complexity.

## Design Details

### 1. Persistence & Room Migration (v4 → v5)
- **`TrackedWalletEntity`**: add `val isPinned: Boolean = false` and `val pinnedTimestamp: Long = 0L`.
- **`AppDatabase`**: bump `version = 5`, add defensive `MIGRATION_4_5` (`ALTER TABLE tracked_wallets ADD COLUMN isPinned INTEGER NOT NULL DEFAULT 0` and `pinnedTimestamp INTEGER NOT NULL DEFAULT 0` guarded by `PRAGMA table_info`), register in `ALL_MIGRATIONS`, and commit generated `app/schemas/com.example.data.local.AppDatabase/5.json`.
- **`TrackedWalletDao`**:
  - Update `getAllTrackedWallets()` query to `SELECT * FROM tracked_wallets ORDER BY isPinned DESC, pinnedTimestamp DESC, savedTimestamp DESC`.
  - Add pure SQL `updatePinState(address: String, isPinned: Boolean, pinnedTimestamp: Long)` (`WHERE LOWER(address) = LOWER(:address)`), so toggling pin can never resurrect a deleted row or mutate other columns.

### 2. Repository & ViewModel
- **`MintlayerRepository`**:
  - Add `setWalletPinned(address: String, pinned: Boolean)`: updates `isPinned` and sets `pinnedTimestamp = System.currentTimeMillis()` when pinning (`0L` when unpinning).
  - Update `saveTrackedWallet(..., isPinned: Boolean? = null)` and `updateTrackedWallet(..., isPinned: Boolean? = null)`: when `isPinned == null` (default for PoolOps sync, standalone pool watchdog, primary wallet auto-save), preserve `existing.isPinned` and `existing.pinnedTimestamp` (defaulting to `false`/`0L` for new rows).
- **`MintlayerSurveillanceViewModel`**:
  - Add `setTrackedWalletPinned(address: String, pinned: Boolean)` delegating to repository.
  - Extend `saveTrackedWallet(..., isPinned: Boolean? = null)` to forward optional `isPinned`.
  - Add `resolveAddressBookLookup(rawQuery: String): String` (and use it in `openWalletInLiveTracker` / Search submit): if input is already a valid Mainnet Bech32m address, return it; otherwise check `trackedWallets` for an exact case-insensitive nickname match first, then first substring nickname match (pinned-first order), falling back to raw trimmed input.

### 3. Address Book UI (`WalletExplorerScreen.kt`, `WalletDetailDialog.kt`)
- **`SavedWalletCard`**:
  - Add a compact pushpin toggle button (`Icons.Filled.PushPin` in `WhaleGold` when pinned, `Icons.Outlined.PushPin` in `TextMuted` when unpinned; `testTag("toggle_wallet_pin_${wallet.address}")`) in the card header row alongside `ALERTS ON` and delete.
  - Show a subtle `PINNED` badge next to the type badge (`WALLET` / `STAKING POOL` / `DELEGATION`) and gold-tinted border accent when pinned (unless `isFocused`, which keeps `NeonCyan`).
- **Filter Well**:
  - Render whenever `(poolCount > 0 && walletCount > 0) || pinnedCount > 0`.
  - Include `Pinned ($pinnedCount)` pill (accent `WhaleGold`) whenever `pinnedCount > 0`, and auto-reset filter to `ALL` if the last pinned entry is unpinned while viewing `Pinned`.
- **`AddWalletDialog` & `WalletDetailBottomSheet`**:
  - Add a `"Pin to top & Search shortcuts"` toggle row matching the existing `"Activity Alerts"` switch style (default `false` for new adds; reflects current pin state in `WalletDetailBottomSheet` both in view and edit modes, calling `setTrackedWalletPinned` directly in view mode).

### 4. Search Dialog (`MainScreen.kt` — `WalletAndTxSearchDialog`)
- Pass `trackedWallets`, `onTogglePin: (String, Boolean) -> Unit`, and `onSubmitAddress`.
- **When search input is blank**:
  - Header row: `PINNED SHORTCUTS` on the left, compact `+ Pin` / `Done` toggle pill on the right (when `trackedWallets.isNotEmpty()`).
  - If pinned entries exist: render each pinned entry in a `FlowRow` pill — tapping the pill inspects that address immediately; a trailing `×` icon button on the pill unpins it (`testTag("unpin_search_shortcut_${wallet.address}")`).
  - If no entries are pinned: show quiet helper text (`No pinned shortcuts yet. Tap + Pin or pin any entry in Address Book.`) — never fall back to unpinned PoolOps rows.
  - When `+ Pin` picker is expanded: render a bounded scrollable list (`heightIn(max = 220.dp)`) of saved Address Book entries (pinned first) where tapping any row toggles its pin state live.
- **When search input is non-blank**:
  - Live-filter `trackedWallets` by `nickname`, `address`, or `notes` (case-insensitive, preserving pinned-first order).
  - Show matching entries in a bounded scrollable list (`heightIn(max = 200.dp)`): tapping a row inspects that entry immediately, and each row includes a 1-tap pin/unpin icon button.
  - Submitting (`INSPECT` or keyboard search) resolves nicknames via `resolveAddressBookLookup` so typing `"Pool #12"` or a wallet nickname opens that entry directly.

### 5. PoolOps Sync Clarity (`PoolOpsMonitorSection.kt`, `MintlayerSurveillanceViewModel.kt`)
- Above the PoolOps watchlist strip, add an `ADDRESS BOOK SYNC` label and concise helper line: `"Adds your operated pools, self-delegations, and harvest/cold wallets to your Address Book (unpinned by default)."`
- Rename the pull button from `"SYNC WATCHLIST"` to `"SYNC TO ADDRESS BOOK"` (preserving `testTag("poolops_pull_watchlist_btn")`).
- Clarify the sync toast, `Import JSON` toast, and PoolOps status message to state `"Saved N PoolOps entry(ies) to Address Book"` / `"Imported N entry(ies) into Address Book"`.

## Left to the Builder

- Exact icon sizing, padding, and theme-token styling consistent with `AppThemeCardShape`, `Tactile3dPill`, `appTheme3dGlossPill`, and `WhaleGold`/`NeonCyan` conventions.
- Automated test coverage: Room v1 → v5 migration test (updating `Wave3DataAndWorkerAuditTest`), repository pin preservation across re-sync/edit tests, and Compose UI tests for Address Book pinning/filtering and Search pinned shortcuts + `+ Pin` + live nickname lookup.
