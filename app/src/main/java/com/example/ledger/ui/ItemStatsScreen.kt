package com.example.ledger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Book
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.ItemCategory
import com.example.ledger.data.ItemStatus
import java.text.SimpleDateFormat
import java.util.*

data class ItemCategoryStat(
    val cat: ItemCategory?,
    val count: Int,
    val value: Double,
    val ratio: Float
)

/** 物品统计：总数、总价值、按分类汇总数量与金额、按状态汇总。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ItemStatsScreen(vm: AppViewModel, nav: NavHostController) {
    val items by vm.items.collectAsState()
    val itemCatMap by vm.itemCategoryMap.collectAsState()
    val books by vm.books.collectAsState()
    val currentBook by vm.currentBook.collectAsState()
    var bookSwitchExpanded by remember { mutableStateOf(false) }

    val totalCount = items.size
    val totalValue = items.sumOf { it.price * it.quantity }
    val pricedCount = items.count { it.price > 0 }

    // 按一级分类汇总（二级归并到一级）
    val grouped = remember(items, itemCatMap) {
        val map = mutableMapOf<Long, MutableList<com.example.ledger.data.ItemEntity>>()
        items.forEach { item ->
            val cat = itemCatMap[item.categoryId]
            val rootId = if (cat != null && cat.parentId != 0L) cat.parentId else item.categoryId
            map.getOrPut(rootId) { mutableListOf() }.add(item)
        }
        map.map { (id, list) ->
            val count = list.sumOf { it.quantity }
            val value = list.sumOf { it.price * it.quantity }
            ItemCategoryStat(
                cat = itemCatMap[id],
                count = count,
                value = value,
                ratio = if (totalValue > 0) (value / totalValue).toFloat() else 0f
            )
        }.sortedByDescending { it.value }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("物品统计") },
            navigationIcon = {
                IconButton(onClick = { nav.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
            },
            actions = {
                if (books.size > 1) {
                    ExposedDropdownMenuBox(
                        expanded = bookSwitchExpanded,
                        onExpandedChange = { bookSwitchExpanded = it }
                    ) {
                        IconButton(onClick = { bookSwitchExpanded = true }, modifier = Modifier.menuAnchor()) {
                            Icon(Icons.Filled.Book, "切换账本")
                        }
                        ExposedDropdownMenu(
                            expanded = bookSwitchExpanded,
                            onDismissRequest = { bookSwitchExpanded = false }
                        ) {
                            books.forEach { b ->
                                DropdownMenuItem(
                                    text = { Text("${b.icon} ${b.name}") },
                                    onClick = { vm.setCurrentBook(b.id); bookSwitchExpanded = false }
                                )
                            }
                        }
                    }
                }
            }
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("账本：${currentBook?.name ?: "日常账本"}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.outline)

            // 总览
            WhiteCard {
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OverviewCell("物品种类", "$totalCount")
                    OverviewCell("总数量", "${items.sumOf { it.quantity }}")
                    OverviewCell("总价值", money(totalValue))
                }
            }

            // 按分类汇总
            Text("按分类汇总", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            WhiteCard {
                if (grouped.isEmpty()) {
                    Text("暂无物品数据", modifier = Modifier.fillMaxWidth().padding(32.dp),
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.outline)
                } else {
                    Column(Modifier.padding(12.dp)) {
                        grouped.forEachIndexed { idx, s ->
                            if (idx > 0) HorizontalDivider(
                                Modifier.padding(vertical = 6.dp),
                                color = MaterialTheme.colorScheme.outline.copy(0.1f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(32.dp).clip(CircleShape)
                                    .background(
                                        parseColor(s.cat?.colorHex ?: "#9E9E9E").copy(alpha = 0.25f)
                                    ), Alignment.Center) {
                                    Text(s.cat?.icon ?: "📦", fontSize = 16.sp)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${s.cat?.name ?: "未分类"}  ·  ${s.count} 件",
                                        style = MaterialTheme.typography.bodyMedium)
                                    LinearProgressIndicator(
                                        progress = { s.ratio },
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp).height(5.dp),
                                        color = parseColor(s.cat?.colorHex ?: "#78909C")
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(money(s.value), style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // 按状态汇总
            Text("按状态汇总", style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp))
            WhiteCard {
                Column(Modifier.padding(12.dp)) {
                    val statusGroups = listOf(ItemStatus.IN_USE, ItemStatus.IDLE, ItemStatus.DISPOSED)
                        .map { s -> s to items.count { it.status == s } }
                    statusGroups.forEach { (s, count) ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(ItemStatus.label(s), style = MaterialTheme.typography.bodyMedium)
                            Text("$count 件", style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (pricedCount == 0 && totalCount > 0) {
                Text("提示：填写购买价格后可统计总价值",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(horizontal = 4.dp))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun OverviewCell(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline)
    }
}
