package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.LedgerBook

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookManageScreen(vm: AppViewModel, nav: NavHostController) {
    val books by vm.books.collectAsState()
    val currentId by vm.currentBookId.collectAsState()
    var editing by remember { mutableStateOf<LedgerBook?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<LedgerBook?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text("账本管理") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }, shape = CircleShape) {
                Icon(Icons.Filled.Add, "新增账本")
            }
        }
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("切换账本后，明细、统计与日历只显示该账本的账单。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)

            books.forEach { b ->
                Card(
                    Modifier.fillMaxWidth().clickable { vm.setCurrentBook(b.id) },
                    colors = CardDefaults.cardColors(
                        containerColor = if (b.id == currentId)
                            MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(44.dp).clip(CircleShape)
                                .background(parseColor(b.colorHex)),
                            Alignment.Center
                        ) { Text(b.icon, fontSize = 20.sp) }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(b.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (b.builtIn) "内置账本" else "自定义账本" + if (b.id == currentId) " · 当前使用" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!b.builtIn) {
                            IconButton(onClick = { editing = b }) { Icon(Icons.Filled.Edit, "编辑") }
                            IconButton(onClick = { toDelete = b }) { Icon(Icons.Filled.Delete, "删除") }
                        } else if (b.id == currentId) {
                            Icon(Icons.Filled.CheckCircle, "当前账本", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    if (showAdd) {
        BookDialog(
            title = "新增账本",
            initial = null,
            onDismiss = { showAdd = false },
            onConfirm = { name, icon, color ->
                vm.addBook(LedgerBook(0, name, icon, color, false, books.size)) { newId ->
                    vm.setCurrentBook(newId)
                }
                showAdd = false
            }
        )
    }
    editing?.let { b ->
        BookDialog(
            title = "编辑账本",
            initial = b,
            onDismiss = { editing = null },
            onConfirm = { name, icon, color ->
                vm.updateBook(b.copy(name = name, icon = icon, colorHex = color))
                editing = null
            }
        )
    }
    toDelete?.let { b ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("删除账本「${b.name}」") },
            text = { Text("该账本里的账单会全部迁回「日常账本」，不会丢失账单。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteBook(b) { toDelete = null }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("取消") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookDialog(
    title: String,
    initial: LedgerBook?,
    onDismiss: () -> Unit,
    onConfirm: (String, String, String) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var icon by remember { mutableStateOf(initial?.icon ?: "📒") }
    var color by remember { mutableStateOf(initial?.colorHex ?: "#4CAF50") }
    val icons = listOf("📒", "💼", "🏠", "💳", "🎒", "✈️", "💰", "🎯", "📚", "🏦")
    val colors = listOf("#4CAF50", "#2196F3", "#FF9800", "#9C27B0", "#F44336", "#009688", "#3F51B5", "#795548")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("账本名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("图标", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth()) {
                    icons.forEach {
                        FilterChip(
                            selected = icon == it,
                            onClick = { icon = it },
                            label = { Text(it) },
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                }
                Text("颜色", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth()) {
                    colors.forEach { c ->
                        Box(
                            Modifier.size(32.dp).padding(4.dp).clip(CircleShape).background(parseColor(c))
                                .clickable { color = c }
                        ) {
                            if (color == c) Icon(Icons.Filled.Check, null, tint = androidx.compose.ui.graphics.Color.White)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (name.isNotBlank()) onConfirm(name.trim(), icon, color)
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
