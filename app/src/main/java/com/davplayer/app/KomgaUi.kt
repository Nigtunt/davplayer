package com.davplayer.app

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.compose.LocalImageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 生命周期 ON_RESUME 时执行（用于从阅读器返回后单独更新进度） */
@Composable
private fun OnResume(action: () -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val current by rememberUpdatedState(action)
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) current()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
}

/** 书架首页数据：提升到路由层保存，返回首页不重取 */
class KomgaHomeState {
    var libraries by mutableStateOf<List<KomgaLibrary>?>(null)
    var onDeck by mutableStateOf<List<KomgaBook>?>(null)
    var latest by mutableStateOf<List<KomgaSeries>?>(null)
    var readLists by mutableStateOf<List<KomgaReadList>?>(null)
    var loaded by mutableStateOf(false)
}

private enum class KomgaSeriesSort(
    val label: String,
    val field: String,
    val defaultAscending: Boolean
) {
    Title("标题", "metadata.titleSort", true),
    Updated("最近更新", "lastModified", false),
    Added("最近添加", "created", false),
    FileUpdated("文件修改", "fileLastModified", false),
    Books("书籍数量", "booksCount", false)
}

private enum class KomgaBookSort(
    val label: String,
    val field: String,
    val defaultAscending: Boolean
) {
    Title("标题", "metadata.title", true),
    Added("最近添加", "created", false),
    Updated("最近更新", "lastModified", false),
    FileUpdated("文件修改", "fileLastModified", false),
    Size("文件大小", "fileSize", true),
    Pages("页数", "media.pagesCount", false)
}

data class KomgaSortState(val field: String, val label: String, val ascending: Boolean) {
    val query: String get() = "${this.field},${if (ascending) "asc" else "desc"}"
}

@Composable
private fun KomgaSortButton(
    label: String,
    ascending: Boolean,
    options: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable { expanded = true }
                .padding(start = 12.dp, end = 9.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.width(4.dp))
            Text(
                if (ascending) "↑" else "↓",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, (text, selected) ->
                DropdownMenuItem(
                    text = {
                        Text(
                            if (selected) "$text  ${if (ascending) "↑" else "↓"}" else text,
                            fontSize = 13.sp
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelect(index)
                    }
                )
            }
        }
    }
}

/** 系列列表数据：按书库保存，从详情返回不重取、滚动位置不丢 */
class KomgaSeriesListState {
    var items by mutableStateOf<List<KomgaSeries>>(emptyList())
    var page = 0
    var isLast = false
    var searchQuery by mutableStateOf("")
    var readStatusFilter by mutableStateOf<String?>(null) // null / UNREAD / IN_PROGRESS / READ
    var sort by mutableStateOf(
        KomgaSortState(
            KomgaSeriesSort.Updated.field,
            KomgaSeriesSort.Updated.label,
            KomgaSeriesSort.Updated.defaultAscending
        )
    )
    var loaded = false
    var gridState by mutableStateOf(LazyGridState())
}

/** 全库搜索状态：提升到路由层，进入系列详情返回后不丢状态与滚动位置 */
class KomgaGlobalSearchState {
    var query by mutableStateOf("")
    var submittedQuery by mutableStateOf("")
    var submittedStatus by mutableStateOf<String?>(null)
    var statusFilter by mutableStateOf<String?>(null) // null / UNREAD / IN_PROGRESS / READ
    var tab by mutableStateOf(0) // 0=全部 1=系列 2=漫画
    var seriesResults by mutableStateOf<List<KomgaSeries>>(emptyList())
    var seriesTotal by mutableStateOf(0L)
    var seriesPage by mutableStateOf(0)
    var seriesIsLast by mutableStateOf(true)
    var seriesError by mutableStateOf<String?>(null)
    var bookResults by mutableStateOf<List<KomgaBook>>(emptyList())
    var bookTotal by mutableStateOf(0L)
    var bookPage by mutableStateOf(0)
    var bookIsLast by mutableStateOf(true)
    var bookError by mutableStateOf<String?>(null)
    var searched by mutableStateOf(false)
    var reqVersion = 0
    var tabListStates by mutableStateOf(List(3) { LazyListState() })
}

sealed interface KomgaRoute {
    data object Home : KomgaRoute
    data object Search : KomgaRoute
    data class SeriesList(val libraryId: String?, val title: String) : KomgaRoute
    data class SeriesDetail(val id: String, val title: String) : KomgaRoute
    data class ReadListDetail(val id: String, val title: String) : KomgaRoute
}

