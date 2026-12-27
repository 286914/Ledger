package com.example.ledger.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.example.ledger.data.AccountEntity
import com.example.ledger.data.AccountType
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

/** 资产金额格式化（不带货币符号，由调用方决定是否加 ¥） */
fun fmtAsset(v: Double): String = "%,.2f".format(Locale.CHINA, v)

/** 可编辑输入框使用的金额格式：不带千分位逗号，避免 toDoubleOrNull 解析失败 */
private fun fmtAssetInput(v: Double): String = "%.2f".format(Locale.CHINA, v)

private fun parseAssetInput(s: String): Double = s.replace(",", "").trim().toDoubleOrNull() ?: 0.0

private val ACCOUNT_COLORS = listOf(
    "#42A5F5", "#66BB6A", "#FFA726", "#EC407A", "#AB47BC", "#29B6F6", "#8D6E63", "#9E9E9E"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssetScreen(vm: AppViewModel, nav: NavHostController) {
    val ctx = LocalContext.current
    val summary by vm.assetSummary.collectAsState()
    val balances by vm.accountBalances.collectAsState()
    val effectiveDefaultId by vm.effectiveDefaultAccountIdFlow.collectAsState()
    val transfers by vm.transfers.collectAsState()
    val adjustments by vm.balanceAdjustments.collectAsState()

    var editingAccount by remember { mutableStateOf<AccountEntity?>(null) }
    var showNewAccount by remember { mutableStateOf(false) }
    var showTransfer by remember { mutableStateOf(false) }
    var adjustTarget by remember { mutableStateOf<AccountBalance?>(null) }
    var showRecords by remember { mutableStateOf(false) }

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                title = { Text("资产") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ---------- 总览卡片 ----------
            Surface(
                Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Column(Modifier.fillMaxWidth().padding(18.dp)) {
                    Text("净资产", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        "¥${fmtAsset(summary.netWorth)}",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            Text("总资产", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("¥${fmtAsset(summary.totalAssets)}", fontWeight = FontWeight.SemiBold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("总负债", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("¥${fmtAsset(summary.totalLiabilities)}", fontWeight = FontWeight.SemiBold,
                                color = if (summary.totalLiabilities > 0) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline.copy(0.2f))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(
                            onClick = { showTransfer = true },
                            Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Filled.SwapHoriz, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("转账")
                        }
                        OutlinedButton(
                            onClick = { showNewAccount = true },
                            Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp)
                        ) {
                            Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("新增账户")
                        }
                    }
                }
            }

            // ---------- 资产 / 负债占比 ----------
            if (summary.assetByType.isNotEmpty() || summary.liabilityByType.isNotEmpty()) {
                Surface(
                    Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.surface,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp)) {
                        if (summary.assetByType.isNotEmpty()) {
                            Text("资产分布", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            AssetProportionBar(summary.assetByType, summary.totalAssets)
                            Spacer(Modifier.height(10.dp))
                            summary.assetByType.forEach { (type, amount) ->
                                ProportionRow(type, amount, summary.totalAssets)
                            }
                        }
                        if (summary.liabilityByType.isNotEmpty()) {
                            if (summary.assetByType.isNotEmpty()) {
                                Spacer(Modifier.height(14.dp))
                                HorizontalDivider(thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(0.2f))
                                Spacer(Modifier.height(14.dp))
                            }
                            Text("负债分布", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            AssetProportionBar(summary.liabilityByType, summary.totalLiabilities)
                            Spacer(Modifier.height(10.dp))
                            summary.liabilityByType.forEach { (type, amount) ->
                                ProportionRow(type, amount, summary.totalLiabilities)
                            }
                        }
                    }
                }
            }

            // ---------- 账户列表 ----------
            val visible = balances.filter { !it.account.hidden }
            val hidden = balances.filter { it.account.hidden }
            val assetAccounts = visible.filter { it.account.kind == 0 }
            val liabilityAccounts = visible.filter { it.account.kind == 1 }

            fun toggleDefault(item: AccountBalance) {
                if (item.account.hidden) {
                    toast("请先显示该账户再设为默认")
                    return
                }
                val next = if (effectiveDefaultId == item.account.id) 0L else item.account.id
                vm.setDefaultAccountId(next)
                toast(if (next == 0L) "已取消默认账户，记账将使用未指定账户" else "默认账户已改为「${item.account.name}」，记账同步生效")
            }

            if (assetAccounts.isNotEmpty()) {
                AssetSectionTitle("资产账户")
                AccountCardList(assetAccounts, effectiveDefaultId,
                    onOpen = { editingAccount = it.account },
                    onAdjust = { adjustTarget = it },
                    onSetDefault = { toggleDefault(it) })
            }
            if (liabilityAccounts.isNotEmpty()) {
                AssetSectionTitle("负债账户")
                AccountCardList(liabilityAccounts, effectiveDefaultId,
                    onOpen = { editingAccount = it.account },
                    onAdjust = { adjustTarget = it },
                    onSetDefault = { toggleDefault(it) })
            }
            if (hidden.isNotEmpty()) {
                AssetSectionTitle("已隐藏账户")
                AccountCardList(hidden, effectiveDefaultId,
                    onOpen = { editingAccount = it.account },
                    onAdjust = { adjustTarget = it },
                    onSetDefault = { toggleDefault(it) })
            }

            // ---------- 流水记录 ----------
            Surface(
                Modifier.fillMaxWidth().clickable { showRecords = true },
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium
            ) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.History, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Text("转账与余额调整记录", Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Text("${transfers.size + adjustments.size} 条", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }

    if (showNewAccount) {
        AccountEditorDialog(
            account = null,
            isDefault = false,
            canMoveUp = false, canMoveDown = false,
            onDismiss = { showNewAccount = false },
            onSave = { a, setDefault ->
                vm.saveAccount(a) { id ->
                    if (setDefault) vm.setDefaultAccountId(id)
                    toast("账户已保存")
                }
                showNewAccount = false
            }
        )
    }
    editingAccount?.let { acc ->
        AccountEditorDialog(
            account = acc,
            isDefault = effectiveDefaultId == acc.id,
            canMoveUp = true, canMoveDown = true,
            onDismiss = { editingAccount = null },
            onSave = { a, setDefault ->
                vm.saveAccount(a) {
                    if (setDefault) vm.setDefaultAccountId(a.id)
                    else if (effectiveDefaultId == a.id) vm.setDefaultAccountId(0L)
                    toast("账户已保存")
                }
                editingAccount = null
            },
            onToggleHidden = {
                vm.setAccountHidden(acc, !acc.hidden)
                editingAccount = null
            },
            onMove = { up ->
                vm.moveAccount(acc, up)
                editingAccount = null
            },
            onDelete = {
                vm.deleteAccount(acc) { ok, msg -> toast(msg); if (ok) editingAccount = null }
            },
            onAdjust = {
                editingAccount = null
                adjustTarget = balances.firstOrNull { it.account.id == acc.id }
            }
        )
    }
    if (showTransfer) {
        TransferDialog(
            balances = balances,
            onDismiss = { showTransfer = false },
            onConfirm = { from, to, amount, ts, note ->
                vm.addTransfer(from, to, amount, ts, note) { ok, msg -> toast(msg); if (ok) showTransfer = false }
            }
        )
    }
    adjustTarget?.let { target ->
        BalanceAdjustDialog(
            target = target,
            onDismiss = { adjustTarget = null },
            onConfirm = { value, note ->
                vm.adjustBalance(target.account.id, value, note) { ok, msg ->
                    toast(msg); if (ok) adjustTarget = null
                }
            }
        )
    }
    if (showRecords) {
        AssetHistoryDialog(
            balances = balances,
            transfers = transfers,
            adjustments = adjustments,
            onDeleteTransfer = { vm.deleteTransfer(it); toast("已删除转账，账户余额已回退") },
            onDismiss = { showRecords = false }
        )
    }
}

@Composable
private fun AssetSectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
}

@Composable
private fun AccountCardList(
    list: List<AccountBalance>,
    defaultAccountId: Long,
    onOpen: (AccountBalance) -> Unit,
    onAdjust: (AccountBalance) -> Unit,
    onSetDefault: (AccountBalance) -> Unit
) {
    Surface(
        Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium
    ) {
        Column {
            list.forEachIndexed { idx, item ->
                if (idx > 0) HorizontalDivider(Modifier.padding(horizontal = 14.dp),
                    thickness = 0.5.dp, color = MaterialTheme.colorScheme.outline.copy(0.15f))
                Row(
                    Modifier.fillMaxWidth().clickable { onOpen(item) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape)
                            .background(parseColor(item.account.displayColor).copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(item.account.displayIcon, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.account.name, fontWeight = FontWeight.SemiBold)
                            if (defaultAccountId == item.account.id && !item.account.hidden) {
                                Text("默认", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Text(
                            if (item.account.kind == 1) "负债 · ${AccountType.label(item.account.type)}"
                            else AccountType.label(item.account.type),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        val shown = if (kotlin.math.abs(item.displayBalance) < 0.005) 0.0
                                    else item.displayBalance
                        Text(
                            (if (item.account.kind == 1 && shown >= 0) "欠款 ¥" else "¥") +
                                fmtAsset(shown),
                            fontWeight = FontWeight.Bold,
                            color = if (item.account.kind == 1) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurface
                        )
                        if (!item.account.hidden) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text(if (defaultAccountId == item.account.id) "取消默认" else "设为默认",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { onSetDefault(item) })
                                Text("调整余额", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable { onAdjust(item) })
                            }
                        } else {
                            Text("调整余额", style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable { onAdjust(item) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssetProportionBar(items: List<Pair<Int, Double>>, total: Double) {
    if (total <= 0.0) return
    Row(
        Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        items.forEach { (type, amount) ->
            val weight = (amount / total).toFloat().coerceIn(0f, 1f)
            Box(
                Modifier.weight(weight).fillMaxHeight()
                    .background(parseColor(AccountType.colorHex(type)))
            )
        }
    }
}

@Composable
private fun ProportionRow(type: Int, amount: Double, total: Double) {
    val pct = if (total > 0) amount / total * 100 else 0.0
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape)
            .background(parseColor(AccountType.colorHex(type))))
        Spacer(Modifier.width(8.dp))
        Text("${AccountType.label(type)}", Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall)
        Text("¥${fmtAsset(amount)}  ${"%.1f".format(Locale.CHINA, pct)}%",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountEditorDialog(
    account: AccountEntity?,
    isDefault: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onDismiss: () -> Unit,
    onSave: (AccountEntity, Boolean) -> Unit,
    onToggleHidden: (() -> Unit)? = null,
    onMove: ((Boolean) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    onAdjust: (() -> Unit)? = null
) {
    var name by remember { mutableStateOf(account?.name ?: "") }
    var type by remember { mutableIntStateOf(account?.type ?: AccountType.CASH) }
    var kind by remember { mutableIntStateOf(account?.kind ?: 0) }
    var kindManuallySet by remember { mutableStateOf(false) }
    var initial by remember { mutableStateOf(account?.initialBalance?.let {
        if (it == 0.0) "" else fmtAssetInput(it)
    } ?: "") }
    var icon by remember { mutableStateOf(account?.icon ?: "") }
    var color by remember { mutableStateOf(account?.colorHex ?: "") }
    var setDefault by remember { mutableStateOf(isDefault) }
    var confirmDelete by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (account == null) "新增账户" else "编辑账户") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("账户名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("账户类型", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                AccountType.ALL.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                        row.forEach { t ->
                            val selected = t == type
                            Box(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary.copy(0.16f)
                                        else MaterialTheme.colorScheme.surfaceVariant.copy(0.5f)
                                    )
                                    .clickable {
                                        type = t
                                        // 类型只给默认建议；手动选过账户性质后不再覆盖
                                        if (!kindManuallySet) kind = AccountType.kindOf(t)
                                    }
                                    .padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("${AccountType.icon(t)} ${AccountType.label(t)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1, softWrap = false,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("账户性质", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 1).forEach { k ->
                        val selected = kind == k
                        Box(
                            Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(0.16f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(0.5f)
                                )
                                .clickable { kindManuallySet = true; kind = k }
                                .padding(vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(if (k == 0) "💰 资产账户（余额）" else "🧾 需还款（负债）",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1, softWrap = false,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (kind == 1) "需还款账户的欠款计入总负债；向该账户转入资金即视为还款。"
                    else "资产账户的余额计入总资产，支出会减少余额。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = initial,
                    onValueChange = { initial = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text(if (kind == 1) "初始欠款（元）" else "初始余额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text("图标与颜色（可选）", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = icon, onValueChange = { icon = it },
                        placeholder = { Text(AccountType.icon(type)) },
                        singleLine = true, modifier = Modifier.weight(1f)
                    )
                    ACCOUNT_COLORS.take(5).forEach { hex ->
                        Box(
                            Modifier.size(26.dp).clip(CircleShape)
                                .background(parseColor(hex))
                                .clickable { color = if (color == hex) "" else hex }
                                .padding(3.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (color == hex) Icon(Icons.Filled.Check, null,
                                Modifier.size(16.dp), tint = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = setDefault && account?.hidden != true,
                        enabled = account?.hidden != true,
                        onCheckedChange = { setDefault = it })
                    Text("设为默认收支账户")
                }
                if (account != null) {
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(thickness = 0.5.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onAdjust != null) TextButton(onClick = onAdjust) { Text("调整余额") }
                        if (onMove != null) {
                            IconButton(onClick = { onMove(true) }, enabled = canMoveUp) {
                                Icon(Icons.Filled.ArrowUpward, "上移")
                            }
                            IconButton(onClick = { onMove(false) }, enabled = canMoveDown) {
                                Icon(Icons.Filled.ArrowDownward, "下移")
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (onToggleHidden != null) TextButton(onClick = onToggleHidden) {
                            Text(if (account.hidden) "显示账户" else "隐藏账户")
                        }
                        if (onDelete != null) TextButton(
                            onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) { Text(if (confirmDelete) "确认删除？" else "删除账户") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanName = name.trim()
                if (cleanName.isBlank()) return@TextButton
                val amt = parseAssetInput(initial)
                onSave(
                    (account ?: AccountEntity(0, cleanName)).copy(
                        name = cleanName, type = type, kind = kind,
                        initialBalance = amt, icon = icon.trim(), colorHex = color
                    ),
                    setDefault
                )
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransferDialog(
    balances: List<AccountBalance>,
    onDismiss: () -> Unit,
    onConfirm: (Long, Long, Double, Long, String) -> Unit
) {
    val active = balances.filter { !it.account.hidden }
    var fromId by remember { mutableLongStateOf(active.firstOrNull()?.account?.id ?: 0L) }
    var toId by remember { mutableLongStateOf(active.getOrNull(1)?.account?.id ?: 0L) }
    var amount by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var ts by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showPicker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("账户间转账") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("转出账户", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                AccountChoiceChips(active, fromId) { fromId = it }
                Spacer(Modifier.height(10.dp))
                Text("转入账户", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                AccountChoiceChips(active, toId) { toId = it }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = amount, onValueChange = { amount = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("转账金额（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("备注（可选）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { showPicker = true }) {
                    Icon(Icons.Filled.CalendarMonth, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("时间：" + LocalDateTime.ofInstant(
                        java.time.Instant.ofEpochMilli(ts), ZoneId.systemDefault()
                    ).toString().replace('T', ' ').substring(0, 16))
                }
                Text("转账不计入收支统计，只调整两个账户余额。支付宝/微信提现到银行卡请用此功能；如有提现手续费，另记一笔手续费支出。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (active.any { it.account.kind == 1 }) {
                    Spacer(Modifier.height(4.dp))
                    Text("需还款账户：转入即还款（欠款减少），转出即新增欠款。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val amt = amount.toDoubleOrNull() ?: 0.0
                onConfirm(fromId, toId, amt, ts, note)
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
    if (showPicker) {
        BillDateTimePickerDialog(ts, onConfirm = { ts = it; showPicker = false },
            onDismiss = { showPicker = false })
    }
}

@Composable
private fun AccountChoiceChips(list: List<AccountBalance>, selected: Long, onSelect: (Long) -> Unit) {
    if (list.isEmpty()) {
        Text("请先新增账户", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        list.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { item ->
                    val isSel = item.account.id == selected
                    Row(
                        Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                            .background(
                                if (isSel) MaterialTheme.colorScheme.primary.copy(0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(0.5f)
                            )
                            .clickable { onSelect(item.account.id) }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.account.displayIcon)
                        Spacer(Modifier.width(4.dp))
                        Text(item.account.name,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            color = if (isSel) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BalanceAdjustDialog(
    target: AccountBalance,
    onDismiss: () -> Unit,
    onConfirm: (Double, String) -> Unit
) {
    val currentDisplay = if (kotlin.math.abs(target.displayBalance) < 0.005) 0.0
                         else target.displayBalance
    var value by remember { mutableStateOf(fmtAssetInput(currentDisplay)) }
    var note by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整余额 · ${target.account.name}") },
        text = {
            Column {
                Text("当前${if (target.account.kind == 1) "欠款" else "余额"}：¥${fmtAsset(currentDisplay)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = value, onValueChange = { value = it.filter { c -> c.isDigit() || c == '.' || c == '-' } },
                    label = { Text("调整后${if (target.account.kind == 1) "欠款" else "余额"}（元）") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true, modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note, onValueChange = { note = it },
                    label = { Text("备注（可选）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Text("调整将生成一条余额调整流水，差额自动计入账户余额。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(parseAssetInput(value), note) }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssetHistoryDialog(
    balances: List<AccountBalance>,
    transfers: List<com.example.ledger.data.TransferEntity>,
    adjustments: List<com.example.ledger.data.BalanceAdjustment>,
    onDeleteTransfer: (com.example.ledger.data.TransferEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val nameOf = { id: Long -> balances.firstOrNull { it.account.id == id }?.account?.name ?: "已删除账户" }
    // 直接持有实体引用，避免同一毫秒内多条记录按时间戳反查时互相覆盖
    val items = (transfers.map { AssetHistoryEntry(it.timestamp, transfer = it) }
            + adjustments.map { AssetHistoryEntry(it.timestamp, adjustment = it) })
        .sortedByDescending { it.ts }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("转账与余额调整记录") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (items.isEmpty()) {
                    Text("暂无记录", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items.forEach { entry ->
                    val t = entry.transfer
                    val a = entry.adjustment
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            if (t != null) {
                                Text("${nameOf(t.fromAccountId)} → ${nameOf(t.toAccountId)}",
                                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text("转账 ¥${fmtAsset(t.amount)}${if (t.note.isBlank()) "" else " · ${t.note}"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else if (a != null) {
                                Text("${nameOf(a.accountId)} 余额调整",
                                    style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                Text("${if (a.delta >= 0) "+" else "-"}${fmtAsset(kotlin.math.abs(a.delta))}" +
                                    "${if (a.note.isBlank()) "" else " · ${a.note}"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (t != null) {
                            IconButton(onClick = { onDeleteTransfer(t) }) {
                                Icon(Icons.Filled.Delete, "删除转账", Modifier.size(18.dp))
                            }
                        }
                    }
                    HorizontalDivider(thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outline.copy(0.15f))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

private data class AssetHistoryEntry(
    val ts: Long,
    val transfer: com.example.ledger.data.TransferEntity? = null,
    val adjustment: com.example.ledger.data.BalanceAdjustment? = null
)
