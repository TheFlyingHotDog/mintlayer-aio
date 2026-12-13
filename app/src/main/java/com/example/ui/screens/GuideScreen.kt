package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.components.currentCardSpacing
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentPrimary
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.PurpleAccent
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import com.example.ui.viewmodel.MintlayerSurveillanceViewModel
import kotlinx.coroutines.launch

enum class GuideCategory(
    val displayName: String,
    val badgeLabel: String,
    val colorHex: Long
) {
    WALLET("Wallet", "WALLET", 0xFF00E676),
    TRADE("Trade", "TRADE", 0xFF00E5FF),
    STAKE("Stake", "STAKE", 0xFFFFD54F),
    EXPLORER("Explorer", "EXPLORER", 0xFFD500F9),
    SAFETY("Safety", "SAFETY BASICS", 0xFFFF7043)
}

data class GuideEntry(
    val id: String,
    val title: String,
    val subtitle: String,
    val category: GuideCategory,
    val overview: String,
    val stepsTitle: String,
    val steps: List<String>,
    val keyNote: String,
    val targetNavIndex: Int? = null,
    val targetSubTabIndex: Int? = null,
    val jumpButtonLabel: String? = null
)

private val USER_GUIDE_ENTRIES: List<GuideEntry> = listOf(
    // =========================================================================
    // 1. WALLET TAB
    // =========================================================================
    GuideEntry(
        id = "guide_wallet_setup",
        title = "Create or Restore Your Wallet",
        subtitle = "Wallet Tab • One Recovery Phrase for Mintlayer & Bitcoin",
        category = GuideCategory.WALLET,
        overview = "This app is a standalone, self-custody tool for managing Mintlayer (ML) and Bitcoin (BTC) directly from your device. Your recovery phrase is encrypted locally in your phone's secure keystore and never leaves your device.",
        stepsTitle = "HOW TO GET STARTED",
        steps = listOf(
            "Create a New Wallet: Tap Create on the Wallet tab to generate a fresh 12-word recovery phrase, write every word down offline in order, and complete the backup check.",
            "Restore an Existing Wallet: Tap Import Seed and enter your 12-word or 24-word recovery phrase to restore both your Mintlayer (mtc1...) and Bitcoin (bc1q... and 3...) balances.",
            "Manage Security: Tap the Key button at the top of your wallet card anytime to view your recovery phrase (protected by biometric unlock) or remove the local wallet from this device."
        ),
        keyNote = "Your recovery phrase controls your funds. Anyone with those words can spend your Mintlayer and Bitcoin balances.",
        targetNavIndex = 0,
        targetSubTabIndex = 0,
        jumpButtonLabel = "OPEN WALLET"
    ),
    GuideEntry(
        id = "guide_wallet_privacy_widget",
        title = "Hide Balances, Biometric App Lock & Home-Screen Widget",
        subtitle = "Wallet Header & Android Home Screen • Everyday Privacy & Live Pulse",
        category = GuideCategory.WALLET,
        overview = "Keep your balances private when checking Mintlayer AIO in public, lock the app with fingerprint/PIN on resume, and pin a live ML & BTC ticker widget right to your Android home screen.",
        stepsTitle = "PRIVACY & WIDGET CONTROLS",
        steps = listOf(
            "Hide Balances (Eye Icon): Tap the eye icon in the top-right of your Wallet card to mask ML, BTC, and USD totals as ••••• until you tap it again.",
            "Biometric / PIN App Lock (Fingerprint Icon): Tap the fingerprint icon in the Wallet header to lock Mintlayer AIO automatically whenever you leave or reopen the app.",
            "Add Home-Screen Widget: Long-press any empty spot on your Android home screen → Widgets → Mintlayer AIO → drag Mintlayer AIO Live Pulse onto your screen for live ML/USD, 24h %, BTC ↔ ML rate, and paired ML-PoolOps node status."
        ),
        keyNote = "App Lock uses Android's built-in BiometricPrompt (fingerprint, face, or device PIN)—no separate password to forget.",
        targetNavIndex = 0,
        targetSubTabIndex = 0,
        jumpButtonLabel = "OPEN WALLET"
    ),
    GuideEntry(
        id = "guide_wallet_send_receive",
        title = "Send & Receive Mintlayer (ML) and Bitcoin (BTC)",
        subtitle = "Wallet Tab • mtc1..., bc1q... Default & 3... Compatibility",
        category = GuideCategory.WALLET,
        overview = "Manage both Mintlayer and Bitcoin side by side on the Wallet tab. Receiving addresses can be copied with one tap or shared as a QR code, and every outgoing transfer shows a clear review summary before you sign.",
        stepsTitle = "ADDRESSES, FEES & TRANSFERS",
        steps = listOf(
            "Mintlayer (ML & Tokens): Tap Receive ML to copy or show your mtc1... address. Tap Send ML, choose ML or a token, enter the recipient mtc1... address and amount, review the network fee, and approve with biometrics.",
            "Bitcoin (BTC): Receive defaults to Native SegWit (bc1q...) for lower network fees, with an optional toggle to display your Nested SegWit (3...) address for compatibility with wallets that use 3... accounts.",
            "Bitcoin Fee Presets: When sending BTC, pick Slow, Medium, or Fast in sat/vB, or enter a custom fee rate. You can send to bc1q..., 3..., 1..., or bc1p... Bitcoin addresses."
        ),
        keyNote = "Always keep a small amount of spendable ML or BTC available to cover network fees for transfers, staking, or order actions.",
        targetNavIndex = 0,
        targetSubTabIndex = 0,
        jumpButtonLabel = "OPEN WALLET"
    ),
    GuideEntry(
        id = "guide_wallet_activity",
        title = "Activity Feed & Transaction Status",
        subtitle = "Wallet Tab • Pending vs. Confirmed Details",
        category = GuideCategory.WALLET,
        overview = "Your Activity list merges Mintlayer and Bitcoin transactions across all of your wallet addresses in chronological order so you can track every payment, stake, swap, and bridge transfer in one place.",
        stepsTitle = "READING YOUR ACTIVITY",
        steps = listOf(
            "Live Status Badges: Newly broadcast transactions appear immediately as Pending (Mempool) and automatically update to Confirmed once included in a block.",
            "Quick Filters: Filter Activity by All, BTC, Sent, Received, Staking, or Trade & Bridge to find specific transfers quickly.",
            "Tap Any Row for Details: Open any transaction to check confirmation count, block height, timestamp, exact network fee, copyable transaction ID, and expandable technical input/output details."
        ),
        keyNote = "Saved Addresses in the Wallet tab also let you bookmark and check public Mintlayer addresses without importing their keys.",
        targetNavIndex = 0,
        targetSubTabIndex = 0,
        jumpButtonLabel = "VIEW ACTIVITY"
    ),

    // =========================================================================
    // 2. TRADE TAB
    // =========================================================================
    GuideEntry(
        id = "guide_trade_orders",
        title = "On-Chain Limit Orders (mordr1)",
        subtitle = "Trade Tab • Create, Fill & Close Orders",
        category = GuideCategory.TRADE,
        overview = "Trade ML and supported tokens directly on-chain using native limit orders (mordr1) without depositing funds into a centralized exchange.",
        stepsTitle = "HOW LIMIT ORDERS WORK",
        steps = listOf(
            "Browse the Order Book: View live resting orders, available liquidity, and exchange rates right in the Trade tab.",
            "Create a Limit Order: Choose what you are offering, what you want to receive, and the amount. Your offered balance moves from Spendable into Locked in Orders until filled or canceled.",
            "Fill or Close Orders: Tap Fill on any open order to swap full or partial amounts at the listed rate. To cancel one of your own open orders, tap Conclude / Cancel & Reclaim to return any unfilled balance to your spendable balance."
        ),
        keyNote = "Orders execute at the exact rate shown on the confirmation screen, plus the small on-chain network fee.",
        targetNavIndex = 1,
        jumpButtonLabel = "OPEN TRADE"
    ),
    GuideEntry(
        id = "guide_trade_swaps",
        title = "Cross-Chain BTC ↔ ML Swaps",
        subtitle = "Trade Tab • Direct Bitcoin & Mintlayer Swaps",
        category = GuideCategory.TRADE,
        overview = "Swap native Bitcoin and Mintlayer directly across both chains using time-locked swap contracts—without wrapping Bitcoin or relying on a custodian.",
        stepsTitle = "HOW A CROSS-CHAIN SWAP WORKS",
        steps = listOf(
            "Start a Swap Leg: Generate a unique swap secret and lock funds on Mintlayer (Start ML Swap Leg) or Bitcoin (Bitcoin Swap Leg).",
            "Safety Timelock Check: Before locking Bitcoin, the app checks that the Bitcoin refund lock window is strictly shorter than the Mintlayer refund window so you always have time to claim or refund safely.",
            "Claim or Refund: Once both legs are funded, claim your coins by revealing the swap secret. If a counterparty does not complete the swap before the lock period expires, use Refund to reclaim your funds."
        ),
        keyNote = "Save your swap secret safely until the swap finishes, and double-check the lock windows before confirming.",
        targetNavIndex = 1,
        targetSubTabIndex = 1,
        jumpButtonLabel = "OPEN SWAPS"
    ),
    GuideEntry(
        id = "guide_trade_bridge",
        title = "Mintlayer ↔ EVM Token Bridge",
        subtitle = "Trade Tab • Moving Supported Tokens Across Networks",
        category = GuideCategory.TRADE,
        overview = "Transfer supported tokens between Mintlayer and Ethereum/EVM networks directly from the Bridge panel in the Trade tab.",
        stepsTitle = "BRIDGING STEP BY STEP",
        steps = listOf(
            "Choose Direction & Asset: Select ML → EVM or EVM → ML, pick a supported asset, and check the current bridge fee and minimum transfer amount.",
            "Review & Sign Confirmation: Enter your destination address carefully. For Mintlayer → EVM transfers, your wallet signs both the deposit transaction and a release confirmation tied to your destination address.",
            "Track Settlement Live: Follow each bridge request through Pending Deposit → Confirming → Completed right inside the Bridge tracker."
        ),
        keyNote = "Bridge transfers must meet the listed minimum amount and account for bridge fees plus network fees.",
        targetNavIndex = 1,
        targetSubTabIndex = 2,
        jumpButtonLabel = "OPEN BRIDGE"
    ),

    // =========================================================================
    // 3. STAKE TAB
    // =========================================================================
    GuideEntry(
        id = "guide_stake_pools",
        title = "Browsing Staking Pools (mpool1)",
        subtitle = "Stake Tab • APY, Margin, Pledge & Pool Health",
        category = GuideCategory.STAKE,
        overview = "Earn staking rewards on your ML by delegating to active Mintlayer staking pools (mpool1) while keeping full control of your withdrawal keys.",
        stepsTitle = "COMPARING STAKING POOLS",
        steps = listOf(
            "Search & Filter Pools: Search by pool name or mpool1 ID, sort by Estimated APY, Margin, or Operator Pledge, and use presets to hide decommissioned or saturated pools.",
            "Key Metrics to Check: Compare Estimated APY, Pool Margin (percentage fee kept by the operator), Cost per Block, Operator Pledge, and Saturation.",
            "Avoid Decommissioned Pools: Decommissioned pools earn 0% rewards. If you hold stake in a decommissioned pool, withdraw and delegate to an active pool to resume earning."
        ),
        keyNote = "Delegating never transfers ownership of your coins to the pool operator—only your wallet can withdraw your stake.",
        targetNavIndex = 2,
        targetSubTabIndex = 0,
        jumpButtonLabel = "BROWSE POOLS"
    ),
    GuideEntry(
        id = "guide_stake_delegations",
        title = "Creating, Funding & Withdrawing Delegations (mdelg1)",
        subtitle = "Stake Tab • Rewards & 7,200-Block (~10-Day) Lock Period",
        category = GuideCategory.STAKE,
        overview = "Manage your complete delegation lifecycle from the Stake tab—creating delegations, adding stake, tracking estimated rewards, and withdrawing back to your wallet.",
        stepsTitle = "DELEGATION LIFECYCLE & LOCK PERIOD",
        steps = listOf(
            "Create Delegation: Tap Create Delegation on any active pool to register a new mdelg1 delegation linked to your wallet address.",
            "Add Stake & Track Rewards: Once created, tap Stake / Top-Up to delegate spendable ML (keeping a small balance for network fees). Active positions show your staked balance and estimated daily, monthly, and yearly rewards.",
            "Withdraw & 7,200-Block Lock Period: Tap Unbond / Withdraw to move staked ML and rewards back to your wallet. Withdrawn or decommissioned staking funds are subject to a 7,200-block lock period (roughly 10 days) before they become spendable.",
            "Track Countdown Badges: Unbonding funds appear under Unbonding • Lock Period with a live countdown of remaining blocks and estimated time until unlock."
        ),
        keyNote = "Plan ahead before unbonding: staking withdrawals stay locked for 7,200 blocks (about 10 days) and unlock automatically once that block height is reached.",
        targetNavIndex = 2,
        targetSubTabIndex = 0,
        jumpButtonLabel = "OPEN STAKE"
    ),
    GuideEntry(
        id = "guide_stake_poolops_pairing",
        title = "Pairing with ML-PoolOps Desktop (Phone ↔ PC)",
        subtitle = "Stake Tab • QR Scan, Wi-Fi 6-Digit Code & Tailscale Remote Monitoring",
        category = GuideCategory.STAKE,
        overview = "If you operate Mintlayer staking pools with ML-PoolOps on your PC, you can pair Mintlayer AIO as a read-only mobile companion to monitor node sync, peers, block production, and instant alerts.",
        stepsTitle = "HOW TO PAIR IN 10 SECONDS",
        steps = listOf(
            "Enable on PC (Zero Restart): Open ML-PoolOps → Wallets & Keys Vault → click Enable Mobile Companion. A dedicated companion port starts immediately while your PC HUD and vault remain strictly localhost-only.",
            "Option 1 — Scan QR Code (Fastest): In Mintlayer AIO, open Stake → tap Pair PoolOps Node → tap Scan QR Code and point at the QR shown on your PC.",
            "Option 2 — Home Wi-Fi 6-Digit Code: Tap the Wi-Fi Code tab in Pair PoolOps Node to auto-find your PC on home Wi-Fi, tap your PC, and enter the single-use 6-digit code displayed on ML-PoolOps.",
            "Away-From-Home Monitoring (Tailscale): Select your Tailscale address chip in ML-PoolOps before scanning the QR so you can check node health and receive alerts over cellular without opening router ports."
        ),
        keyNote = "Strictly read-only by default: your scoped Bearer token is encrypted inside Android Keystore and never transmits wallet seeds or private keys. Standalone users who do not run ML-PoolOps can ignore this card.",
        targetNavIndex = 2,
        targetSubTabIndex = 1,
        jumpButtonLabel = "OPEN POOLOPS MONITOR"
    ),
    GuideEntry(
        id = "guide_stake_operator_vaults",
        title = "Pool Operator Payouts & Cold Decommission Signing",
        subtitle = "Stake Tab • Streamlined Main Wallet Payouts & Biometric Cold Decommission",
        category = GuideCategory.STAKE,
        overview = "Mintlayer AIO pairs with ML-PoolOps using a streamlined 2-tier mobile custody model: harvested staking rewards arrive directly in your Main Wallet with zero extra hop fees, while an isolated Cold Decommission Vault protects your 40,000+ ML pool pledges on your phone.",
        stepsTitle = "HOW POOL OPERATOR VAULTS WORK",
        steps = listOf(
            "Streamlined Pool Payouts (Main Wallet): Open Stake → Pool Operator Vaults and copy your Main Wallet mtc1... address into ML-PoolOps so harvested rewards sweep straight to your spendable wallet.",
            "Isolated Cold Decommission Vault: Create a separate dedicated Cold Decommission Vault on your phone and copy its mtc1... address into ML-PoolOps. Its private keys never leave your phone.",
            "Sign Decommission Requests (QR / Hex): When retiring a pool from ML-PoolOps, tap Sign Decommission Request (HEX / QR), scan the QR code or paste the unsigned PartiallySignedTransaction hex, verify the decoded mpool1... pool ID and destination mtc1... address, approve with biometrics, and broadcast directly on-chain."
        ),
        keyNote = "Cold Decommission permanently retires a staking pool and starts the 7,200-block (~10-day) consensus lock period before the pledge unlocks to your destination address.",
        targetNavIndex = 2,
        targetSubTabIndex = 1,
        jumpButtonLabel = "OPEN POOL OPERATOR"
    ),

    // =========================================================================
    // 4. EXPLORER TAB
    // =========================================================================
    GuideEntry(
        id = "guide_explorer_search",
        title = "Universal Block Explorer Search",
        subtitle = "Explorer Tab • Addresses, Pools, Tokens, Orders, Blocks & Txs",
        category = GuideCategory.EXPLORER,
        overview = "Look up anything on the Mintlayer network without leaving the app—including addresses, staking pools, delegations, tokens, limit orders, blocks, and transactions.",
        stepsTitle = "WHAT YOU CAN SEARCH",
        steps = listOf(
            "Supported Lookups: Paste or type a block height (e.g. 742453), 64-character block hash or transaction ID, mtc1 address, mpool1 staking pool, mdelg1 delegation, mmltk1 token, or mordr1 order ID.",
            "Fast Input Actions: Use the Paste button to insert directly from your clipboard or tap the QR icon to scan an identifier. The format badge confirms validity before you tap Inspect.",
            "Inspect, Copy & Share: Every detail sheet offers one-tap Copy and Share buttons, clickable links to related transactions or pools, and an optional drawer for technical metadata."
        ),
        keyNote = "Tapping any transaction ID opens the same clear Transaction Detail sheet used in your Wallet Activity.",
        targetNavIndex = 3,
        targetSubTabIndex = 0,
        jumpButtonLabel = "OPEN EXPLORER"
    ),
    GuideEntry(
        id = "guide_explorer_pulse",
        title = "Live Chain, Supply Pulse & Mempool Feed",
        subtitle = "Explorer Tab • Recent Blocks, Mempool & Live Activity",
        category = GuideCategory.EXPLORER,
        overview = "Monitor live Mintlayer network health directly from the Explorer tab, including latest block height, circulating vs. staked supply, and pending mempool transactions.",
        stepsTitle = "EXPLORING LIVE NETWORK DATA",
        steps = listOf(
            "Network & Supply Pulse: Check the latest block height, time since the last block, current pending mempool count, and the share of circulating ML currently staked.",
            "Recent Blocks & Live Mempool: Switch between Recent Blocks (tap any block to see its producing pool, fees, and included transactions) and Live Mempool to inspect unconfirmed transactions.",
            "Live Activity View: Toggle to Live Activity at the top of the Explorer tab to watch on-chain DEX trades and swaps stream in real time."
        ),
        keyNote = "Tap the refresh icon in the Explorer header anytime to pull the latest tip block and supply metrics immediately.",
        targetNavIndex = 3,
        targetSubTabIndex = 0,
        jumpButtonLabel = "OPEN EXPLORER"
    ),

    GuideEntry(
        id = "guide_explorer_alerts",
        title = "Custom On-Chain Alerts & Notifications",
        subtitle = "Alerts Bell • Transfers, Staking, Orders & Network Updates",
        category = GuideCategory.EXPLORER,
        overview = "Stay on top of important wallet and network events without constantly refreshing the screen. Open Alerts anytime from the bell icon in the top bar or the Explorer header.",
        stepsTitle = "MANAGING YOUR ALERTS",
        steps = listOf(
            "Create & Toggle Rules: Switch rules on or off, or tap + New Alert to set thresholds for ML/BTC transfers, staking reward updates, 7,200-block lock completions, limit-order fills, swaps, bridge updates, or watched addresses.",
            "Review History & Settings: Switch between My Rules, History, and Settings right at the top of the Alerts screen to filter recent notifications or test phone notifications.",
            "Android Notification Permission: On Android 13+, grant notification permission from the inline prompt inside Alerts so important updates reach your notification tray."
        ),
        keyNote = "You can pause individual rules or mute phone notifications anytime without deleting your saved alert preferences.",
        targetNavIndex = 4,
        jumpButtonLabel = "OPEN ALERTS"
    ),
    GuideEntry(
        id = "guide_explorer_core_releases",
        title = "Core Releases & Protocol Progress",
        subtitle = "Explorer Tab • Live GitHub & Progress and Protocol Deliverables",
        category = GuideCategory.EXPLORER,
        overview = "Track official Mintlayer Core node releases, live GitHub development progress, and protocol deliverables right inside the Explorer tab without leaving the app.",
        stepsTitle = "USING THE CORE RELEASES TAB",
        steps = listOf(
            "Open Explorer → Core Releases: Tap the CORE RELEASES tab at the top of the Explorer screen alongside BLOCK EXPLORER.",
            "Live GitHub & Progress: Check the latest official Mintlayer Core release tag, repository activity, and live engineering progress bars.",
            "Protocol Deliverables: Switch to PROTOCOL DELIVERABLES to filter completed, in-progress, and upcoming Mintlayer protocol milestones."
        ),
        keyNote = "Core Releases tracks live network and protocol updates directly in Explorer so the User Guide stays focused on how to use Mintlayer AIO.",
        targetNavIndex = 3,
        targetSubTabIndex = 2,
        jumpButtonLabel = "OPEN CORE RELEASES"
    ),

    // =========================================================================
    // 5. SAFETY BASICS
    // =========================================================================
    GuideEntry(
        id = "guide_safety_backup",
        title = "Back Up Your Recovery Phrase Offline",
        subtitle = "Safety Basics • Protecting Your Wallet Permanently",
        category = GuideCategory.SAFETY,
        overview = "Because this is a standalone self-custody wallet, you—and only you—control your recovery phrase and funds. No developer, support team, or service can reset or recover a lost phrase.",
        stepsTitle = "ESSENTIAL BACKUP HABITS",
        steps = listOf(
            "Write It Down Offline: Record your 12-word or 24-word recovery phrase on paper or metal and store it in a secure, private location.",
            "Avoid Digital Copies: Never take screenshots, email your phrase, or save it in cloud notes or chat apps.",
            "Never Share Your Phrase: No legitimate app, pool operator, or bridge service will ever ask for your recovery phrase."
        ),
        keyNote = "Treat your recovery phrase like cash or a vault key—store it safely offline before funding your wallet.",
        targetNavIndex = 0,
        targetSubTabIndex = 0,
        jumpButtonLabel = "CHECK WALLET"
    ),
    GuideEntry(
        id = "guide_safety_confirm",
        title = "Verify Details & Use Biometric Protection",
        subtitle = "Safety Basics • Pre-Sign Checks Before Every Action",
        category = GuideCategory.SAFETY,
        overview = "Blockchain transactions are irreversible once confirmed. Before signing any send, stake, withdrawal, limit order, swap, or bridge deposit, take a moment to review every line on the confirmation sheet.",
        stepsTitle = "BEFORE YOU APPROVE",
        steps = listOf(
            "Verify Addresses Carefully: Check the beginning and end of every mtc1..., bc1q..., 3..., or 0x... destination address before confirming.",
            "Check Amounts, Fees & Lock Periods: Confirm the exact send amount, network fee, bridge fee (if bridging), or 7,200-block (~10-day) lock period (if withdrawing stake).",
            "Keep Device Lock Enabled: Enable fingerprint, face unlock, or screen lock on your phone so biometric verification protects every transaction signature and seed reveal."
        ),
        keyNote = "This app is an independent standalone tool and is not officially affiliated with or endorsed by Mintlayer or any other protocol or wallet project.",
        targetNavIndex = null,
        jumpButtonLabel = null
    )
)

