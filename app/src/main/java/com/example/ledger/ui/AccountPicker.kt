package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Wallet
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ledger.data.AccountEntity

/** 账户 id 对应的展示名（0 或未找到 -> 未指定账户） */
fun accountLabel(accounts: List<AccountEntity>, id: Long): String {
    if (id == 0L) return "未指定账户"
    val a = accounts.firstOrNull { it.id == id } ?: return "未指定账户"
    return "${a.displayIcon} ${a.name}"
}

/** 账户 id 对应的图标（0 -> 钱包图标） */
fun accountIcon(accounts: List<AccountEntity>, id: Long): String =
    accounts.firstOrNull { it.id == id }?.displayIcon ?: "👛"

/** 明细行里的账户短标签（0 或未找到返回空串，不显示） */
fun accountShortLabel(accounts: List<AccountEntity>, id: Long): String {
    if (id == 0L) return ""
    val a = accounts.firstOrNull { it.id == id } ?: return ""
    return "${a.displayIcon}${a.name}"
}

/**
 * 通用「收支账户」选择行：记账页 / 识别草稿 / 账单详情 / 周期规则共用。
 * 选择 0 表示未指定（历史账单与不关联账户的账单）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSelectorRow(
    selectedId: Long,
    accounts: List<AccountEntity>,
    onSelect: (Long) -> Unit,
    onManage: (() -> Unit)? = null
) {
    var showDialog by remember { mutableStateOf(false) }

    Row(
        Modifier.fillMaxWidth().clickable { showDialog = true }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Filled.Wallet, null, Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Text("收支账户", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        Text(accountLabel(accounts, selectedId),
            style = MaterialTheme.typography.bodyMedium,
            color = if (selectedId == 0L) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(4.dp))
        Icon(Icons.Filled.ChevronRight, null, Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.outline)
    }

    if (showDialog) {
        AccountPickerDialog(
            selectedId = selectedId,
            accounts = accounts,
            onSelect = { onSelect(it); showDialog = false },
            onManage = onManage?.let { { showDialog = false; it() } },
            onDismiss = { showDialog = false }
        )
    }
}

/** 独立账户选择弹窗：详情页、搜索筛选、周期规则等直接从行点击唤起 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountPickerDialog(
    selectedId: Long,
    accounts: List<AccountEntity>,
    onSelect: (Long) -> Unit,
    onManage: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val visible = accounts.filter { !it.hidden } +
        accounts.filter { it.hidden && it.id == selectedId }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择收支账户") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                // 未指定账户单独一行，与真实账户区分，避免占掉网格格子
                val unspecifiedSelected = selectedId == 0L
                Row(
                    Modifier.fillMaxWidth()
                        .clip(MaterialTheme.shapes.small)
                        .border(
                            width = if (unspecifiedSelected) 1.5.dp else 0.dp,
                            color = if (unspecifiedSelected) MaterialTheme.colorScheme.primary
                            else Color.Transparent,
                            shape = MaterialTheme.shapes.small
                        )
                        .background(
                            if (unspecifiedSelected) MaterialTheme.colorScheme.primary.copy(0.12f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(0.45f)
                        )
                        .clickable { onSelect(0L) }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "👛 未指定账户",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (unspecifiedSelected) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (visible.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    // 每行 3 个紧凑卡片，一屏展示更多账户
                    visible.chunked(3).forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)
                        ) {
                            row.forEach { acc ->
                                val selected = selectedId == acc.id
                                Box(
                                    Modifier.weight(1f)
                                        .clip(MaterialTheme.shapes.small)
                                        .border(
                                            width = if (selected) 1.5.dp else 0.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary
                                            else Color.Transparent,
                                            shape = MaterialTheme.shapes.small
                                        )
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primary.copy(0.12f)
                                            else MaterialTheme.colorScheme.surfaceVariant.copy(0.45f)
                                        )
                                        .clickable { onSelect(acc.id) }
                                        .padding(horizontal = 4.dp, vertical = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "${acc.displayIcon} ${acc.name}",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        color = if (selected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onManage != null) {
                    TextButton(onClick = onManage) { Text("管理账户") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}