@Composable
fun KomgaScreen(settings: Settings, dark: Boolean, onToggleTheme: () -> Unit) {
    val ctx = LocalContext.current
    if (settings.komgaUrl.isBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("请先在「设置」中配置并保存 Komga 服务器", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val client = remember(settings.komgaUrl, settings.komgaUser, settings.komgaPass) {
        KomgaClient(settings.komgaUrl, settings.komgaUser, settings.komgaPass)
    }
    // 封面/页面图片走加密缓存（AES-GCM + Android KeyStore），列表缓存优先
    val imageLoader = remember(client) { buildKomgaImageLoader(ctx, client) }

    CompositionLocalProvider(LocalImageLoader provides imageLoader) {
        val stack = remember { mutableStateListOf<KomgaRoute>(KomgaRoute.Home) }
        BackHandler(stack.size > 1) { stack.removeAt(stack.size - 1) }

        // 提升到路由层的状态：路由切换不丢，返回时不重新请求
        val homeState = remember(client) { KomgaHomeState() }
        val seriesListStates = remember(client) { mutableMapOf<String, KomgaSeriesListState>() }
        val searchState = remember(client) { KomgaGlobalSearchState() }

        Column(Modifier.fillMaxSize()) {
            val route = stack.last()
            KomgaTopBar(
                title = when (val r = route) {
                    is KomgaRoute.Home -> "漫画书架"
                    is KomgaRoute.Search -> "全库搜索"
                    is KomgaRoute.SeriesList -> r.title
                    is KomgaRoute.SeriesDetail -> r.title
                    is KomgaRoute.ReadListDetail -> r.title
                },
                canBack = stack.size > 1,
                onBack = { stack.removeAt(stack.size - 1) },
                showSearch = route is KomgaRoute.Home || route is KomgaRoute.SeriesList,
                onSearch = { stack.add(KomgaRoute.Search) },
                dark = dark,
                onToggleTheme = onToggleTheme
            )
            when (val r = route) {
                is KomgaRoute.Home -> KomgaHome(client, homeState) { stack.add(it) }
                is KomgaRoute.Search -> KomgaGlobalSearch(client, searchState) { id, t ->
                    stack.add(KomgaRoute.SeriesDetail(id, t))
                }
                is KomgaRoute.SeriesList -> {
                    val st = seriesListStates.getOrPut(r.libraryId ?: "all") { KomgaSeriesListState() }
                    KomgaSeriesList(client, r.libraryId, st) { id, t ->
                        stack.add(KomgaRoute.SeriesDetail(id, t))
                    }
                }
                is KomgaRoute.SeriesDetail -> KomgaSeriesDetail(client, r.id)
                is KomgaRoute.ReadListDetail -> KomgaReadListDetail(client, r.id, r.title) {
                    stack.removeAt(stack.size - 1)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KomgaTopBar(
    title: String,
    canBack: Boolean,
    onBack: () -> Unit,
    showSearch: Boolean,
    onSearch: () -> Unit,
    dark: Boolean,
    onToggleTheme: () -> Unit
) {
    TopAppBar(
        title = {
            Text(
                title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp
                )
            )
        },
        navigationIcon = {
            if (canBack) IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
            }
        },
        actions = {
            if (showSearch) {
                IconButton(onClick = onSearch) {
                    Icon(Icons.Filled.Search, "全库搜索")
                }
            }
            IconButton(onClick = onToggleTheme) {
                Icon(
                    if (dark) Icons.Default.LightMode else Icons.Default.DarkMode,
                    if (dark) "切换亮色" else "切换暗色",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
    )
}

// ---------------- 全库搜索（系列 + 单本漫画） ----------------

@Composable
private fun KomgaGlobalSearch(
    client: KomgaClient,
    state: KomgaGlobalSearchState,
    onOpenSeries: (String, String) -> Unit
) {
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var loadingMoreSeries by remember { mutableStateOf(false) }
    var loadingMoreBooks by remember { mutableStateOf(false) }
    var openedBookRef by remember { mutableStateOf<Pair<String, String>?>(null) }

    // 从阅读器返回时刷新已打开书籍（及同系列连读的后续书籍）阅读进度
    OnResume {
        val ref = openedBookRef ?: return@OnResume
        openedBookRef = null
        val (bookId, seriesId) = ref
        val version = state.reqVersion
        scope.launch {
            val updatedById = if (seriesId.isNotBlank()) {
                runCatching { client.seriesBooks(seriesId).associateBy { it.id } }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
            } else {
                null
            }
            val map = updatedById ?: runCatching {
                val b = client.book(bookId)
                mapOf(b.id to b)
            }.onFailure { if (it is CancellationException) throw it }
                .getOrNull() ?: return@launch
            if (version != state.reqVersion) return@launch
            state.bookResults = state.bookResults.map { old -> map[old.id] ?: old }
        }
    }

    fun executeSearch(q: String = state.query.trim(), status: String? = state.statusFilter) {
        if (q.isBlank() && status == null) {
            state.reqVersion++
            loading = false
            loadingMoreSeries = false
            loadingMoreBooks = false
            state.submittedQuery = ""
            state.submittedStatus = null
            state.seriesResults = emptyList()
            state.seriesTotal = 0L
            state.seriesPage = 0
            state.seriesIsLast = true
            state.seriesError = null
            state.bookResults = emptyList()
            state.bookTotal = 0L
            state.bookPage = 0
            state.bookIsLast = true
            state.bookError = null
            state.searched = false
            return
        }
        val version = ++state.reqVersion
        focusManager.clearFocus()
        loading = true
        loadingMoreSeries = false
        loadingMoreBooks = false
        scope.launch {
            try {
                val readStatus = status?.let { listOf(it) }
                val (sResult, bResult) = coroutineScope {
                    val sDeferred = async {
                        runCatching {
                            client.series(
                                page = 0,
                                size = 20,
                                search = q.ifBlank { null },
                                readStatus = readStatus
                            )
                        }.onFailure { if (it is CancellationException) throw it }
                    }
                    val bDeferred = async {
                        runCatching {
                            client.searchBooks(
                                search = q,
                                page = 0,
                                size = 30,
                                readStatus = readStatus
                            )
                        }.onFailure { if (it is CancellationException) throw it }
                    }
                    sDeferred.await() to bDeferred.await()
                }
                if (version != state.reqVersion) return@launch
                state.submittedQuery = q
                state.submittedStatus = status
                state.searched = true
                sResult.onSuccess { r ->
                    state.seriesResults = r.items.distinctBy { it.id }
                    state.seriesTotal = r.totalElements
                    state.seriesPage = 1
                    state.seriesIsLast = r.isLast
                    state.seriesError = null
                }.onFailure { e ->
                    state.seriesResults = emptyList()
                    state.seriesTotal = 0L
                    state.seriesPage = 0
                    state.seriesIsLast = true
                    state.seriesError = e.message ?: "系列搜索失败"
                }
                bResult.onSuccess { r ->
                    state.bookResults = r.items.distinctBy { it.id }
                    state.bookTotal = r.totalElements
                    state.bookPage = 1
                    state.bookIsLast = r.isLast
                    state.bookError = null
                }.onFailure { e ->
                    state.bookResults = emptyList()
                    state.bookTotal = 0L
                    state.bookPage = 0
                    state.bookIsLast = true
                    state.bookError = e.message ?: "漫画搜索失败"
                }
                state.tabListStates = List(3) { LazyListState() }
            } finally {
                if (version == state.reqVersion) loading = false
            }
        }
    }

    fun loadMoreSeries() {
        if (loading || loadingMoreSeries || state.seriesIsLast) return
        val version = state.reqVersion
        val nextPage = state.seriesPage
        val q = state.submittedQuery
        val readStatus = state.submittedStatus?.let { listOf(it) }
        loadingMoreSeries = true
        scope.launch {
            try {
                val r = client.series(
                    page = nextPage,
                    size = 20,
                    search = q.ifBlank { null },
                    readStatus = readStatus
                )
                if (version != state.reqVersion) return@launch
                state.seriesResults = (state.seriesResults + r.items).distinctBy { it.id }
                state.seriesTotal = r.totalElements
                state.seriesPage = nextPage + 1
                state.seriesIsLast = r.isLast
                state.seriesError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version == state.reqVersion) state.seriesError = e.message ?: "加载更多系列失败"
            } finally {
                if (version == state.reqVersion) loadingMoreSeries = false
            }
        }
    }

    fun loadMoreBooks() {
        if (loading || loadingMoreBooks || state.bookIsLast) return
        val version = state.reqVersion
        val nextPage = state.bookPage
        val q = state.submittedQuery
        val readStatus = state.submittedStatus?.let { listOf(it) }
        loadingMoreBooks = true
        scope.launch {
            try {
                val r = client.searchBooks(
                    search = q,
                    page = nextPage,
                    size = 30,
                    readStatus = readStatus
                )
                if (version != state.reqVersion) return@launch
                state.bookResults = (state.bookResults + r.items).distinctBy { it.id }
                state.bookTotal = r.totalElements
                state.bookPage = nextPage + 1
                state.bookIsLast = r.isLast
                state.bookError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version == state.reqVersion) state.bookError = e.message ?: "加载更多漫画失败"
            } finally {
                if (version == state.reqVersion) loadingMoreBooks = false
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = state.query,
            onValueChange = { state.query = it },
            placeholder = { Text("搜索系列或单本漫画…") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { executeSearch() }),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = {
                            state.query = ""
                            executeSearch(q = "", status = state.statusFilter)
                        }) {
                            Icon(Icons.Filled.Close, contentDescription = "清空")
                        }
                    }
                    TextButton(onClick = { executeSearch() }) { Text("搜索") }
                }
            }
        )

        val statusOptions = listOf(
            null to "全部",
            "UNREAD" to "未读",
            "IN_PROGRESS" to "在读",
            "READ" to "已读"
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            statusOptions.forEach { (value, label) ->
                FilterChip(
                    selected = state.statusFilter == value,
                    onClick = {
                        if (state.statusFilter != value) {
                            state.statusFilter = value
                            executeSearch(status = value)
                        }
                    },
                    label = { Text(label, fontSize = 13.sp) }
                )
            }
        }

        val bothFailed = state.seriesError != null && state.bookError != null &&
            state.seriesResults.isEmpty() && state.bookResults.isEmpty()

        if (state.searched && !loading && !bothFailed) {
            val seriesCount = if (state.seriesError == null || state.seriesResults.isNotEmpty()) state.seriesTotal else 0L
            val bookCount = if (state.bookError == null || state.bookResults.isNotEmpty()) state.bookTotal else 0L
            val scopeTabs = listOf(
                "全部 (${seriesCount + bookCount})",
                "系列 ($seriesCount)",
                "漫画 ($bookCount)"
            )
            TabRow(selectedTabIndex = state.tab, modifier = Modifier.fillMaxWidth()) {
                scopeTabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = state.tab == idx,
                        onClick = { state.tab = idx },
                        text = { Text(label, fontSize = 13.sp, maxLines = 1) }
                    )
                }
            }
        }

        val isEmptyForTab = when (state.tab) {
            1 -> state.seriesResults.isEmpty() && state.seriesError == null
            2 -> state.bookResults.isEmpty() && state.bookError == null
            else -> state.seriesResults.isEmpty() && state.bookResults.isEmpty() &&
                state.seriesError == null && state.bookError == null
        }

        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            bothFailed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "搜索失败：${state.seriesError ?: state.bookError}",
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { executeSearch(q = state.submittedQuery, status = state.submittedStatus) }) { Text("重试") }
                }
            }
            !state.searched -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("输入关键词搜索全库系列或单本漫画", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            isEmptyForTab -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("未找到匹配内容", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                state = state.tabListStates[state.tab.coerceIn(0, 2)],
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if ((state.tab == 0 || state.tab == 1) && (state.seriesResults.isNotEmpty() || state.seriesError != null)) {
                    if (state.tab == 0) {
                        item(key = "header-series") {
                            Text(
                                if (state.seriesError != null && state.seriesResults.isEmpty()) "系列" else "系列 (${state.seriesTotal})",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                    items(state.seriesResults, key = { "s_${it.id}" }) { s ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onOpenSeries(s.id, s.title) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .width(56.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                AsyncImage(
                                    model = SecureImage(client.seriesThumbUrl(s.id)),
                                    contentDescription = s.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    s.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "共 ${s.booksCount} 本 · 已读 ${s.booksReadCount} 本",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (state.seriesError != null) {
                        item(key = "error-series") {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "系列加载失败：${state.seriesError}",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    if (state.seriesResults.isEmpty()) executeSearch(q = state.submittedQuery, status = state.submittedStatus)
                                    else loadMoreSeries()
                                }) { Text("重试") }
                            }
                        }
                    } else if (!state.seriesIsLast) {
                        item(key = "more-series") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (loadingMoreSeries) {
                                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                } else {
                                    TextButton(onClick = { loadMoreSeries() }) {
                                        Text("加载更多系列（${state.seriesResults.size}/${state.seriesTotal}）")
                                    }
                                }
                            }
                        }
                    }
                }

                if ((state.tab == 0 || state.tab == 2) && (state.bookResults.isNotEmpty() || state.bookError != null)) {
                    if (state.tab == 0) {
                        item(key = "header-books") {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (state.bookError != null && state.bookResults.isEmpty()) "单本漫画" else "单本漫画 (${state.bookTotal})",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                    items(state.bookResults, key = { "b_${it.id}" }) { b ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    openedBookRef = b.id to b.seriesId
                                    startReader(
                                        ctx,
                                        bookId = b.id,
                                        title = b.title,
                                        page = if (b.readCompleted) 0 else b.readPage,
                                        seriesTitle = b.seriesTitle
                                    )
                                }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .width(56.dp)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            ) {
                                AsyncImage(
                                    model = SecureImage(client.bookThumbUrl(b.id)),
                                    contentDescription = b.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    b.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    buildString {
                                        if (b.seriesTitle.isNotBlank()) append(b.seriesTitle).append(" · ")
                                        append(
                                            when {
                                                b.readCompleted -> "已读"
                                                b.inProgress -> "${b.readPage}/${b.pagesCount} 页"
                                                else -> "${b.pagesCount} 页"
                                            }
                                        )
                                    },
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (b.readCompleted) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "已读",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    if (state.bookError != null) {
                        item(key = "error-books") {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    "漫画加载失败：${state.bookError}",
                                    color = MaterialTheme.colorScheme.error,
                                    fontSize = 12.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    if (state.bookResults.isEmpty()) executeSearch(q = state.submittedQuery, status = state.submittedStatus)
                                    else loadMoreBooks()
                                }) { Text("重试") }
                            }
                        }
                    } else if (!state.bookIsLast) {
                        item(key = "more-books") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (loadingMoreBooks) {
                                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                                } else {
                                    TextButton(onClick = { loadMoreBooks() }) {
                                        Text("加载更多漫画（${state.bookResults.size}/${state.bookTotal}）")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------- 首页（书架） ----------------

@Composable
private fun KomgaHome(client: KomgaClient, state: KomgaHomeState, onNavigate: (KomgaRoute) -> Unit) {
    val ctx = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    var showCreateList by remember { mutableStateOf(false) }
    var listActionMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // 首次进入才联网加载；从详情/阅读器返回直接用已有数据
    LaunchedEffect(Unit) {
        if (state.loaded) return@LaunchedEffect
        try {
            state.libraries = client.libraries()
            state.onDeck = client.onDeck()
            state.latest = client.latestSeries()
            state.readLists = client.readLists()
            state.loaded = true
        } catch (e: Exception) {
            error = e.message
        }
    }

    // 从阅读器返回：重新读取服务端「继续阅读」，不再用本地记录覆盖
    OnResume {
        if (state.loaded) {
            scope.launch {
                runCatching { state.onDeck = client.onDeck() }
            }
        }
    }

    if (error != null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("连接失败：$error", color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.height(12.dp))
                Button(onClick = {
                    error = null
                    scope.launch {
                        try {
                            state.libraries = client.libraries()
                            state.onDeck = client.onDeck()
                            state.latest = client.latestSeries()
                            state.readLists = client.readLists()
                            state.loaded = true
                        } catch (e: Exception) {
                            error = e.message
                        }
                    }
                }) { Text("重试") }
            }
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        val deck = state.onDeck.orEmpty()
        if (deck.isNotEmpty()) {
            item { ComicSectionHeader("继续阅读", "${deck.size} 本在读") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(deck, key = { it.id }) { book ->
                        ContinueComicCard(
                            imageUrl = client.bookThumbUrl(book.id),
                            title = book.seriesTitle.ifBlank { book.title },
                            subtitle = book.title,
                            progress = if (book.pagesCount > 0) book.readPage.toFloat() / book.pagesCount else 0f,
                            pageText = if (book.pagesCount > 0) "${book.readPage}/${book.pagesCount}P" else "",
                            onClick = { startReader(it, book.id, book.title, book.readPage, book.seriesTitle) }
                        )
                    }
                }
            }
        }

        val latestList = state.latest.orEmpty()
        if (latestList.isNotEmpty()) {
            item { Spacer(Modifier.height(22.dp)); ComicSectionHeader("最新入库", "${latestList.size} 个系列") }
            items(latestList.chunked(3), key = { row -> row.joinToString("|") { it.id } }) { row ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row.forEach { series ->
                        ComicGridCard(
                            imageUrl = client.seriesThumbUrl(series.id),
                            title = series.title,
                            subtitle = "${series.booksCount} 本",
                            modifier = Modifier.weight(1f),
                            onClick = { onNavigate(KomgaRoute.SeriesDetail(series.id, series.title)) }
                        )
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        item { Spacer(Modifier.height(22.dp)) }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ComicSectionHeader("阅读列表", "${state.readLists.orEmpty().size} 个", inRow = true)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { showCreateList = true }) { Text("＋ 新建", fontSize = 11.sp) }
            }
        }

        val lists = state.readLists.orEmpty()
        if (lists.isEmpty()) {
            item {
                Text(
                    "暂无阅读列表",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(lists, key = { it.id }) { rl ->
                        ReadListRailCard(
                            imageUrl = client.readListThumbUrl(rl.id),
                            name = rl.name,
                            count = rl.bookIds.size,
                            onClick = { onNavigate(KomgaRoute.ReadListDetail(rl.id, rl.name)) }
                        )
                    }
                }
            }
        }
        listActionMsg?.let { msg ->
            item {
                Text(
                    msg, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }
        }

        item { Spacer(Modifier.height(22.dp)); ComicSectionHeader("书库", "Komga") }

        val libs = state.libraries
        if (libs == null) {
            item { Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() } }
        } else {
            items(libs, key = { it.id }) { lib ->
                LibraryCard(
                    name = lib.name,
                    onClick = { onNavigate(KomgaRoute.SeriesList(lib.id, lib.name)) }
                )
            }
            item {
                TextButton(
                    onClick = { onNavigate(KomgaRoute.SeriesList(null, "全部系列")) },
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                ) { Text("浏览全部系列 →", fontSize = 12.sp) }
            }
        }
    }

    // 新建阅读列表对话框
    if (showCreateList) {
        var name by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showCreateList = false },
            title = { Text("新建阅读列表") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it },
                        label = { Text("列表名称") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isBlank()) { err = "请输入名称"; return@TextButton }
                    scope.launch {
                        try {
                            client.createReadList(name.trim())
                            showCreateList = false
                            listActionMsg = "✓ 已创建「${name.trim()}」"
                            state.readLists = client.readLists()
                        } catch (e: Exception) {
                            err = e.message
                        }
                    }
                }) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateList = false }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun ComicSectionHeader(
    title: String,
    trailing: String? = null,
    inRow: Boolean = false
) {
    Row(
        if (inRow) Modifier
        else Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        trailing?.let {
            Spacer(Modifier.weight(1f))
            Text(it, fontSize = 10.sp, color = davExtra().textMuted)
        }
    }
}

@Composable
private fun BookSpine() {
    Row(Modifier.fillMaxHeight()) {
        Box(Modifier.width(2.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.10f)))
        Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.38f)))
    }
}