private enum class GuideScreenMode(val label: String) {
    GUIDE("GUIDE"),
    ROADMAP("APP PLAN")
}

private enum class AppRoadmapStatus(val badge: String, val colorHex: Long) {
    SHIPPED("AVAILABLE NOW", 0xFF00E676),
    IN_PROGRESS("IN PROGRESS", 0xFF00E5FF),
    PLANNED("UPCOMING", 0xFFFFD54F)
}

private data class AppRoadmapItem(
    val id: String,
    val title: String,
    val summary: String,
    val highlights: List<String>,
    val status: AppRoadmapStatus,
    val targetNavIndex: Int? = null,
    val targetSubTabIndex: Int? = null,
    val actionLabel: String? = null
)

private val APP_ROADMAP_ITEMS: List<AppRoadmapItem> = listOf(
    AppRoadmapItem(
        id = "rm_dual_wallet",
        title = "Self-Custody Mintlayer & Bitcoin Wallet",
        summary = "Manage Mintlayer (ML & tokens) and Bitcoin (BTC) from a single recovery phrase protected by device keystore encryption and biometric unlock.",
        highlights = listOf(
            "Single 12/24-word recovery phrase restores mtc1..., bc1q... (default), and 3... accounts",
            "Send and receive with QR codes, fee presets, and pre-sign confirmation summaries",
            "Unified Activity feed with live Pending → Confirmed tracking and full transaction details"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 0,
        actionLabel = "OPEN WALLET"
    ),
    AppRoadmapItem(
        id = "rm_staking",
        title = "Staking Pool Browser & Delegation Lifecycle",
        summary = "Browse active Mintlayer staking pools, compare rewards and fees, and manage your delegations end to end from the Stake tab.",
        highlights = listOf(
            "Compare pool APY, margin, operator pledge, cost per block, and pool health",
            "Create delegations (mdelg1), add stake, and track estimated daily/monthly rewards",
            "Clear 7,200-block (~10-day) withdrawal lock period warnings and live unlock countdowns"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 2,
        targetSubTabIndex = 1,
        actionLabel = "OPEN POOLOPS"
    ),
    AppRoadmapItem(
        id = "rm_trade_swap_bridge",
        title = "On-Chain Limit Orders, Cross-Chain Swaps & EVM Bridge",
        summary = "Trade directly on-chain without centralized exchange custody, swap BTC ↔ ML directly, and move supported tokens across networks.",
        highlights = listOf(
            "Create, fill, and close native on-chain limit orders (mordr1) with clear spendable vs. order-locked balances",
            "Direct BTC ↔ ML time-locked swaps with built-in refund-window safety checks",
            "Mintlayer ↔ EVM token bridge with live fee checks and step-by-step settlement tracking"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 1,
        actionLabel = "OPEN TRADE"
    ),
    AppRoadmapItem(
        id = "rm_explorer_alerts",
        title = "Built-In Block Explorer, Alerts & 4-Tab Experience",
        summary = "Inspect live blocks, mempool activity, and any Mintlayer identifier inside the app, paired with customizable on-chain alerts.",
        highlights = listOf(
            "Universal search for blocks, transactions, mtc1, mpool1, mdelg1, mmltk1, and mordr1 IDs with paste and QR scan",
            "Customizable alerts for transfers, staking rewards, lock completions, orders, swaps, and watched addresses",
            "Clean 4-tab layout (Wallet, Trade, Stake, Explorer) with modern Android compatibility"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 3,
        actionLabel = "OPEN EXPLORER"
    ),
    AppRoadmapItem(
        id = "rm_bg_alerts",
        title = "Background Alert Sync & Category Controls",
        summary = "Scheduled background checks so your custom transfer, staking, and order alerts arrive reliably even when the app is closed.",
        highlights = listOf(
            "Battery-friendly WorkManager background checks (15 / 30 / 60 min) plus instant Run Check Now",
            "Per-category Sound and Vibration toggles across Wallet, Staking, Trade, and Network alerts"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 4,
        actionLabel = "CONFIGURE ALERTS"
    ),
    AppRoadmapItem(
        id = "rm_multi_account",
        title = "Multi-Account Switching & Saved Address Folders",
        summary = "Organize separate personal, staking, and watch-only addresses with instant multi-account switching.",
        highlights = listOf(
            "Create, import, rename, and switch between multiple secured wallet accounts in 1 tap",
            "Group saved watch-only addresses into Personal, Staking, Watchlist, or custom folders with balance summaries"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 0,
        actionLabel = "OPEN WALLET"
    ),
    AppRoadmapItem(
        id = "rm_csv_export",
        title = "Activity Export (CSV) & Portfolio Summaries",
        summary = "Export clean transaction and staking histories for personal tracking and tax preparation, with instant portfolio summaries right inside the Wallet tab.",
        highlights = listOf(
            "One-tap Share/Save .CSV export and Copy CSV for Mintlayer and Bitcoin transfers, swaps, and staking",
            "Portfolio Summary modal with ML allocation bar, date filters (7D / 30D / 90D / YTD / All), and inflow/outflow/fee breakdowns"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 0,
        actionLabel = "OPEN WALLET"
    ),
    AppRoadmapItem(
        id = "rm_poolops_companion",
        title = "ML-PoolOps Companion Suite (QR & Wi-Fi 6-Digit Pairing)",
        summary = "Optional read-only companion inside the Stake tab for staking pool operators running ML-PoolOps on desktop.",
        highlights = listOf(
            "Instant pairing via built-in QR scanner, Home Wi-Fi auto-discovery + 6-digit single-use code, or Tailscale VPN",
            "Live node health, operated pool metrics, real-time SSE alerts, Watchlist sync, and Cold Decommission deep-link return"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 2,
        targetSubTabIndex = 1,
        actionLabel = "OPEN POOLOPS"
    ),
    AppRoadmapItem(
        id = "rm_release_polish",
        title = "Mintlayer AIO Identity, Token Badges & Release Hardening",
        summary = "Rebranded as Mintlayer AIO (All-In-One) with a custom geometric prism launcher icon, richer native token badges, and hardened release shrinking rules.",
        highlights = listOf(
            "Custom Mintlayer AIO adaptive & themed launcher icon across all Android densities",
            "Enhanced MLS-01 & NFT cards with monogram badges, decimal tags, spendable breakdowns, and tap-to-copy IDs",
            "Fortified ProGuard/R8 keep-rules for UniFFI, JNA, secp256k1, Room, WorkManager, and BiometricPrompt"
        ),
        status = AppRoadmapStatus.SHIPPED,
        targetNavIndex = 0,
        actionLabel = "OPEN WALLET"
    )
)

@Suppress("UNUSED_PARAMETER")
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideScreen(
    modifier: Modifier = Modifier,
    viewModel: MintlayerSurveillanceViewModel? = null,
    floatingMenuXFraction: Float? = null,
    floatingMenuYFraction: Float? = null,
    onFloatingMenuPositionCommitted: ((Float, Float) -> Unit)? = null,
    onOpenRoadmapHub: (() -> Unit)? = null,
    onNavigateToFeature: ((Int, Int?, Int?) -> Unit)? = null
) {
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val spacing = currentCardSpacing()

    var selectedMode by rememberSaveable { mutableStateOf(GuideScreenMode.GUIDE) }
    var selectedCategory by rememberSaveable { mutableStateOf<GuideCategory?>(null) }
    var searchQuery by rememberSaveable { mutableStateOf("") }

    val cleanQuery = searchQuery.trim()
    val displayedEntries = remember(selectedCategory, cleanQuery) {
        USER_GUIDE_ENTRIES.filter { entry ->
            val matchesCategory = selectedCategory == null || entry.category == selectedCategory
            val matchesQuery = cleanQuery.isEmpty() ||
                entry.title.contains(cleanQuery, ignoreCase = true) ||
                entry.subtitle.contains(cleanQuery, ignoreCase = true) ||
                entry.overview.contains(cleanQuery, ignoreCase = true) ||
                entry.keyNote.contains(cleanQuery, ignoreCase = true) ||
                entry.steps.any { it.contains(cleanQuery, ignoreCase = true) }
            matchesCategory && matchesQuery
        }
    }

    val shippedRoadmapItems = remember { APP_ROADMAP_ITEMS.filter { it.status == AppRoadmapStatus.SHIPPED } }
    val upcomingRoadmapItems = remember { APP_ROADMAP_ITEMS.filter { it.status != AppRoadmapStatus.SHIPPED } }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBackground)
            .testTag("guide_glossary_screen")
    ) {
        // Inline 2-Tab Mode Switcher: GUIDE | APP PLAN (Core Releases lives in Explorer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceElevated)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GuideScreenMode.entries.forEach { mode ->
                val active = selectedMode == mode
                val (accent, onAccent) = when (mode) {
                    GuideScreenMode.GUIDE -> NeonCyan to OnAccentPrimary
                    GuideScreenMode.ROADMAP -> MintlayerGreen to OnAccentSecondary
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) accent else SurfaceDark)
                        .border(
                            width = 1.dp,
                            color = if (active) accent else BorderSubtle,
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable {
                            selectedMode = mode
                            coroutineScope.launch { listState.scrollToItem(0) }
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                        .testTag("guide_mode_tab_${mode.name.lowercase()}")
                ) {
                    Text(
                        text = mode.label,
                        color = if (active) onAccent else TextSecondary,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.sp,
                        lineHeight = 14.sp,
                        softWrap = true,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = BorderSubtle.copy(alpha = 0.7f))

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("guide_lazy_list"),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selectedMode == GuideScreenMode.GUIDE) {
                // Header + Inline Search + Wrapped Category Filter Chips
                item(key = "guide_header_card") {
                    Surface(
                        color = SurfaceDark,
                        shape = AppThemeFlushCardShape,
                        border = BorderStroke(1.dp, NeonCyan.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardInternalPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.MenuBook,
                                    contentDescription = null,
                                    tint = NeonCyan,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "MINTLAYER AIO • USER GUIDE",
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 16.sp,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "Standalone All-In-One guide for Wallet, Trade, Stake, Explorer & Safety",
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        softWrap = true
                                    )
                                }
                            }

                            Text(
                                text = "Use the four bottom tabs to manage Mintlayer and Bitcoin balances, place orders or cross-chain swaps and bridge transfers, stake with pools, and explore live blocks and transactions.",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                softWrap = true
                            )

                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                placeholder = {
                                    Text(
                                        text = "Search topics (e.g. lock period, bc1q, alerts, bridge)…",
                                        color = TextMuted,
                                        fontSize = 13.sp
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Default.Search,
                                        contentDescription = null,
                                        tint = NeonCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                trailingIcon = if (searchQuery.isNotEmpty()) {
                                    {
                                        IconButton(
                                            onClick = { searchQuery = "" },
                                            modifier = Modifier.testTag("guide_search_clear_btn")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Clear,
                                                contentDescription = "Clear search",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                } else null,
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontSize = 13.sp
                                ),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = NeonCyan,
                                    unfocusedBorderColor = BorderSubtle,
                                    focusedContainerColor = ObsidianBackground,
                                    unfocusedContainerColor = ObsidianBackground
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("guide_search_input")
                            )

                            // Wrapped Category Filter Chips (zero horizontal scrolling or clipping)
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                GuideFilterPill(
                                    label = "All (${USER_GUIDE_ENTRIES.size})",
                                    selected = selectedCategory == null,
                                    accentColor = NeonCyan,
                                    testTag = "guide_cat_ALL",
                                    onClick = {
                                        selectedCategory = null
                                        coroutineScope.launch { listState.scrollToItem(0) }
                                    }
                                )
                                GuideCategory.entries.forEach { category ->
                                    val count = USER_GUIDE_ENTRIES.count { it.category == category }
                                    GuideFilterPill(
                                        label = "${category.displayName} ($count)",
                                        selected = selectedCategory == category,
                                        accentColor = Color(category.colorHex),
                                        testTag = "guide_cat_${category.name}",
                                        onClick = {
                                            selectedCategory = if (selectedCategory == category) null else category
                                            coroutineScope.launch { listState.scrollToItem(0) }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                if (displayedEntries.isEmpty()) {
                    item(key = "guide_empty_state") {
                        Surface(
                            color = SurfaceDark,
                            shape = AppThemeFlushCardShape,
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "No matching guide topics",
                                    color = TextPrimary,
                                    fontFamily = RobotoMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Try clearing your search or choosing All categories above.",
                                    color = TextSecondary,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                } else {
                    items(displayedEntries, key = { it.id }) { entry ->
                        GuideTopicCard(
                            entry = entry,
                            onJumpToTab = if (entry.targetNavIndex != null && onNavigateToFeature != null) {
                                {
                                    onNavigateToFeature(
                                        entry.targetNavIndex,
                                        entry.targetSubTabIndex,
                                        null
                                    )
                                }
                            } else null
                        )
                    }
                }
            } else {
                // Standalone Retail Roadmap / What's Next View
                item(key = "roadmap_header_card") {
                    Surface(
                        color = SurfaceDark,
                        shape = AppThemeFlushCardShape,
                        border = BorderStroke(1.dp, MintlayerGreen.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                            .testTag("guide_roadmap_header_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(spacing.cardInternalPadding),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Timeline,
                                    contentDescription = null,
                                    tint = MintlayerGreen,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "APP ROADMAP & WHAT'S NEXT",
                                        color = TextPrimary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 16.sp,
                                        softWrap = true
                                    )
                                    Text(
                                        text = "Shipped capabilities and upcoming updates for this app",
                                        color = TextSecondary,
                                        fontSize = 13.sp,
                                        softWrap = true
                                    )
                                }
                            }

                            // 2-Column Stacked Summary Row (zero clipping)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(ObsidianBackground)
                                        .border(1.dp, MintlayerGreen.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = "AVAILABLE NOW",
                                        color = TextSecondary,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "${shippedRoadmapItems.size} Core Suites",
                                        color = MintlayerGreen,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.sp
                                    )
                                }
                                if (upcomingRoadmapItems.isNotEmpty()) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(ObsidianBackground)
                                            .border(1.dp, WhaleGold.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "UPCOMING",
                                            color = TextSecondary,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            text = "${upcomingRoadmapItems.size} Planned Updates",
                                            color = WhaleGold,
                                            fontFamily = RobotoMonoFontFamily,
                                            fontWeight = FontWeight.Black,
                                            fontSize = 15.sp
                                        )
                                    }
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ObsidianBackground)
                                    .border(1.dp, BorderSubtle, RoundedCornerShape(8.dp))
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "Independent standalone app for managing Mintlayer and Bitcoin directly on-chain. Not officially affiliated with or endorsed by Mintlayer or any other protocol or wallet project.",
                                    color = TextSecondary,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp,
                                    softWrap = true
                                )
                            }
                        }
                    }
                }

                item(key = "roadmap_section_shipped_label") {
                    Text(
                        text = "AVAILABLE NOW",
                        color = MintlayerGreen,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }

                items(shippedRoadmapItems, key = { it.id }) { item ->
                    AppRoadmapMilestoneCard(
                        item = item,
                        onOpenTarget = if (item.targetNavIndex != null && onNavigateToFeature != null) {
                            { onNavigateToFeature(item.targetNavIndex, item.targetSubTabIndex, null) }
                        } else null
                    )
                }

                if (upcomingRoadmapItems.isNotEmpty()) {
                    item(key = "roadmap_section_upcoming_label") {
                        Text(
                            text = "IN PROGRESS & UPCOMING",
                            color = WhaleGold,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp)
                        )
                    }

                    items(upcomingRoadmapItems, key = { it.id }) { item ->
                        AppRoadmapMilestoneCard(
                            item = item,
                            onOpenTarget = if (item.targetNavIndex != null && onNavigateToFeature != null) {
                                { onNavigateToFeature(item.targetNavIndex, item.targetSubTabIndex, null) }
                            } else null
                        )
                    }
                }
            }

            item(key = "guide_bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun GuideFilterPill(
    label: String,
    selected: Boolean,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minHeight = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accentColor.copy(alpha = 0.22f) else SurfaceElevated)
            .border(
                width = 1.dp,
                color = if (selected) accentColor else BorderSubtle,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            color = if (selected) accentColor else TextSecondary,
            fontFamily = RobotoMonoFontFamily,
            fontWeight = if (selected) FontWeight.Black else FontWeight.SemiBold,
            fontSize = 12.sp,
            softWrap = true
        )
    }
}

@Composable
private fun GuideTopicCard(
    entry: GuideEntry,
    onJumpToTab: (() -> Unit)?
) {
    val spacing = currentCardSpacing()
    val accent = Color(entry.category.colorHex)
    val icon: ImageVector = when (entry.category) {
        GuideCategory.WALLET -> Icons.Default.AccountBalanceWallet
        GuideCategory.TRADE -> Icons.Default.SwapHoriz
        GuideCategory.STAKE -> Icons.Default.Savings
        GuideCategory.EXPLORER -> Icons.Default.Explore
        GuideCategory.SAFETY -> Icons.Default.Shield
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("guide_card_${entry.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(accent.copy(alpha = 0.5f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Category Badge + Title
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(accent.copy(alpha = 0.16f))
                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = entry.category.badgeLabel,
                            color = accent,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Black,
                            fontSize = 11.sp
                        )
                    }
                }

                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    softWrap = true
                )

                Text(
                    text = entry.subtitle,
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontSize = 12.sp,
                    softWrap = true
                )
            }

            Text(
                text = entry.overview,
                color = TextPrimary.copy(alpha = 0.92f),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                softWrap = true
            )

            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(
                    text = entry.stepsTitle,
                    color = accent,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    softWrap = true
                )
                entry.steps.forEach { bullet ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            color = accent,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                        Text(
                            text = bullet,
                            color = TextSecondary,
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Key Note Callout
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(ObsidianBackground)
                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .padding(10.dp)
            ) {
                Text(
                    text = entry.keyNote,
                    color = TextPrimary,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Medium,
                    softWrap = true
                )
            }

            if (onJumpToTab != null && !entry.jumpButtonLabel.isNullOrBlank()) {
                Button(
                    onClick = onJumpToTab,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = OnAccentPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 46.dp)
                        .testTag("guide_jump_btn_${entry.id}")
                ) {
                    Text(
                        text = entry.jumpButtonLabel,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 13.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AppRoadmapMilestoneCard(
    item: AppRoadmapItem,
    onOpenTarget: (() -> Unit)?
) {
    val spacing = currentCardSpacing()
    val accent = Color(item.status.colorHex)
    val statusIcon = when (item.status) {
        AppRoadmapStatus.SHIPPED -> Icons.Default.CheckCircle
        AppRoadmapStatus.IN_PROGRESS -> Icons.Default.Timeline
        AppRoadmapStatus.PLANNED -> Icons.Default.Schedule
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .appThemeTactileSurface(shape = AppThemeFlushCardShape)
            .testTag("guide_roadmap_card_${item.id}"),
        shape = AppThemeFlushCardShape,
        colors = CardDefaults.cardColors(containerColor = SurfaceDark),
        border = CardDefaults.outlinedCardBorder().copy(
            brush = SolidColor(accent.copy(alpha = 0.5f))
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(spacing.cardInternalPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(accent.copy(alpha = 0.16f))
                    .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = item.status.badge,
                        color = accent,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 11.sp
                    )
                }
            }

            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                softWrap = true
            )

            Text(
                text = item.summary,
                color = TextPrimary.copy(alpha = 0.9f),
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
                softWrap = true
            )

            HorizontalDivider(color = BorderSubtle.copy(alpha = 0.7f))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item.highlights.forEach { point ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            text = "•",
                            color = accent,
                            fontWeight = FontWeight.Black,
                            fontSize = 14.sp
                        )
                        Text(
                            text = point,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            lineHeight = 18.5.sp,
                            softWrap = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (onOpenTarget != null && !item.actionLabel.isNullOrBlank()) {
                Button(
                    onClick = onOpenTarget,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = OnAccentPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 44.dp)
                        .testTag("guide_roadmap_action_${item.id}")
                ) {
                    Text(
                        text = item.actionLabel,
                        fontFamily = RobotoMonoFontFamily,
                        fontWeight = FontWeight.Black,
                        fontSize = 12.5.sp
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
