package com.example.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.OnChainAlertCategory
import com.example.data.local.OnChainAlertRule
import com.example.ui.theme.AppThemeFlushCardShape
import com.example.ui.theme.BorderSubtle
import com.example.ui.theme.FieryRed
import com.example.ui.theme.MintlayerGreen
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.OnAccentWarning
import com.example.ui.theme.OnAccentSecondary
import com.example.ui.theme.RobotoMonoFontFamily
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WhaleGold
import com.example.ui.theme.appThemeTactileSurface
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnChainAlertRulesPanel(
    rules: List<OnChainAlertRule>,
    hasOsPermission: Boolean,
    phoneNotificationsEnabled: Boolean,
    onRequestPermissionOrEnable: () -> Unit,
    onCreateRule: (OnChainAlertRule) -> Unit,
    onUpdateRule: (OnChainAlertRule) -> Unit,
    onToggleRule: (String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = currentCardSpacing()
    var editingRule by remember { mutableStateOf<OnChainAlertRule?>(null) }
    var isCreatingNew by remember { mutableStateOf(false) }
    var showResetDefaultsConfirm by remember { mutableStateOf(false) }
    var pendingDeleteRule by remember { mutableStateOf<OnChainAlertRule?>(null) }

    val enabledCount = remember(rules) { rules.count { it.enabled } }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("onchain_alert_rules_panel"),
        contentPadding = PaddingValues(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "alert_rules_header") {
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
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = WhaleGold,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "WHAT TO NOTIFY ME ABOUT",
                                color = TextPrimary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 15.sp,
                                softWrap = true
                            )
                            Text(
                                text = "$enabledCount of ${rules.size} active • Flip switches on/off, or tap Custom Alert for a specific address or pool",
                                color = TextSecondary,
                                fontSize = 13.sp,
                                softWrap = true
                            )
                        }
                    }

                    if (!hasOsPermission || !phoneNotificationsEnabled) {
                        Surface(
                            color = WhaleGold.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, WhaleGold.copy(alpha = 0.7f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = if (!hasOsPermission) {
                                        "Allow Android notifications so your active on-chain alerts can notify you when the app is in the background."
                                    } else {
                                        "Push notifications are currently paused. Enable notifications to receive phone alerts for your active rules."
                                    },
                                    color = TextPrimary,
                                    fontSize = 13.sp,
                                    softWrap = true
                                )
                                Button(
                                    onClick = onRequestPermissionOrEnable,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = WhaleGold,
                                        contentColor = OnAccentWarning
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 44.dp)
                                        .testTag("alert_rules_enable_notifications_btn")
                                ) {
                                    Text(
                                        text = if (!hasOsPermission) "ALLOW NOTIFICATIONS" else "ENABLE NOTIFICATIONS",
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Black,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = { isCreatingNew = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MintlayerGreen,
                                contentColor = OnAccentSecondary
                            ),
                            modifier = Modifier
                                .weight(1.4f)
                                .defaultMinSize(minHeight = 46.dp)
                                .testTag("alerts_create_rule_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "CUSTOM ALERT",
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Black,
                                fontSize = 12.sp
                            )
                        }
                        OutlinedButton(
                            onClick = { showResetDefaultsConfirm = true },
                            border = BorderStroke(1.dp, BorderSubtle),
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 46.dp)
                                .testTag("alerts_reset_defaults_btn")
                        ) {
                            Text(
                                text = "RESET DEFAULTS",
                                color = TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }
        }

        if (rules.isEmpty()) {
            item(key = "alert_rules_empty") {
                Surface(
                    color = SurfaceDark,
                    shape = AppThemeFlushCardShape,
                    border = BorderStroke(1.dp, BorderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No alert rules configured",
                            color = TextPrimary,
                            fontFamily = RobotoMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Tap New Alert above to watch wallet transfers, staking rewards or unlocks, limit-order fills, bridge transfers, or network activity.",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            softWrap = true
                        )
                    }
                }
            }
        } else {
            items(rules, key = { it.id }) { rule ->
                val accent = Color(rule.category.colorHex)
                Surface(
                    color = SurfaceDark,
                    shape = AppThemeFlushCardShape,
                    border = BorderStroke(
                        1.dp,
                        if (rule.enabled) accent.copy(alpha = 0.65f) else BorderSubtle
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .appThemeTactileSurface(shape = AppThemeFlushCardShape)
                        .testTag("alert_rule_card_${rule.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(accent.copy(alpha = 0.16f))
                                        .border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = "${rule.category.shortBadge} • ${rule.category.displayName}",
                                        color = accent,
                                        fontFamily = RobotoMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp,
                                        softWrap = true
                                    )
                                }
                                Text(
                                    text = rule.title,
                                    color = if (rule.enabled) TextPrimary else TextSecondary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    softWrap = true
                                )
                            }

                            Switch(
                                checked = rule.enabled,
                                onCheckedChange = { onToggleRule(rule.id, it) },
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = OnAccentSecondary,
                                    checkedTrackColor = MintlayerGreen,
                                    uncheckedThumbColor = TextMuted,
                                    uncheckedTrackColor = SurfaceElevated
                                ),
                                modifier = Modifier.testTag("alert_rule_switch_${rule.id}")
                            )
                        }

                        Text(
                            text = rule.category.description,
                            color = TextSecondary,
                            fontSize = 13.sp,
                            softWrap = true
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (rule.targetIdentifier.isNotBlank()) {
                                RuleDetailChip(
                                    label = "Target: ${rule.targetIdentifier.take(20)}${if (rule.targetIdentifier.length > 20) "…" else ""}",
                                    accent = NeonCyan
                                )
                            } else {
                                RuleDetailChip(label = "Scope: All tracked wallet & chain events", accent = TextSecondary)
                            }
                            if (rule.minAmountMl > 0.0) {
                                val minLabel = if (rule.minAmountMl % 1.0 == 0.0) {
                                    String.format(Locale.US, "%,.0f", rule.minAmountMl)
                                } else {
                                    java.math.BigDecimal.valueOf(rule.minAmountMl).stripTrailingZeros().toPlainString()
                                }
                                RuleDetailChip(
                                    label = "Min: $minLabel ML",
                                    accent = WhaleGold
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { editingRule = rule },
                                modifier = Modifier.testTag("alert_rule_edit_${rule.id}")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit rule", tint = NeonCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("EDIT", color = NeonCyan, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            TextButton(
                                onClick = { pendingDeleteRule = rule },
                                modifier = Modifier.testTag("alert_rule_delete_${rule.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete rule", tint = FieryRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("DELETE", color = FieryRed, fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }

        item(key = "alert_rules_bottom_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (isCreatingNew) {
        OnChainAlertRuleEditorDialog(
            initialRule = null,
            onDismiss = { isCreatingNew = false },
            onSave = { created ->
                onCreateRule(created)
                isCreatingNew = false
            }
        )
    }

    if (showResetDefaultsConfirm) {
        SimpleConfirmDialog(
            title = "RESET ALERT RULES?",
            body = "Replace your current custom alert rules with the built-in defaults? Any custom thresholds or target filters you added will be removed.",
            confirmLabel = "Reset Defaults",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "alerts_confirm_reset_defaults_btn",
            onConfirm = {
                showResetDefaultsConfirm = false
                onResetDefaults()
            },
            onDismiss = { showResetDefaultsConfirm = false }
        )
    }

    pendingDeleteRule?.let { target ->
        SimpleConfirmDialog(
            title = "DELETE ALERT RULE?",
            body = "Delete the alert rule \"${target.title}\"? You will stop receiving alerts from this rule.",
            confirmLabel = "Delete Rule",
            accentColor = FieryRed,
            confirmContentColor = TextPrimary,
            confirmTestTag = "alerts_confirm_delete_rule_btn",
            onConfirm = {
                pendingDeleteRule = null
                onDeleteRule(target.id)
            },
            onDismiss = { pendingDeleteRule = null }
        )
    }

    editingRule?.let { existing ->
        OnChainAlertRuleEditorDialog(
            initialRule = existing,
            onDismiss = { editingRule = null },
            onSave = { updated ->
                onUpdateRule(updated)
                editingRule = null
            }
        )
    }
}

@Composable
private fun RuleDetailChip(label: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(ObsidianBackground)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = accent,
            fontFamily = RobotoMonoFontFamily,
            fontSize = 11.sp,
            softWrap = true
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnChainAlertRuleEditorDialog(
    initialRule: OnChainAlertRule?,
    onDismiss: () -> Unit,
    onSave: (OnChainAlertRule) -> Unit
) {
    var selectedCategory by remember(initialRule) {
        mutableStateOf(initialRule?.category ?: OnChainAlertCategory.WALLET_TX)
    }
    var titleInput by remember(initialRule) {
        mutableStateOf(initialRule?.title ?: "")
    }
    var targetInput by remember(initialRule) {
        mutableStateOf(initialRule?.targetIdentifier ?: "")
    }
    var minAmountInput by remember(initialRule) {
        mutableStateOf(
            initialRule?.minAmountMl?.takeIf { it > 0.0 }?.let { minVal ->
                if (minVal % 1.0 == 0.0) minVal.toLong().toString()
                else java.math.BigDecimal.valueOf(minVal).stripTrailingZeros().toPlainString()
            } ?: ""
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        title = {
            Text(
                text = if (initialRule == null) "CREATE ON-CHAIN ALERT" else "EDIT ALERT RULE",
                color = NeonCyan,
                fontFamily = RobotoMonoFontFamily,
                fontWeight = FontWeight.Black,
                fontSize = 15.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "ALERT CATEGORY",
                    color = TextSecondary,
                    fontFamily = RobotoMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OnChainAlertCategory.entries.forEach { cat ->
                        val active = selectedCategory == cat
                        val accent = Color(cat.colorHex)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) accent.copy(alpha = 0.22f) else SurfaceElevated)
                                .border(1.dp, if (active) accent else BorderSubtle, RoundedCornerShape(8.dp))
                                .clickable { selectedCategory = cat }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = cat.displayName,
                                color = if (active) accent else TextSecondary,
                                fontFamily = RobotoMonoFontFamily,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp,
                                softWrap = true
                            )
                        }
                    }
                }

                Text(
                    text = selectedCategory.description,
                    color = TextMuted,
                    fontSize = 12.sp,
                    softWrap = true
                )

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Alert Name", color = TextSecondary, fontSize = 12.sp) },
                    placeholder = { Text(selectedCategory.displayName, color = TextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("alert_editor_title_input")
                )

                OutlinedTextField(
                    value = targetInput,
                    onValueChange = { targetInput = it },
                    label = { Text("Optional Address / Pool / Order ID", color = TextSecondary, fontSize = 12.sp) },
                    placeholder = { Text("mtc1 / bc1q / 3... / mpool1 / mordr1", color = TextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 12.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("alert_editor_target_input")
                )

                OutlinedTextField(
                    value = minAmountInput,
                    onValueChange = { raw -> minAmountInput = raw.filter { it.isDigit() || it == '.' } },
                    label = { Text("Optional Minimum Amount (ML)", color = TextSecondary, fontSize = 12.sp) },
                    placeholder = { Text("0 (all amounts)", color = TextMuted, fontSize = 12.sp) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    textStyle = TextStyle(color = TextPrimary, fontFamily = RobotoMonoFontFamily, fontSize = 13.sp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonCyan,
                        unfocusedBorderColor = BorderSubtle,
                        focusedContainerColor = ObsidianBackground,
                        unfocusedContainerColor = ObsidianBackground
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("alert_editor_min_ml_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val resolvedTitle = titleInput.trim().ifBlank { selectedCategory.displayName }
                    val minMl = minAmountInput.trim().toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
                    val saved = if (initialRule != null) {
                        initialRule.copy(
                            title = resolvedTitle,
                            category = selectedCategory,
                            targetIdentifier = targetInput.trim(),
                            minAmountMl = minMl
                        )
                    } else {
                        OnChainAlertRule(
                            title = resolvedTitle,
                            category = selectedCategory,
                            targetIdentifier = targetInput.trim(),
                            minAmountMl = minMl,
                            enabled = true
                        )
                    }
                    onSave(saved)
                },
                colors = ButtonDefaults.buttonColors(containerColor = MintlayerGreen, contentColor = OnAccentSecondary),
                modifier = Modifier.testTag("alert_editor_save_btn")
            ) {
                Text("SAVE", fontFamily = RobotoMonoFontFamily, fontWeight = FontWeight.Black)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = TextSecondary, fontFamily = RobotoMonoFontFamily)
            }
        }
    )
}
