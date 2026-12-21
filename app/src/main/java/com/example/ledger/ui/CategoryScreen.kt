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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.Category

private val PALETTE = listOf(
    "#FF7043", "#42A5F5", "#EC407A", "#8D6E63", "#AB47BC", "#26A69A",
    "#66BB6A", "#FFA726", "#5C6BC0", "#78909C", "#8D6E63", "#D4A373"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryScreen(vm: AppViewModel, nav: NavHostController) {
    val cats by vm.categories.collectAsState()
    var type by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<Category?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var addParentId by remember { mutableLongStateOf(0L) }
    var pendingDelete by remember { mutableStateOf<Category?>(null) }
    var expanded by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val parents = cats.filter { it.type == type && it.parentId == 0L }
    val childMap = cats.filter { it.type == type && it.parentId != 0L }.groupBy { it.parentId }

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
        Column(Modifier.padding(pad)) {
            TabRow(selectedTabIndex = type) {
                Tab(type == 0, { type = 0 }) { Text("支出分类", Modifier.padding(12.dp)) }
                Tab(type == 1, { type = 1 }) { Text("收入分类", Modifier.padding(12.dp)) }
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp)) {
                parents.forEach { p ->
                    val kids = childMap[p.id].orEmpty()
                    val isOpen = p.id in expanded
                    Row(
                        Modifier.fillMaxWidth().height(52.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CategoryGlyph(
                            name = p.name, icon = p.icon, size = 32.dp,
                            containerColor = parseColor(p.colorHex),
                            contentColor = Color.White
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium)
                            if (kids.isNotEmpty()) {
                                Text("${kids.size} 个二级",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                            }
                        }
                        if (kids.isNotEmpty()) {
                            SmallCatIcon(
                                if (isOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                if (isOpen) "收起" else "展开"
                            ) { expanded = if (isOpen) expanded - p.id else expanded + p.id }
                        }
                        SmallCatIcon(Icons.Filled.Add, "添加二级分类") { addParentId = p.id; showAdd = true }
                        SmallCatIcon(Icons.Filled.Edit, "编辑") { editing = p }
                        SmallCatIcon(Icons.Filled.Delete, "删除", MaterialTheme.colorScheme.error) { pendingDelete = p }
                    }
                    if (isOpen) {
                        kids.forEach { c ->
                            Row(
                                Modifier.fillMaxWidth().height(44.dp).padding(start = 20.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CategoryGlyph(
                                    name = c.name, icon = c.icon, size = 26.dp,
                                    containerColor = parseColor(c.colorHex).copy(alpha = 0.35f),
                                    contentColor = Color.White
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(c.name, style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f))
                                SmallCatIcon(Icons.Filled.Edit, "编辑") { editing = c }
                                SmallCatIcon(Icons.Filled.Delete, "删除", MaterialTheme.colorScheme.error) { pendingDelete = c }
                            }
                            HorizontalDivider(Modifier.padding(start = 20.dp),
                                color = MaterialTheme.colorScheme.outline.copy(0.1f))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(0.12f))
                }
                Text("每个一级分类下可添加二级分类；已有关联账单的分类（含其子分类）不可删除。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp))
            }
        }
    }

    if (showAdd || editing != null) {
        CategoryDialog(
            initial = editing,
            type = type,
            defaultParentId = addParentId,
            parents = parents,
            onDismiss = { showAdd = false; editing = null },
            onSave = { c ->
                if (editing != null) vm.updateCategory(c) else vm.addCategory(c)
                if (c.parentId != 0L) expanded = expanded + c.parentId
                showAdd = false; editing = null
            }
        )
    }
    pendingDelete?.let { c ->
        val isParent = c.parentId == 0L
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除${if (isParent) "一级" else "二级"}分类") },
            text = {
                Text(if (isParent) "确定删除「${c.name}」？其下无账单的二级分类会一并删除。"
                     else "确定删除二级分类「${c.name}」？")
            },
            confirmButton = {
                TextButton(onClick = { vm.deleteCategory(c); pendingDelete = null }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }
}

/** 紧凑的小图标按钮，替代默认 48dp 的 IconButton */
@Composable
private fun SmallCatIcon(
    icon: ImageVector,
    desc: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onClick),
        Alignment.Center
    ) {
        Icon(icon, desc, Modifier.size(18.dp), tint = tint)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CategoryDialog(
    initial: Category?,
    type: Int,
    defaultParentId: Long,
    parents: List<Category>,
    onDismiss: () -> Unit,
    onSave: (Category) -> Unit
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var icon by remember { mutableStateOf(initial?.icon ?: "") }
    var color by remember { mutableStateOf(initial?.colorHex ?: PALETTE.first()) }
    var parentId by remember { mutableLongStateOf(initial?.parentId ?: defaultParentId) }
    var parentExpanded by remember { mutableStateOf(false) }
    val parentName = parents.firstOrNull { it.id == parentId }?.name ?: "无（一级分类）"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "新增分类" else "编辑分类") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // 上级分类：仅新增时可改，编辑时固定以免破坏已有账单归属
                if (initial == null && parents.isNotEmpty()) {
                    ExposedDropdownMenuBox(
                        expanded = parentExpanded,
                        onExpandedChange = { parentExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = parentName, onValueChange = {}, readOnly = true,
                            label = { Text("上级分类") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(parentExpanded) },
                            modifier = Modifier.menuAnchor().fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = parentExpanded,
                            onDismissRequest = { parentExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("无（一级分类）") },
                                onClick = { parentId = 0L; parentExpanded = false }
                            )
                            parents.forEach { p ->
                                DropdownMenuItem(
                                    text = { Text("${p.icon} ${p.name}") },
                                    onClick = { parentId = p.id; color = p.colorHex; parentExpanded = false }
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(value = name, onValueChange = { name = it },
                    label = { Text("分类名称") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(value = icon, onValueChange = { icon = it },
                    label = { Text("图标（emoji）") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                Text("颜色", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    PALETTE.forEach { hex ->
                        Box(
                            Modifier.padding(4.dp).size(38.dp).clip(CircleShape)
                                .background(parseColor(hex))
                                .border(3.dp, if (color == hex) MaterialTheme.colorScheme.onSurface
                                        else Color.Transparent, CircleShape)
                                .clickable { color = hex }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(),
                onClick = {
                    onSave(initial?.copy(name = name.trim(), icon = icon, colorHex = color)
                        ?: Category(0, name.trim(), type, color, icon, parentId = parentId))
                }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
