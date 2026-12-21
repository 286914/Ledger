package com.example.ledger.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.ItemCategory

private val ITEM_PALETTE = listOf(
    "#42A5F5", "#8D6E63", "#EC407A", "#66BB6A", "#FFA726", "#AB47BC", "#26A69A", "#9E9E9E"
)

/** 物品分类管理（一级 + 二级），样式与账单分类管理一致。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemCategoryScreen(vm: AppViewModel, nav: NavHostController) {
    val cats by vm.itemCategories.collectAsState()
    val allItems by vm.allItems.collectAsState()
    var editing by remember { mutableStateOf<ItemCategory?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var addParentId by remember { mutableLongStateOf(0L) }
    var pendingDelete by remember { mutableStateOf<ItemCategory?>(null) }
    var deleteBlocked by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var menuCat by remember { mutableStateOf<ItemCategory?>(null) }

    val parents = cats.filter { it.parentId == 0L }
    val childMap = cats.filter { it.parentId != 0L }.groupBy { it.parentId }
    // 一级分类的物品数 = 自身 + 其子分类下的物品（对应参考图「N件物品」）
    fun itemCount(parentId: Long): Int {
        val ids = setOf(parentId) + childMap[parentId].orEmpty().map { it.id }
        return allItems.count { it.categoryId in ids }
    }

    Scaffold(topBar = {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            title = { Text("分类管理") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                IconButton(onClick = { addParentId = 0L; showAdd = true }) {
                    Icon(Icons.Filled.Add, "新增一级分类")
                }
            }
        )
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            parents.forEach { p ->
                val kids = childMap[p.id].orEmpty()
                val isOpen = p.id in expanded
                WhiteCard {
                    Column {
                        // 主行：emoji + 名称 + 「N件物品」 + 加号 + 更多
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 64.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .clickable {
                                    if (kids.isNotEmpty()) expanded = if (isOpen) expanded - p.id else expanded + p.id
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(Modifier.size(38.dp).clip(CircleShape)
                                .background(parseColor(p.colorHex).copy(alpha = 0.16f)), Alignment.Center) {
                                Text(p.icon, fontSize = 20.sp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium)
                                Text("${itemCount(p.id)}件物品",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                            // 添加二级分类
                            SmallItemCatIcon(Icons.Filled.Add, "添加二级分类") {
                                addParentId = p.id; showAdd = true
                            }
                            // 更多：编辑 / 删除
                            Box {
                                SmallItemCatIcon(Icons.Filled.MoreVert, "更多") { menuCat = p }
                                DropdownMenu(expanded = menuCat?.id == p.id,
                                    onDismissRequest = { menuCat = null }) {
                                    DropdownMenuItem(
                                        text = { Text("编辑分类") },
                                        onClick = { editing = p; menuCat = null }
                                    )
                                    DropdownMenuItem(
                                        text = { Text("删除分类") },
                                        onClick = {
                                            pendingDelete = p; deleteBlocked = false; menuCat = null
                                        }
                                    )
                                }
                            }
                        }
                        // 展开的二级分类
                        if (isOpen) {
                            kids.forEach { c ->
                                Row(Modifier.fillMaxWidth().height(48.dp).padding(start = 24.dp, end = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(26.dp).clip(CircleShape)
                                        .background(parseColor(c.colorHex).copy(alpha = 0.16f)),
                                        Alignment.Center) { Text(c.icon, fontSize = 14.sp) }
                                    Spacer(Modifier.width(10.dp))
                                    Text(c.name, style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f))
                                    val cnt = allItems.count { it.categoryId == c.id }
                                    Text("$cnt 件", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.outline)
                                    Box {
                                        SmallItemCatIcon(Icons.Filled.MoreVert, "更多") { menuCat = c }
                                        DropdownMenu(expanded = menuCat?.id == c.id,
                                            onDismissRequest = { menuCat = null }) {
                                            DropdownMenuItem(text = { Text("编辑分类") },
                                                onClick = { editing = c; menuCat = null })
                                            DropdownMenuItem(text = { Text("删除分类") },
                                                onClick = {
                                                    pendingDelete = c; deleteBlocked = false; menuCat = null
                                                })
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text("点击分类展开二级；已关联物品的分类（含子分类）不可删除。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp))
        }
    }

    if (showAdd || editing != null) {
        ItemCategoryDialog(
            initial = editing,
            defaultParentId = addParentId,
            parents = parents,
            onDismiss = { showAdd = false; editing = null },
            onSave = { c ->
                if (editing != null) vm.updateItemCategory(c) else vm.addItemCategory(c.name, c.parentId)
                if (c.parentId != 0L) expanded = expanded + c.parentId
                showAdd = false; editing = null
            }
        )
    }
    pendingDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除分类") },
            text = {
                Text(if (deleteBlocked) {
                    "「${c.name}」下仍有物品（或其子分类有物品），请先移动或删除这些物品后再试。"
                } else if (c.parentId == 0L) {
                    "确定删除「${c.name}」？其下无物品的二级分类会一并删除。"
                } else "确定删除二级分类「${c.name}」？"
                )
            },
            confirmButton = {
                TextButton(enabled = !deleteBlocked, onClick = {
                    vm.deleteItemCategory(c) { ok ->
                        if (!ok) deleteBlocked = true else pendingDelete = null
                    }
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}

@Composable
private fun SmallItemCatIcon(
    icon: ImageVector,
    desc: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit
) {
    Box(Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick), Alignment.Center) {
        Icon(icon, desc, Modifier.size(18.dp), tint = tint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemCategoryDialog(
    initial: ItemCategory?,
    defaultParentId: Long,
    parents: List<ItemCategory>,
    onDismiss: () -> Unit,
    onSave: (ItemCategory) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var icon by remember { mutableStateOf(initial?.icon ?: "📦") }
    var color by remember { mutableStateOf(initial?.colorHex ?: ITEM_PALETTE.first()) }
    var parentId by remember { mutableLongStateOf(initial?.parentId ?: defaultParentId) }
    var parentExpanded by remember { mutableStateOf(false) }
    val parentName = parents.firstOrNull { it.id == parentId }?.name ?: "无（一级分类）"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增分类" else "编辑分类") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (initial == null && parents.isNotEmpty()) {
                    ExposedDropdownMenuBox(expanded = parentExpanded, onExpandedChange = { parentExpanded = it }) {
                        OutlinedTextField(
                            value = parentName, onValueChange = {}, readOnly = true,
                            label = { Text("上级分类") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(parentExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(expanded = parentExpanded, onDismissRequest = { parentExpanded = false }) {
                            DropdownMenuItem(text = { Text("无（一级分类）") },
                                onClick = { parentId = 0L; parentExpanded = false })
                            parents.forEach { p ->
                                DropdownMenuItem(text = { Text("${p.icon} ${p.name}") },
                                    onClick = { parentId = p.id; color = p.colorHex; parentExpanded = false })
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text("分类名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = icon, onValueChange = { icon = it },
                    label = { Text("图标（emoji）") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                Text("颜色", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    ITEM_PALETTE.forEach { hex ->
                        Box(Modifier.padding(4.dp).size(38.dp).clip(CircleShape)
                            .background(parseColor(hex))
                            .border(3.dp, if (color == hex) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                            .clickable { color = hex })
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                onSave(initial?.copy(name = name.trim(), icon = icon, colorHex = color, parentId = parentId)
                    ?: ItemCategory(0, name.trim(), color, icon, false, 0, parentId))
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
