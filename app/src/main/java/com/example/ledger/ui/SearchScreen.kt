package com.example.ledger.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.example.ledger.data.tagList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** 独立搜索页：按分类名/备注/标签/金额过滤当前账本账单；支持长按多选批量操作。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(vm: AppViewModel, nav: NavHostController) {
    val recs by vm.records.collectAsState()
    val catMap by vm.categoryMap.collectAsState()
    val accounts by vm.accounts.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    /** -1=全部账户，0=未指定账户，>0=指定账户 */
    var filterAccountId by rememberSaveable { mutableLongStateOf(-1L) }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }

    // 预建搜索索引：只在账单/分类变化时做一次字符串拼接，输入时不再逐条格式化金额和查分类。
    // 过滤放到 Default 调度器，输入文字不会被结果计算阻塞，做到「字先出、结果随即出」。
    val searchIndex = remember(recs, catMap, accounts) {
        recs.map { r ->
            val cat = catMap[r.categoryId]
            val acc = accounts.firstOrNull { it.id == r.accountId }
            val text = buildString {
                append(cat?.name.orEmpty()).append(' ')
                append(r.note).append(' ')
                // 标签同时以「#标签」和裸标签名入索引，输入「#出差」或「出差」都能命中
                r.tagList().forEach { tag -> append('#').append(tag).append(' ').append(tag).append(' ') }
                append(acc?.name.orEmpty()).append(' ')
                append(money(r.amount)).append(' ')
                append(r.amount.toString())
            }.lowercase(Locale.ROOT)
            r to text
        }
    }
    val results by produceState(emptyList<com.example.ledger.data.RecordEntity>(),
        query, searchIndex, filterAccountId) {
        val q = query.trim().lowercase(Locale.ROOT)
        value = if (q.isBlank() && filterAccountId < 0) emptyList()
        else withContext(Dispatchers.Default) {
            searchIndex.filter { (r, text) ->
                (filterAccountId < 0 || r.accountId == filterAccountId) &&
                    (q.isBlank() || text.contains(q))
            }.map { it.first }
        }
    }

    fun exitSelect() { selectMode = false; selected = emptySet() }
    fun enterSelect(id: Long) { selectMode = true; selected = setOf(id) }
    fun toggleSelect(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }

    // 多选状态下按系统返回键先退出多选，而不是直接退出应用
    BackHandler(enabled = selectMode) { exitSelect() }

    Scaffold(
        topBar = {
            if (selectMode) {
                TopAppBar(
                    title = { Text("已选 ${selected.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = { exitSelect() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "退出多选")
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text("搜索账单") },
                    navigationIcon = {
                        IconButton(onClick = { nav.popBackStack() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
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
                    allCount = results.size,
                    onSelectAll = {
                        val all = results.map { it.id }.toSet()
                        selected = if (selected.size >= all.size) emptySet() else all
                    },
                    onFinish = { exitSelect() }
                )
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad)) {
            if (!selectMode) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索分类 / 备注 / 标签 / 账户 / 金额") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                        onSearch = { focusManager.clearFocus() }
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                        .focusRequester(focusRequester)
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val chips = listOf(-1L to "全部账户", 0L to "未指定账户") +
                        accounts.filter { !it.hidden }.map { it.id to "${it.displayIcon}${it.name}" }
                    chips.forEach { (id, label) ->
                        FilterChip(
                            selected = filterAccountId == id,
                            onClick = { filterAccountId = id },
                            label = { Text(label, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize()) {
                if (query.isBlank() && filterAccountId < 0) {
                    item {
                        Text("输入关键词或选择账户筛选账单",
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = MaterialTheme.colorScheme.outline)
                    }
                } else if (results.isEmpty()) {
                    item {
                        Text("没有匹配的账单",
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = MaterialTheme.colorScheme.outline)
                    }
                } else {
                    item {
                        WhiteCard(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            results.forEachIndexed { i, rec ->
                                CompactBillRow(
                                    rec = rec,
                                    cat = catMap[rec.categoryId],
                                    accountLabel = accountShortLabel(accounts, rec.accountId),
                                    selected = selected.contains(rec.id),
                                    selectMode = selectMode,
                                    onSelect = { toggleSelect(rec.id) },
                                    onClick = { nav.navigate("recordDetail/${rec.id}") },
                                    onLongClick = { enterSelect(rec.id) },
                                    larger = true
                                )
                                if (i < results.lastIndex) {
                                    HorizontalDivider(
                                        Modifier.padding(start = 58.dp, end = 12.dp),
                                        thickness = 0.5.dp,
                                        color = MaterialTheme.colorScheme.outline.copy(0.12f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