@Composable
private fun ContinueComicCard(
    imageUrl: String,
    title: String,
    subtitle: String,
    progress: Float,
    pageText: String,
    onClick: (Context) -> Unit
) {
    val ctx = LocalContext.current
    Column(Modifier.width(142.dp).clickable { onClick(ctx) }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .shadow(4.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x14101828))
                .clip(RoundedCornerShape(14.dp))
        ) {
            AsyncImage(
                model = SecureImage(imageUrl),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            BookSpine()
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))
                        )
                    )
            )
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(10.dp)
            ) {
                Text(
                    pageText,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White.copy(alpha = 0.88f)
                )
                Spacer(Modifier.height(4.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Color.White.copy(alpha = 0.3f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(DavTheme.Coral)
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            title,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ComicGridCard(
    imageUrl: String,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .shadow(3.dp, RoundedCornerShape(12.dp), ambientColor = Color(0x12101828))
                .clip(RoundedCornerShape(12.dp))
        ) {
            AsyncImage(
                model = SecureImage(imageUrl),
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            BookSpine()
            Box(
                Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.4f)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                        )
                    )
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            title,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            subtitle,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ReadListRailCard(
    imageUrl: String,
    name: String,
    count: Int,
    onClick: () -> Unit
) {
    Column(Modifier.width(132.dp).clickable(onClick = onClick)) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .shadow(3.dp, RoundedCornerShape(12.dp), ambientColor = Color(0x12101828))
                .clip(RoundedCornerShape(12.dp))
        ) {
            AsyncImage(
                model = SecureImage(imageUrl),
                contentDescription = name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            BookSpine()
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count 本", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LibraryCard(name: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .shadow(2.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x0A101828))
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.Folder, null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp)
            )
        }
        Spacer(Modifier.width(11.dp))
        Text(
            name,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            null,
            tint = davExtra().textMuted,
            modifier = Modifier.size(18.dp)
        )
    }
}

// ---------------- 系列列表（书库） ----------------

@Composable
private fun KomgaSeriesList(
    client: KomgaClient,
    libraryId: String?,
    state: KomgaSeriesListState,
    onOpenSeries: (String, String) -> Unit
) {
    var loading by remember { mutableStateOf(!state.loaded) }
    var resetting by remember { mutableStateOf(false) }
    var lastLoadWasReset by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf(state.searchQuery) }
    var loadVersion by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    fun load(reset: Boolean) {
        // 排序/搜索触发的 reset 不能被上一页的 loading 挡住
        if (loading && !reset) return
        val version = ++loadVersion
        lastLoadWasReset = reset
        loading = true
        resetting = reset
        error = null
        scope.launch {
            try {
                val p = if (reset) 0 else state.page
                val r = client.series(
                    page = p,
                    libraryId = libraryId,
                    search = state.searchQuery.ifBlank { null },
                    sort = state.sort.query,
                    readStatus = state.readStatusFilter?.let { listOf(it) }
                )
                if (version != loadVersion) return@launch
                state.items = if (reset) r.items.distinctBy { it.id } else (state.items + r.items).distinctBy { it.id }
                state.isLast = r.isLast
                state.page = p + 1
                state.loaded = true
                error = null
                if (reset) state.gridState = LazyGridState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (version == loadVersion) error = e.message
            } finally {
                if (version == loadVersion) {
                    loading = false
                    resetting = false
                }
            }
        }
    }

    // 仅首次进入加载；从详情返回直接用已有数据和滚动位置
    LaunchedEffect(Unit) {
        if (!state.loaded) {
            load(reset = true)
        }
    }

    // 滚动到底自动加载下一页
    val shouldLoadMore by remember {
        derivedStateOf {
            val info = state.gridState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 6
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore && !state.isLast && !loading) load(reset = false)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("搜索系列…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    state.searchQuery = search.trim()
                    load(reset = true)
                }),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f),
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (search.isNotEmpty()) {
                            IconButton(onClick = {
                                search = ""
                                state.searchQuery = ""
                                load(reset = true)
                            }) {
                                Icon(Icons.Filled.Close, contentDescription = "清空")
                            }
                        }
                        IconButton(onClick = {
                            state.searchQuery = search.trim()
                            load(reset = true)
                        }) {
                            Icon(Icons.Filled.Search, contentDescription = "搜索")
                        }
                    }
                }
            )
            Spacer(Modifier.width(8.dp))
            KomgaSortButton(
                label = state.sort.label,
                ascending = state.sort.ascending,
                options = KomgaSeriesSort.entries.map { it.label to (it.label == state.sort.label) }
            ) { index ->
                val option = KomgaSeriesSort.entries[index]
                val same = option.field == state.sort.field
                state.sort = if (same) {
                    state.sort.copy(ascending = !state.sort.ascending)
                } else {
                    KomgaSortState(option.field, option.label, option.defaultAscending)
                }
                AppLog.log("Komga", "series sort selected: ${state.sort.query}")
                load(reset = true)
            }
        }

        // 阅读状态筛选胶囊
        val statusOptions = listOf(
            null to "全部",
            "UNREAD" to "未读",
            "IN_PROGRESS" to "在读",
            "READ" to "已读"
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            statusOptions.forEach { (value, label) ->
                FilterChip(
                    selected = state.readStatusFilter == value,
                    onClick = {
                        if (state.readStatusFilter != value) {
                            state.readStatusFilter = value
                            load(reset = true)
                        }
                    },
                    label = { Text(label, fontSize = 13.sp) }
                )
            }
        }

        if (state.items.isEmpty() && loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        } else if (state.items.isEmpty() && error != null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：$error", color = MaterialTheme.colorScheme.error)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { load(reset = true) }) { Text("重试") }
                }
            }
        } else if (state.items.isEmpty() && state.loaded) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("未找到匹配的系列", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.searchQuery.isNotBlank() || state.readStatusFilter != null) {
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = {
                            search = ""
                            state.searchQuery = ""
                            state.readStatusFilter = null
                            load(reset = true)
                        }) { Text("重置筛选") }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                if (resetting) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                if (error != null) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "加载失败：$error",
                            color = MaterialTheme.colorScheme.error,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { load(reset = lastLoadWasReset) }) { Text("重试") }
                    }
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 110.dp),
                    state = state.gridState,
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) {
                    items(state.items, key = { it.id }) { s ->
                        SeriesGridCard(client, s, onOpenSeries)
                    }
                    if (!state.isLast) {
                        item {
                            Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SeriesGridCard(
    client: KomgaClient,
    s: KomgaSeries,
    onOpenSeries: (String, String) -> Unit
) {
    Column(Modifier.clickable { onOpenSeries(s.id, s.title) }) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
        ) {
            AsyncImage(
                model = SecureImage(client.seriesThumbUrl(s.id)),
                contentDescription = s.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (s.booksUnreadCount == 0 && s.booksCount > 0) {
                Icon(
                    Icons.Default.CheckCircle, "已读完",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                )
            }
            if (s.readProgress > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter)
                        .background(Color.White.copy(alpha = 0.25f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(s.readProgress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .background(DavTheme.BrandGradient)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium))
        Text(
            "${s.booksCount} 本" + if (s.booksUnreadCount > 0) " · ${s.booksUnreadCount} 未读" else "",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ---------------- 系列详情 ----------------

@Composable
private fun KomgaSeriesDetail(client: KomgaClient, seriesId: String) {
    val ctx = LocalContext.current
    val imageLoader = LocalImageLoader.current
    var books by remember { mutableStateOf<List<KomgaBook>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var addToListBook by remember { mutableStateOf<KomgaBook?>(null) }
    var listMsg by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var sort by remember(seriesId) {
        mutableStateOf(
            KomgaSortState(
                KomgaBookSort.Updated.field,
                KomgaBookSort.Updated.label,
                KomgaBookSort.Updated.defaultAscending
            )
        )
    }

    LaunchedEffect(seriesId, refreshTick, sort) {
        error = null
        try {
            books = client.seriesBooks(seriesId, sort.query)
        } catch (e: Exception) {
            error = e.message
        }
    }

    // 从阅读器返回：重新读取服务端进度
    OnResume { if (books != null) refreshTick++ }

    // 进入详情后，后台强制联网刷新一次封面并更新加密缓存（列表页仍用缓存展示）
    LaunchedEffect(books?.size) {
        val list = books ?: return@LaunchedEffect
        list.take(30).forEach { b ->
            imageLoader.enqueue(
                ImageRequest.Builder(ctx)
                    .data(SecureImage(client.bookThumbUrl(b.id), refresh = true))
                    .build()
            )
        }
    }

    when {
        error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("加载失败：$error", color = MaterialTheme.colorScheme.error)
        }
        books == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> {
            val list = books!!
            val readCount = list.count { it.readCompleted }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(verticalAlignment = Alignment.Top) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "共 ${list.size} 本 · 已读完 $readCount 本",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (list.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { readCount.toFloat() / list.size },
                                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            listMsg?.let {
                                Spacer(Modifier.height(4.dp))
                                Text(it, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        KomgaSortButton(
                            label = sort.label,
                            ascending = sort.ascending,
                            options = KomgaBookSort.entries.map { it.label to (it.label == sort.label) }
                        ) { index ->
                            val option = KomgaBookSort.entries[index]
                            val same = option.field == sort.field
                            sort = if (same) {
                                sort.copy(ascending = !sort.ascending)
                            } else {
                                KomgaSortState(option.field, option.label, option.defaultAscending)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                items(list, key = { it.id }) { book ->
                    BookRow(
                        client = client,
                        book = book,
                        trailing = {
                            IconButton(onClick = { addToListBook = book }) {
                                Icon(Icons.Default.PlaylistAdd, "添加到阅读列表",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    )
                }
            }
        }
    }

    addToListBook?.let { book ->
        AddToReadListDialog(
            client = client,
            book = book,
            onDismiss = { addToListBook = null },
            onDone = { msg -> listMsg = msg }
        )
    }
}

/** 书籍行：封面 + 标题 + 进度，trailing 插槽放操作按钮 */
@Composable
private fun BookRow(
    client: KomgaClient,
    book: KomgaBook,
    trailing: @Composable () -> Unit = {}
) {
    val ctx = LocalContext.current
    Surface(
        Modifier
            .fillMaxWidth()
            .clickable { startReader(ctx, book.id, book.title, book.readPage, book.seriesTitle) },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = androidx.compose.foundation.BorderStroke(1.dp, davExtra().hairline)
    ) {
        Row(
            Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = SecureImage(client.bookThumbUrl(book.id)),
                contentDescription = book.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(56.dp, 80.dp).clip(RoundedCornerShape(8.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium))
                Spacer(Modifier.height(4.dp))
                val status = when {
                    book.readCompleted -> "已读完"
                    book.inProgress -> "读到第 ${book.readPage} 页 / 共 ${book.pagesCount} 页"
                    else -> "共 ${book.pagesCount} 页 · 未读"
                }
                Text(
                    buildString {
                        append(status)
                        if (book.sizeBytes > 0) append(" · ${formatSize(book.sizeBytes)}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.inProgress && book.pagesCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { book.readPage.toFloat() / book.pagesCount },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            if (book.readCompleted) {
                Icon(Icons.Default.CheckCircle, "已读完",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp))
            }
            trailing()
        }
    }
}

// ---------------- 阅读列表详情 ----------------

@Composable
private fun KomgaReadListDetail(
    client: KomgaClient,
    readListId: String,
    title: String,
    onDeleted: () -> Unit
) {
    var books by remember { mutableStateOf<List<KomgaBook>?>(null) }
    var bookIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(readListId, refreshTick) {
        error = null
        try {
            bookIds = client.readLists().firstOrNull { it.id == readListId }?.bookIds ?: emptyList()
            books = client.readListBooks(readListId)
        } catch (e: Exception) {
            error = e.message
        }
    }

    // 从阅读器返回：重新读取服务端进度
    OnResume { if (books != null) refreshTick++ }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "共 ${books?.size ?: 0} 本",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { confirmDelete = true }) {
                Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("删除列表", color = MaterialTheme.colorScheme.error)
            }
        }
        msg?.let {
            Text(it, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp))
        }

        when {
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("加载失败：$error", color = MaterialTheme.colorScheme.error)
            }
            books == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            books!!.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("列表还是空的，去系列详情页把漫画加进来", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(books!!, key = { it.id }) { book ->
                    BookRow(
                        client = client,
                        book = book,
                        trailing = {
                            IconButton(onClick = {
                                scope.launch {
                                    try {
                                        client.updateReadListBooks(readListId, bookIds - book.id)
                                        msg = "✓ 已移除「${book.title}」"
                                        refreshTick++
                                    } catch (e: Exception) {
                                        msg = "✗ ${e.message}"
                                    }
                                }
                            }) {
                                Icon(Icons.Default.RemoveCircleOutline, "从列表移除",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除阅读列表") },
            text = { Text("确定删除「$title」吗？书籍本身不会被删除。") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try { client.deleteReadList(readListId) } catch (_: Exception) {}
                        confirmDelete = false
                        onDeleted()
                    }
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } }
        )
    }
}

// ---------------- 添加到阅读列表对话框 ----------------

@Composable
private fun AddToReadListDialog(
    client: KomgaClient,
    book: KomgaBook,
    onDismiss: () -> Unit,
    onDone: (String) -> Unit
) {
    var lists by remember { mutableStateOf<List<KomgaReadList>?>(null) }
    var newName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        lists = runCatching { client.readLists() }.getOrDefault(emptyList())
    }

    fun addTo(list: KomgaReadList) {
        scope.launch {
            busy = true
            try {
                client.updateReadListBooks(list.id, (list.bookIds + book.id).distinct())
                onDone("✓ 已加入「${list.name}」")
                onDismiss()
            } catch (e: Exception) {
                err = e.message
            }
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("添加到阅读列表") },
        text = {
            Column {
                err?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                val l = lists
                if (l == null) {
                    Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 280.dp)) {
                        items(l, key = { it.id }) { rl ->
                            val contains = book.id in rl.bookIds
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !contains && !busy) { addTo(rl) }
                                    .padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(rl.name, style = MaterialTheme.typography.bodyLarge)
                                    Text("${rl.bookIds.size} 本", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (contains) {
                                    Text("已在列表", style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            HorizontalDivider(thickness = 0.5.dp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newName, onValueChange = { newName = it },
                            label = { Text("新列表名称") }, singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(
                            enabled = newName.isNotBlank() && !busy,
                            onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        val id = client.createReadList(newName.trim())
                                        client.updateReadListBooks(id, listOf(book.id))
                                        onDone("✓ 已创建「${newName.trim()}」并加入")
                                        onDismiss()
                                    } catch (e: Exception) {
                                        err = e.message
                                    }
                                    busy = false
                                }
                            }
                        ) { Text("新建并添加") }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (!busy) onDismiss() }) { Text("关闭") }
        }
    )
}
