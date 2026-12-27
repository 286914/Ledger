package com.example.ledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import java.text.SimpleDateFormat
import java.util.*

/** 统计页点击某个分类条目后，展示该时段该分类的具体账单。
 *  风格与账单明细页统一：白色圆角卡片 + 紧凑账单行，支持长按/图标进入多选批量操作。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatDetailScreen(
    vm: AppViewModel,
    nav: NavHostController,
    from: Long,
    to: Long,
    type: Int,
    categoryId: Long,
    bookIdsArg: String = "-1"
) {
    val cats by vm.categories.collectAsState()
    val catMap by vm.categoryMap.collectAsState()
    val accounts by vm.accounts.collectAsState()
    val simpleCategoryLabels by vm.simpleCategoryLabels.collectAsState()
    val allRecs by vm.allRecords.collectAsState()
    val cat = catMap[categoryId]
    // 统计页可能选了多个账本：-1=全部账本，否则为下划线分隔的账本 id
    val bookFilter = if (bookIdsArg == "-1") emptySet<Long>()
                     else bookIdsArg.split("_").mapNotNull { it.toLongOrNull() }.toSet()
    val recs = if (bookFilter.isEmpty()) allRecs else allRecs.filter { it.bookId in bookFilter }
    // 点一级分类时把它名下所有二级分类的账单一起列出
    val catIds = if (cat != null && cat.parentId == 0L) {
        setOf(cat.id) + cats.filter { it.parentId == cat.id }.map { it.id }
    } else setOf(categoryId)
    val list = recs.filter {
        it.categoryId in catIds && it.type == type && it.timestamp >= from && it.timestamp < to &&
            !it.excludeFromStats
    }.sortedByDescending { it.timestamp }
    val total = list.sumOf { it.amount }

    // 多选状态（与明细页一致）
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    fun exitSelect() { selectMode = false; selected = emptySet() }
    fun toggleSelect(id: Long) { selected = if (id in selected) selected - id else selected + id }

    // 多选状态下按系统返回键先退出多选，而不是直接退出应用
    BackHandler(enabled = selectMode) { exitSelect() }

    // 按日期分组（与明细页一致）
    val dayFmt = remember { SimpleDateFormat("yyyy年MM月dd日", Locale.CHINA) }
    val groups = remember(list) {
        list.groupBy { dayFmt.format(Date(it.timestamp)) }.toList()
    }

    Scaffold(
        topBar = {
            if (selectMode) {
                TopAppBar(
                    title = { Text("已选 ${selected.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { exitSelect() }) {
                            Icon(Icons.Filled.Close, "退出多选")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("${cat?.name?.let { categoryInitial(it) } ?: ""} ${cat?.name ?: "分类"} · 账单明细") },
                    navigationIcon = {
                        IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                        }
                    },
                    actions = {
                        IconButton(onClick = { selectMode = true; selected = emptySet() }) {
                            Icon(Icons.Filled.Checklist, "多选")
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (selectMode) {
                MultiSelectHost(
                    vm = vm,
                    selected = selected,
                    allCount = list.size,
                    onSelectAll = {
                        val all = list.map { it.id }.toSet()
                        selected = if (selected.size >= all.size) emptySet() else all
                    },
                    onFinish = { exitSelect() }
                )
            }
        }
    ) { pad ->
        LazyColumn(Modifier.padding(pad)) {
            if (!selectMode) {
                item {
                    WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                        ) {
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                                Text("共 ${list.size} 笔", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline)
                                Text(money(total), fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            groups.forEach { (date, items) ->
                item(key = "date-$date") {
                    Text(
                        date,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(horizontal = 18.dp).padding(top = 8.dp, bottom = 2.dp)
                    )
                }
                item(key = "group-$date") {
                    WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                        items.forEachIndexed { i, rec ->
                            val recCat = catMap[rec.categoryId] ?: cat
                            val label = billCategoryLabel(recCat, catMap, simpleCategoryLabels)
                            CompactBillRow(
                                rec = rec,
                                cat = recCat,
                                accountLabel = accountShortLabel(accounts, rec.accountId),
                                label = label,
                                selected = selected.contains(rec.id),
                                selectMode = selectMode,
                                onSelect = { toggleSelect(rec.id) },
                                onClick = { nav.navigate("recordDetail/${rec.id}") },
                                onLongClick = { selectMode = true; selected = setOf(rec.id) },
                                larger = true
                            )
                            if (i < items.lastIndex) {
                                HorizontalDivider(
                                    Modifier.padding(start = 58.dp, end = 12.dp),
                                    thickness = 0.5.dp,
                                    color = MaterialTheme.colorScheme.outline.copy(0.1f)
                                )
                            }
                        }
                    }
                }
            }
            if (list.isEmpty() && !selectMode) {
                item {
                    Text(
                        "该时段该分类暂无账单",
                        modifier = Modifier.fillMaxWidth().padding(48.dp),
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.outline
                    )
                }
            }
            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
