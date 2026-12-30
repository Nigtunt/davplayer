package com.davplayer.app

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.view.View
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import coil.compose.AsyncImage
import coil.compose.LocalImageLoader
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.FormatSize
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { App() }
    }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    Browse("浏览", Icons.Default.Folder),
    Komga("漫画", Icons.Default.MenuBook),
    History("历史", Icons.Default.History),
    Settings("我的", Icons.Default.Settings)
}

fun startPlayer(
    ctx: Context,
    href: String,
    title: String,
    positionMs: Long = 0L,
    subtitleHref: String? = null
) {
    ctx.startActivity(Intent(ctx, PlayerActivity::class.java).apply {
        putExtra(PlayerActivity.EXTRA_HREF, href)
        putExtra(PlayerActivity.EXTRA_TITLE, title)
        putExtra(PlayerActivity.EXTRA_POSITION, positionMs)
        putExtra(PlayerActivity.EXTRA_SUBTITLE_HREF, subtitleHref)
    })
}

fun startVideoDetail(
    ctx: Context,
    href: String,
    title: String,
    positionMs: Long = 0L,
    subtitleHref: String? = null,
    subtitleName: String? = null,
    subtitleSize: Long = 0L,
    size: Long = 0L,
    lastModified: Long = 0L,
    sourceView: View? = null
) {
    val intent = Intent(ctx, VideoDetailActivity::class.java).apply {
        putExtra(VideoDetailActivity.EXTRA_HREF, href)
        putExtra(VideoDetailActivity.EXTRA_TITLE, title)
        putExtra(VideoDetailActivity.EXTRA_POSITION, positionMs)
        putExtra(VideoDetailActivity.EXTRA_SUBTITLE_HREF, subtitleHref)
        putExtra(VideoDetailActivity.EXTRA_SUBTITLE_NAME, subtitleName)
        putExtra(VideoDetailActivity.EXTRA_SUBTITLE_SIZE, subtitleSize)
        putExtra(VideoDetailActivity.EXTRA_SIZE, size)
        putExtra(VideoDetailActivity.EXTRA_LAST_MODIFIED, lastModified)
    }
    val options = if (sourceView != null && sourceView.width > 0 && sourceView.height > 0) {
        ActivityOptionsCompat.makeScaleUpAnimation(
            sourceView,
            0,
            0,
            sourceView.width,
            sourceView.height
        ).toBundle()
    } else null
    ctx.startActivity(intent, options)
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val settings = remember { Settings(ctx) }

    // ---------- 隐私模式：启动先显示计算器，暗码解锁 ----------
    var locked by remember { mutableStateOf(settings.privacyMode) }
    PrivacyGate.locked = locked

    // 整个应用退到后台时重新上锁；应用内切换页面（如进播放器）不会触发
    DisposableEffect(Unit) {
        val app = ctx.applicationContext as? Application
        var started = 1
        val callbacks = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) { started++ }
            override fun onActivityStopped(activity: Activity) {
                started--
                if (started <= 0 && settings.privacyMode) {
                    locked = true
                    // 同步给其它 Activity（此时 MainActivity 已停止，等重组会太晚）
                    PrivacyGate.locked = true
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        }
        app?.registerActivityLifecycleCallbacks(callbacks)
        onDispose { app?.unregisterActivityLifecycleCallbacks(callbacks) }
    }

    if (locked) {
        DavThemeProvider(dark = true) {
            CalculatorScreen(onUnlock = {
                locked = false
                PrivacyGate.locked = false
            })
        }
        return
    }

    var tab by remember { mutableStateOf(Tab.Browse) }
    var sourcesVersion by remember { mutableStateOf(0) }
    var themeMode by remember { mutableStateOf(settings.themeMode) }
    val dark = resolveDark(themeMode)

    // 每个目录各自记住滚动位置：进入子目录再返回上级，停在原来的位置
    val listStates = remember { mutableMapOf<String, LazyListState>() }
    // 浏览页要跳转到的目录（历史长按「跳转到视频目录」）
    var browseTarget by remember { mutableStateOf<String?>(null) }

    // 应用自更新（GitHub Releases）：设置页与启动自动检查共用一份状态
    val update = remember { UpdateState() }
    val currentVersion = remember { Updater.currentVersion(ctx) }
    LaunchedEffect(Unit) {
        if (settings.videoSyncPath.isNotBlank()) {
            VideoSyncManager.syncInBackground(ctx, immediate = true)
        }
        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val last = sp.getLong("lastUpdateCheck", 0L)
        if (System.currentTimeMillis() - last > 24 * 3600_000L) {
            sp.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
            update.check(ctx)
            // 「稍后」跳过过的版本不重复弹
            if (sp.getString("skippedUpdateVersion", null) == update.info?.version) {
                update.info = null
            }
        }
    }

    fun jumpToVideoDir(href: String) {
        val filePath = davPathOf(href)
        val targetKey = canonicalVideoKey(filePath)
        fun matchRootLength(s: DavSource): Int? {
            val root = runCatching { webDavRootPath(s.url) }.getOrNull() ?: return null
            if (filePath.startsWith(root)) return root.length
            val rk = canonicalVideoKey(root)
            return if (rk.isNotEmpty() && (rk == "/" || targetKey == rk || targetKey.startsWith("$rk/"))) rk.length else null
        }
        // 优先保留当前已选中的源（例如内网/远程共用相同的 /dav/ 目录结构）
        val active = settings.activeSource()
        if (active == null || matchRootLength(active) == null) {
            val match = settings.getSources()
                .mapNotNull { s -> matchRootLength(s)?.let { s to it } }
                .maxByOrNull { it.second }
                ?.first
            if (match != null && match.id != settings.activeSourceId) {
                settings.activeSourceId = match.id
                sourcesVersion++
            }
        }
        browseTarget = parentDirOf(filePath)
        tab = Tab.Browse
    }

    DavThemeProvider(dark) {
        DavSharedTransitionHost {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = { PulseBottomBar(tab) { tab = it } }
            ) { padding ->
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = {
                        fadeIn(tween(MotionTokens.FadeInMs)) togetherWith
                            fadeOut(tween(MotionTokens.FadeOutMs))
                    },
                    label = "tabTransition",
                    modifier = Modifier.padding(padding).fillMaxSize()
                ) { activeTab ->
                    CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
                        when (activeTab) {
                            Tab.Browse -> BrowseScreen(
                                settings = settings,
                                sourcesVersion = sourcesVersion,
                                listStates = listStates,
                                targetPath = browseTarget,
                                onTargetConsumed = { browseTarget = null }
                            )
                            Tab.Komga -> KomgaScreen(
                                settings = settings,
                                dark = dark,
                                onToggleTheme = {
                                    themeMode = if (dark) "light" else "dark"
                                    settings.themeMode = themeMode
                                }
                            )
                            Tab.History -> HistoryScreen(onJumpToDir = { jumpToVideoDir(it) })
                            Tab.Settings -> SettingsScreen(
                                settings,
                                onChanged = { sourcesVersion++ },
                                themeMode = themeMode,
                                onThemeChange = { themeMode = it },
                                update = update
                            )
                        }
                    }
                }
            }
        }

        // 启动时/设置页里发现新版本，统一在这里弹
        if (update.info != null) {
            UpdateDialog(
                state = update,
                currentVersion = currentVersion,
                onDismiss = {
                    ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
                        .edit().putString("skippedUpdateVersion", update.info?.version).apply()
                    update.info = null
                }
            )
        }
    }
}

/** 底部导航：光学毛玻璃悬浮栏 + 物理按压缩放 + 选中主色胶囊 */
@Composable
private fun PulseBottomBar(tab: Tab, onSelect: (Tab) -> Unit) {
    val extra = davExtra()
    GlassSurface(
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        style = GlassStyle.FLOATING_BAR,
        dark = extra.isDark,
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (extra.isDark) 0.dp else 10.dp,
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                ambientColor = Color(0x120F172A),
                spotColor = Color(0x120F172A)
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(60.dp)
        ) {
            Tab.entries.forEach { t ->
                val selected = tab == t
                val color = if (selected) MaterialTheme.colorScheme.primary else extra.textMuted
                val pillScale by animateFloatAsState(
                    targetValue = if (selected) 1f else 0.88f,
                    animationSpec = MotionTokens.SnappyFloatSpec,
                    label = "navPillScale"
                )
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                            onSelect(t)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .graphicsLayer {
                                scaleX = pillScale
                                scaleY = pillScale
                            }
                            .clip(CircleShape)
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                else Color.Transparent
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(t.icon, t.label, tint = color, modifier = Modifier.size(19.dp))
                    }
                    Text(
                        t.label,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = color
                    )
                }
            }
        }
    }
}

/** 筛选胶囊：白底细描边，选中主色，支持物理按压缩放与等宽数字计数 */
@Composable
fun PulseChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val extra = davExtra()
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else extra.pill)
            .border(1.dp, if (selected) Color.Transparent else extra.hairline, RoundedCornerShape(50))
            .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            style = tnumStyle(
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
            )
        )
    }
}

// ==================== 浏览 ====================

private enum class BrowseFilter(val label: String) {
    All("全部"), Folder("文件夹"), Video("视频"), Subtitle("字幕")
}

private enum class BrowseSort(val label: String) {
    Name("名称"), Size("大小"), Modified("时间")
}

private fun sortDavEntries(list: List<DavEntry>, mode: String): List<DavEntry> = when {
    mode.equals(BrowseSort.Size.name, true) -> list.sortedByDescending { it.size }
    mode.equals(BrowseSort.Modified.name, true) -> list.sortedByDescending { it.lastModified }
    else -> list.sortedBy { it.name.lowercase() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowseScreen(
    settings: Settings,
    sourcesVersion: Int,
    listStates: MutableMap<String, LazyListState>,
    targetPath: String? = null,
    onTargetConsumed: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val hostView = LocalView.current
    val historyStore = remember { HistoryStore(ctx) }

    val sources = remember(sourcesVersion) { settings.getSources() }
    var activeId by remember(sourcesVersion) { mutableStateOf(settings.activeSource()?.id) }
    val source = sources.firstOrNull { it.id == activeId } ?: sources.firstOrNull()

    if (source == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("请先在「我的」中添加并保存 WebDAV 源", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }

    val client = remember(source.id) { WebDavClient(source.url, source.user, source.pass) }

    val stack = remember(source.id) {
        // 重建从根目录到上次目录的完整路径链，保证「回上级/回主目录」可用
        mutableStateListOf<String>().apply {
            addAll(buildPathChain(client.rootPath, settings.lastPath))
        }
    }
    // 防御快速连点返回：即使状态列表短暂为空也不要 last() 崩溃
    val path = stack.lastOrNull() ?: client.rootPath
    LaunchedEffect(stack.isEmpty()) {
        if (stack.isEmpty()) stack.add(client.rootPath)
    }

    // 目录列表内存缓存：返回上级/重进目录直接用缓存，不重新请求
    val listCache = remember(source.id) { mutableMapOf<String, List<DavEntry>>() }

    // 目录内容按 path 记忆：切目录时立刻用该目录的缓存值（未缓存则为空），
    // 避免拿上一个目录的列表去布局新的滚动状态，把记录的位置挤掉
    var entries by remember(path) { mutableStateOf(listCache[path]) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var loading by remember(path) { mutableStateOf(listCache[path] == null) }
    var refreshTick by remember(source.id) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    // 文件操作：左滑显示删除/移动，移动目标目录会记住上次位置
    var deleteTarget by remember { mutableStateOf<DavEntry?>(null) }
    var moveTarget by remember { mutableStateOf<DavEntry?>(null) }
    var actionBusy by remember { mutableStateOf(false) }
    var actionError by remember { mutableStateOf<String?>(null) }
    var actionTarget by remember { mutableStateOf<DavEntry?>(null) }
    var infoTarget by remember { mutableStateOf<DavEntry?>(null) }
    var filter by remember { mutableStateOf(BrowseFilter.All) }
    var gridView by remember { mutableStateOf(settings.browseGridView) }
    var sortMode by remember { mutableStateOf(settings.browseSortMode) }
    val clipboard = LocalClipboardManager.current

    // 每个目录一份独立的滚动状态：进入子目录再返回上级，自动回到离开时的位置
    val listState = listStates.getOrPut(path) { LazyListState() }

    // 历史长按「跳转到视频目录」：重建路径链并切到目标目录
    LaunchedEffect(targetPath) {
        val target = targetPath ?: return@LaunchedEffect
        val chain = buildPathChain(client.rootPath, target)
        if (stack.toList() != chain) {
            stack.clear()
            stack.addAll(chain)
        }
        onTargetConsumed()
    }

    // 从播放器返回时单独刷新封面（播放中可能刚生成了封面）
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(path, refreshTick) {
        val cached = listCache[path]
        if (cached != null) {
            entries = cached
            error = null
            loading = false
            settings.lastPath = path
            return@LaunchedEffect
        }
        loading = true; error = null
        try {
            val list = client.list(path)
            listCache[path] = list
            entries = list
            settings.lastPath = path
        } catch (e: Exception) {
            error = e.message ?: "加载失败"
            entries = null
        }
        loading = false
    }

    // 视频行进度：整目录一次读入，按规范化路径匹配（跨端同步后自动刷新）
    val syncRev = VideoSyncManager.revision
    val historyMap = remember(resumeTick, syncRev, path) {
        historyStore.list()
            .mapNotNull { item ->
                val key = canonicalVideoKey(item.href)
                if (key.isEmpty()) null else key to item
            }
            .toMap()
    }

    BackHandler(enabled = stack.size > 1) {
        if (stack.size > 1) stack.removeAt(stack.size - 1)
    }

    val visibleEntries = entries.orEmpty()
    val sortedFiles = sortDavEntries(visibleEntries.filterNot { it.isDir }, sortMode)
    val folders = sortDavEntries(visibleEntries.filter { it.isDir }, sortMode)
    val videos = sortedFiles.filter { isVideoFile(it.name) }
    val subtitles = sortedFiles.filter { isSubtitleFile(it.name) }
    val counts = mapOf(
        BrowseFilter.All to visibleEntries.size,
        BrowseFilter.Folder to folders.size,
        BrowseFilter.Video to videos.size,
        BrowseFilter.Subtitle to subtitles.size
    )
    val filesForFilter = when (filter) {
        BrowseFilter.Folder -> emptyList()
        BrowseFilter.Video -> videos
        BrowseFilter.Subtitle -> subtitles
        BrowseFilter.All -> sortedFiles
    }
    val status = when {
        loading -> "加载中" to Color(0xFFD97706)
        error != null -> "未连接" to Color(0xFFDC2626)
        else -> "已连接" to Color(0xFF16A34A)
    }
    val sortEnum = BrowseSort.entries.firstOrNull { it.name.equals(sortMode, true) } ?: BrowseSort.Name
    val openFolder: (DavEntry) -> Unit = { folder ->
        stack.add(if (folder.href.endsWith("/")) folder.href else folder.href + "/")
    }
    val openFileEntry: (DavEntry) -> Unit = { entry ->
        if (isVideoFile(entry.name)) {
            scope.launch {
                val pos = HistoryStore(ctx).get(entry.href)?.positionMs ?: 0L
                val base = entry.name.substringBeforeLast('.').lowercase()
                val subtitle = subtitles.firstOrNull {
                    it.name.substringBeforeLast('.').lowercase() == base
                }
                startVideoDetail(
                    ctx = ctx,
                    href = entry.href,
                    title = entry.name,
                    positionMs = pos,
                    subtitleHref = subtitle?.href,
                    subtitleName = subtitle?.name,
                    subtitleSize = subtitle?.size ?: 0L,
                    size = entry.size,
                    lastModified = entry.lastModified,
                    sourceView = hostView
                )
            }
        } else if (isSubtitleFile(entry.name)) {
            actionTarget = entry
        } else {
            val ext = entry.name.substringAfterLast('.', "").uppercase().ifBlank { "未知格式" }
            Toast.makeText(ctx, "$ext 文件暂不支持打开", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        ModernBrowseHeader(
            sourceName = source.name,
            sources = sources,
            onSwitchSource = { s ->
                settings.activeSourceId = s.id
                activeId = s.id
            },
            crumbs = davBreadcrumbs(client.rootPath, path),
            onCrumb = { crumb ->
                val chain = buildPathChain(client.rootPath, crumb.path)
                if (chain != stack.toList()) {
                    stack.clear()
                    stack.addAll(chain)
                }
            },
            canBack = stack.size > 1,
            onBack = { if (stack.size > 1) stack.removeAt(stack.size - 1) },
            filter = filter,
            onFilter = { filter = it },
            counts = counts,
            gridView = gridView,
            onToggleView = {
                gridView = !gridView
                settings.browseGridView = gridView
            },
            sortLabel = sortEnum.label,
            onSort = {
                val next = BrowseSort.entries[(sortEnum.ordinal + 1) % BrowseSort.entries.size]
                sortMode = next.name
                settings.browseSortMode = next.name
                Toast.makeText(ctx, "排序：${next.label}", Toast.LENGTH_SHORT).show()
            },
            onRefresh = { listCache.remove(path); refreshTick++ },
            statusText = status.first,
            statusColor = status.second
        )

        when {
            loading -> BrowseShimmerPlaceholder(
                gridView = gridView,
                modifier = Modifier.fillMaxSize()
            )
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：$error", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { refreshTick++ }) { Text("重试") }
                }
            }
            visibleEntries.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("空目录", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            folders.isEmpty() && filesForFilter.isEmpty() -> Box(
                Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Text("没有匹配内容", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    if (filter == BrowseFilter.All || filter == BrowseFilter.Folder) {
                        item {
                            BrowseSectionTitle(
                                title = "文件夹",
                                count = folders.size,
                                trailing = if (filter == BrowseFilter.Folder) "名称" else null
                            )
                        }
                        if (gridView) {
                            itemsIndexed(
                                folders.chunked(2),
                                key = { _, row -> row.joinToString("|") { it.href } }
                            ) { idx, row ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .animateItem(placementSpec = MotionTokens.ListPlacementSpec)
                                        .staggeredListEntrance(idx, resetKey = path)
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    row.forEach { folder ->
                                        FolderGridCard(
                                            entry = folder,
                                            modifier = Modifier.weight(1f),
                                            onClick = { openFolder(folder) },
                                            onMore = { actionTarget = folder }
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        } else {
                            itemsIndexed(folders, key = { _, item -> item.href }) { idx, folder ->
                                Box(
                                    Modifier
                                        .animateItem(placementSpec = MotionTokens.ListPlacementSpec)
                                        .staggeredListEntrance(idx, resetKey = path)
                                ) {
                                    FolderListCard(
                                        entry = folder,
                                        onClick = { openFolder(folder) },
                                        onMore = { actionTarget = folder }
                                    )
                                }
                            }
                        }
                    }

                    if (filter != BrowseFilter.Folder && filesForFilter.isNotEmpty()) {
                        item {
                            BrowseSectionTitle(
                                title = when (filter) {
                                    BrowseFilter.Video -> "视频"
                                    BrowseFilter.Subtitle -> "字幕"
                                    else -> "文件"
                                },
                                count = filesForFilter.size
                            )
                        }
                        if (gridView) {
                            itemsIndexed(
                                filesForFilter.chunked(2),
                                key = { _, row -> row.joinToString("|") { it.href } }
                            ) { idx, row ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .animateItem(placementSpec = MotionTokens.ListPlacementSpec)
                                        .staggeredListEntrance(idx + folders.size / 2, resetKey = path)
                                        .padding(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    row.forEach { entry ->
                                        if (isVideoFile(entry.name)) {
                                            VideoGridCard(
                                                entry = entry,
                                                history = historyMap[canonicalVideoKey(entry.href)],
                                                historyStore = historyStore,
                                                resumeTick = resumeTick,
                                                modifier = Modifier.weight(1f),
                                                onClick = { openFileEntry(entry) },
                                                onMore = { actionTarget = entry }
                                            )
                                        } else {
                                            SubtitleGridCard(
                                                entry = entry,
                                                modifier = Modifier.weight(1f),
                                                onClick = { openFileEntry(entry) },
                                                onMore = { actionTarget = entry }
                                            )
                                        }
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        } else {
                            itemsIndexed(filesForFilter, key = { _, item -> item.href }) { idx, entry ->
                                Box(
                                    Modifier
                                        .animateItem(placementSpec = MotionTokens.ListPlacementSpec)
                                        .staggeredListEntrance(idx + folders.size, resetKey = path)
                                ) {
                                    SwipeableBrowseRow(
                                        entry = entry,
                                        history = historyMap[canonicalVideoKey(entry.href)],
                                        historyStore = historyStore,
                                        resumeTick = resumeTick,
                                        onClick = { openFileEntry(entry) },
                                        onMore = { actionTarget = entry },
                                        onDelete = { deleteTarget = entry },
                                        onMove = { moveTarget = entry }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { if (!actionBusy) deleteTarget = null },
            title = { Text("删除文件") },
            text = { Text("确定删除「${target.name}」？删除后无法恢复。") },
            confirmButton = {
                TextButton(
                    enabled = !actionBusy,
                    onClick = {
                        actionBusy = true
                        scope.launch {
                            runCatching { client.delete(target.href) }
                                .onSuccess {
                                    deleteTarget = null
                                    listCache.remove(path)
                                    entries = entries?.filterNot { it.href == target.href }
                                    refreshTick++
                                }
                                .onFailure {
                                    actionError = it.message ?: "删除失败"
                                    deleteTarget = null
                                }
                            actionBusy = false
                        }
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(enabled = !actionBusy, onClick = { deleteTarget = null }) { Text("取消") }
            }
        )
    }

    moveTarget?.let { target ->
        val initial = settings.lastMovePath(source.id)
            ?.takeIf { it.startsWith(client.rootPath) }
            ?: davParentPath(target.href)
        MoveFileDialog(
            client = client,
            entry = target,
            initialPath = initial,
            rootPath = client.rootPath,
            busy = actionBusy,
            onDismiss = { if (!actionBusy) moveTarget = null },
            onFolderCreated = { createdParent -> listCache.remove(createdParent) },
            onPick = { dir ->
                actionBusy = true
                scope.launch {
                    runCatching { client.move(target.href, davTargetPath(dir, target)) }
                        .onSuccess {
                            settings.setLastMovePath(source.id, dir)
                            moveTarget = null
                            listCache.remove(path)
                            listCache.remove(dir)
                            entries = entries?.filterNot { it.href == target.href }
                            refreshTick++
                        }
                        .onFailure {
                            actionError = it.message ?: "移动失败"
                            moveTarget = null
                        }
                    actionBusy = false
                }
            }
        )
    }

    actionError?.let { message ->
        AlertDialog(
            onDismissRequest = { actionError = null },
            title = { Text("操作失败") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { actionError = null }) { Text("好") } }
        )
    }

    actionTarget?.let { target ->
        ModalBottomSheet(onDismissRequest = { actionTarget = null }) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .dialogPopIn()
                    .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            when {
                                target.isDir -> Icons.Default.Folder
                                isSubtitleFile(target.name) -> Icons.Default.Subtitles
                                else -> Icons.Default.PlayArrow
                            },
                            null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            target.name,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            buildString {
                                if (target.isDir) append("文件夹")
                                else if (isSubtitleFile(target.name)) append("字幕")
                                else append("视频")
                                if (!target.isDir && target.size > 0) append(" · ${formatSize(target.size)}")
                            },
                            fontSize = 10.sp,
                            color = davExtra().textMuted
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (target.isDir) {
                    SheetActionRow(Icons.Default.Folder, "打开") {
                        actionTarget = null
                        openFolder(target)
                    }
                } else if (isVideoFile(target.name)) {
                    SheetActionRow(Icons.Default.PlayArrow, "播放", MaterialTheme.colorScheme.primary) {
                        actionTarget = null
                        scope.launch {
                            val pos = historyStore.get(target.href)?.positionMs ?: 0L
                            val base = target.name.substringBeforeLast('.').lowercase()
                            val subtitle = subtitles.firstOrNull {
                                it.name.substringBeforeLast('.').lowercase() == base
                            }
                            startVideoDetail(
                                ctx = ctx,
                                href = target.href,
                                title = target.name,
                                positionMs = pos,
                                subtitleHref = subtitle?.href,
                                subtitleName = subtitle?.name,
                                subtitleSize = subtitle?.size ?: 0L,
                                size = target.size,
                                lastModified = target.lastModified
                            )
                        }
                    }
                }
                SheetActionRow(Icons.Default.ContentCopy, "复制直链") {
                    clipboard.setText(AnnotatedString(client.fileUrl(target.href)))
                    Toast.makeText(ctx, "已复制直链", Toast.LENGTH_SHORT).show()
                    actionTarget = null
                }
                SheetActionRow(Icons.Default.Info, if (target.isDir) "文件夹信息" else "文件信息") {
                    actionTarget = null
                    infoTarget = target
                }
                SheetActionRow(Icons.Default.Edit, if (target.isDir) "移动文件夹" else "移动文件") {
                    actionTarget = null
                    moveTarget = target
                }
                if (!target.isDir) {
                    SheetActionRow(Icons.Default.Delete, "删除", MaterialTheme.colorScheme.error) {
                        actionTarget = null
                        deleteTarget = target
                    }
                }
            }
        }
    }

    infoTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { infoTarget = null },
            title = { Text("文件信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    InfoLine("名称", target.name)
                    InfoLine("路径", target.href)
                    InfoLine(
                        "类型",
                        when {
                            target.isDir -> "文件夹"
                            isSubtitleFile(target.name) -> "字幕"
                            else -> "视频"
                        }
                    )
                    if (!target.isDir) InfoLine("大小", formatSize(target.size))
                    formatDavModified(target.lastModified)?.let { InfoLine("修改时间", it) }
                }
            },
            confirmButton = { TextButton(onClick = { infoTarget = null }) { Text("关闭") } }
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    label: String,
    color: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = color)
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(
            label,
            fontSize = 11.sp,
            color = davExtra().textMuted,
            modifier = Modifier.width(56.dp)
        )
        Text(value, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun ModernBrowseHeader(
    sourceName: String,
    sources: List<DavSource>,
    onSwitchSource: (DavSource) -> Unit,
    crumbs: List<DavBreadcrumb>,
    onCrumb: (DavBreadcrumb) -> Unit,
    canBack: Boolean,
    onBack: () -> Unit,
    filter: BrowseFilter,
    onFilter: (BrowseFilter) -> Unit,
    counts: Map<BrowseFilter, Int>,
    gridView: Boolean,
    onToggleView: () -> Unit,
    sortLabel: String,
    onSort: () -> Unit,
    onRefresh: () -> Unit,
    statusText: String,
    statusColor: Color
) {
    var sourceMenuOpen by remember { mutableStateOf(false) }
    val extra = davExtra()

    GlassSurface(
        shape = RectangleShape,
        style = GlassStyle.FLOATING_BAR,
        dark = extra.isDark,
        modifier = Modifier.fillMaxWidth()
    ) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HeaderCircleButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                description = "上级目录",
                enabled = canBack,
                onClick = onBack
            )
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .border(1.dp, extra.hairline, RoundedCornerShape(11.dp))
                        .pressScaleClickable(pressedScale = MotionTokens.PressScaleCard) { sourceMenuOpen = true }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Storage, null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        sourceName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (statusText == "加载中") {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            color = statusColor,
                            strokeWidth = 1.5.dp
                        )
                    } else {
                        Box(Modifier.size(6.dp).clip(CircleShape).background(statusColor))
                    }
                    Spacer(Modifier.width(3.dp))
                    Icon(
                        Icons.Default.ArrowDropDown, "切换 WebDAV 库",
                        tint = extra.textMuted,
                        modifier = Modifier.size(19.dp)
                    )
                }
                DropdownMenu(
                    expanded = sourceMenuOpen,
                    onDismissRequest = { sourceMenuOpen = false }
                ) {
                    sources.forEach { s ->
                        DropdownMenuItem(
                            text = { Text(if (s.name == sourceName) "✓ ${s.name}" else s.name) },
                            onClick = {
                                sourceMenuOpen = false
                                onSwitchSource(s)
                            }
                        )
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                HeaderIconButton(
                    icon = if (gridView) Icons.Default.ViewList else Icons.Default.GridView,
                    description = if (gridView) "切换列表" else "切换图标",
                    onClick = onToggleView
                )
                HeaderIconButton(
                    icon = when (sortLabel) {
                        "大小" -> Icons.Default.FormatSize
                        "时间" -> Icons.Default.Schedule
                        else -> Icons.Default.SortByAlpha
                    },
                    description = "排序：$sortLabel",
                    onClick = onSort
                )
                HeaderIconButton(
                    icon = Icons.Default.Refresh,
                    description = "刷新",
                    onClick = onRefresh
                )
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            crumbs.forEachIndexed { index, crumb ->
                val active = index == crumbs.lastIndex
                Row(
                    Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (active) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surface
                        )
                        .clickable { onCrumb(crumb) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (index == 0) {
                        Icon(
                            Icons.Default.Home, null,
                            tint = if (active) MaterialTheme.colorScheme.primary else extra.textMuted,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(
                        crumb.label,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                if (index < crumbs.lastIndex) {
                    Text("›", fontSize = 11.sp, color = extra.textMuted)
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            BrowseFilter.entries.forEach { item ->
                PulseChip("${item.label} ${counts[item] ?: 0}", filter == item) { onFilter(item) }
            }
        }
    }
    }
}

@Composable
private fun HeaderCircleButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val extra = davExtra()
    Box(
        Modifier
            .size(40.dp)
            .shadow(
                elevation = if (extra.isDark) 0.dp else 2.dp,
                shape = CircleShape,
                ambientColor = Color(0x0A101828)
            )
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, extra.hairline, CircleShape)
            .pressScaleClickable(
                enabled = enabled,
                pressedScale = MotionTokens.PressScaleCompact,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon, description,
            tint = if (enabled) MaterialTheme.colorScheme.onSurface else davExtra().textMuted.copy(alpha = 0.4f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit
) {
    HeaderCircleButton(icon, description, onClick = onClick)
}

@Composable
private fun BrowseSectionTitle(
    title: String,
    count: Int,
    trailing: String? = null
) {
    val extra = davExtra()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(14.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary))
        Spacer(Modifier.width(7.dp))
        Text(
            title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text("  $count", style = tnumStyle(fontSize = 11.sp, color = extra.textMuted))
        if (trailing != null) {
            Spacer(Modifier.weight(1f))
            Text(trailing, fontSize = 10.sp, color = extra.textMuted)
        }
    }
}

/** 视频/字幕文件卡片：白色微浮卡片，信息按标题、标签、进度分层 */
@Composable
private fun BrowseRow(
    entry: DavEntry,
    history: HistoryItem?,
    historyStore: HistoryStore,
    resumeTick: Int,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val extra = davExtra()
    val isVideo = isVideoFile(entry.name)
    val isSubtitle = isSubtitleFile(entry.name)
    val isOther = !isVideo && !isSubtitle
    val meta = if (isVideo) parseVideoMeta(entry.name) else VideoMeta()
    val coverWidth = 96.dp
    val coverHeight = 58.dp
    val contentHeight = 64.dp

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .shadow(
                elevation = if (extra.isDark) 0.dp else 2.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color(0x0A101828)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, extra.hairline, RoundedCornerShape(16.dp))
            .pressScaleClickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .size(coverWidth, coverHeight)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (isSubtitle || isOther) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainer
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isSubtitle || isOther) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        if (isSubtitle) Icons.Default.Subtitles else Icons.Default.InsertDriveFile,
                        null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    if (isOther) {
                        Text(
                            entry.name.substringAfterLast('.', "").uppercase().ifBlank { "FILE" },
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                }
            } else {
                FileCover(historyStore, entry.href, resumeTick, Modifier.fillMaxSize())
                meta.labels.firstOrNull()?.let { label ->
                    VideoSpecBadge(
                        label = label,
                        onMediaOverlay = true,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                    )
                }
                val progress = history?.progress ?: 0f
                if (progress > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .align(Alignment.BottomCenter)
                            .background(Color.White.copy(alpha = 0.3f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(DavTheme.BrandGradient)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f).height(contentHeight)) {
            Text(
                entry.name,
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isSubtitle -> Text(
                        entry.name.substringAfterLast('.', "").uppercase().ifBlank { "字幕" },
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    isOther -> Text(
                        entry.name.substringAfterLast('.', "").uppercase().ifBlank { "FILE" },
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    else -> meta.labels.take(2).forEach { label ->
                        Text(
                            label,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(
                    buildString {
                        append(formatSize(entry.size))
                        formatDavModified(entry.lastModified)?.let { append(" · $it") }
                    },
                    style = tnumStyle(fontSize = 9.sp, color = extra.textMuted),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!isSubtitle && !isOther) {
                    history?.let {
                        Text(
                            "看到 ${formatMs(it.positionMs)}",
                            style = tnumStyle(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                color = DavTheme.Coral
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        IconButton(onClick = onMore, modifier = Modifier.size(26.dp)) {
            Icon(
                Icons.Default.MoreVert, "更多",
                tint = extra.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun FolderListCard(
    entry: DavEntry,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val extra = davExtra()
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .shadow(
                elevation = if (extra.isDark) 0.dp else 2.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color(0x0A101828)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, extra.hairline, RoundedCornerShape(16.dp))
            .pressScaleClickable(onClick = onClick)
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(
            Modifier.weight(1f).height(64.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                entry.name,
                fontSize = 12.sp,
                lineHeight = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "文件夹${formatDavModified(entry.lastModified)?.let { " · $it" } ?: ""}",
                fontSize = 9.sp,
                color = extra.textMuted,
                maxLines = 1
            )
        }
        IconButton(onClick = onMore, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Default.MoreVert, "更多", tint = extra.textMuted, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun FolderGridCard(
    entry: DavEntry,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val extra = davExtra()
    Column(
        modifier
            .shadow(
                elevation = if (extra.isDark) 0.dp else 2.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color(0x0A101828)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, extra.hairline, RoundedCornerShape(16.dp))
            .pressScaleClickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(21.dp))
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onMore, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.MoreVert, "更多", tint = extra.textMuted, modifier = Modifier.size(17.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            entry.name,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            formatDavModified(entry.lastModified) ?: "文件夹",
            fontSize = 10.sp,
            color = extra.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun VideoGridCard(
    entry: DavEntry,
    history: HistoryItem?,
    historyStore: HistoryStore,
    resumeTick: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val extra = davExtra()
    val meta = parseVideoMeta(entry.name)
    Column(
        modifier
            .shadow(
                elevation = if (extra.isDark) 0.dp else 2.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color(0x0A101828)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, extra.hairline, RoundedCornerShape(16.dp))
            .pressScaleClickable(onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(MaterialTheme.colorScheme.surfaceContainer)
        ) {
            FileCover(historyStore, entry.href, resumeTick, Modifier.fillMaxSize())
            meta.labels.firstOrNull()?.let { label ->
                VideoSpecBadge(
                    label = label,
                    onMediaOverlay = true,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                )
            }
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .clickable(onClick = onMore),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.MoreVert, "更多", tint = Color.White, modifier = Modifier.size(16.dp))
            }
            val progress = history?.progress ?: 0f
            if (progress > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.BottomCenter)
                        .background(Color.White.copy(alpha = 0.28f))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(DavTheme.BrandGradient)
                    )
                }
            }
        }
        Column(Modifier.padding(9.dp)) {
            Text(
                entry.name,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(5.dp))
            Text(
                buildString {
                    append(formatSize(entry.size))
                    meta.resolution?.let { append(" · $it") }
                },
                style = tnumStyle(fontSize = 9.sp, color = extra.textMuted),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SubtitleGridCard(
    entry: DavEntry,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onMore: () -> Unit
) {
    val extra = davExtra()
    val isSubtitle = isSubtitleFile(entry.name)
    Column(
        modifier
            .shadow(
                elevation = if (extra.isDark) 0.dp else 2.dp,
                shape = RoundedCornerShape(16.dp),
                ambientColor = Color(0x0A101828)
            )
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, extra.hairline, RoundedCornerShape(16.dp))
            .pressScaleClickable(onClick = onClick)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    if (isSubtitle) Icons.Default.Subtitles else Icons.Default.InsertDriveFile, null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onMore, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.MoreVert, "更多", tint = extra.textMuted, modifier = Modifier.size(17.dp))
            }
        }
        Spacer(Modifier.height(9.dp))
        Text(
            entry.name,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "${entry.name.substringAfterLast('.', "").uppercase().ifBlank { if (isSubtitle) "字幕" else "文件" }} · ${formatSize(entry.size)}",
            fontSize = 9.sp,
            color = extra.textMuted,
            maxLines = 1
        )
    }
}

@Composable
private fun SwipeableBrowseRow(
    entry: DavEntry,
    history: HistoryItem?,
    historyStore: HistoryStore,
    resumeTick: Int,
    onClick: () -> Unit,
    onMore: () -> Unit,
    onDelete: () -> Unit,
    onMove: () -> Unit
) {
    if (entry.isDir) {
        BrowseRow(entry, history, historyStore, resumeTick, onClick, onMore)
        return
    }

    val actionWidth = 152.dp
    val actionWidthPx = with(LocalDensity.current) { actionWidth.toPx() }
    var dragOffset by remember(entry.href) { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()

    fun settle(target: Float) {
        scope.launch {
            animate(dragOffset, target, animationSpec = tween(180)) { value, _ ->
                dragOffset = value
            }
        }
    }

    Box(Modifier.fillMaxWidth().clipToBounds()) {
        Row(
            Modifier
                .matchParentSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SwipeAction("删除", MaterialTheme.colorScheme.error) {
                settle(0f)
                onDelete()
            }
            SwipeAction("移动", MaterialTheme.colorScheme.primary) {
                settle(0f)
                onMove()
            }
        }

        Box(
            Modifier
                .offset { IntOffset(dragOffset.roundToInt(), 0) }
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(entry.href) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            settle(if (dragOffset < -actionWidthPx / 2f) -actionWidthPx else 0f)
                        },
                        onDragCancel = { settle(0f) },
                        onHorizontalDrag = { change, dragAmount ->
                            // 只处理左滑；右滑关闭已展开的行时也允许回弹
                            if (dragOffset < 0f || dragAmount < 0f) {
                                change.consume()
                                dragOffset = (dragOffset + dragAmount)
                                    .coerceIn(-actionWidthPx, 0f)
                            }
                        }
                    )
                }
        ) {
            BrowseRow(
                entry = entry,
                history = history,
                historyStore = historyStore,
                resumeTick = resumeTick,
                onClick = {
                    if (dragOffset < -1f) settle(0f) else onClick()
                },
                onMore = onMore
            )
        }
    }
}

@Composable
private fun SwipeAction(label: String, color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .width(64.dp)
            .fillMaxHeight()
            .padding(vertical = 8.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MoveFileDialog(
    client: WebDavClient,
    entry: DavEntry,
    initialPath: String,
    rootPath: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onFolderCreated: (String) -> Unit = {},
    onPick: (String) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember(entry.href, initialPath) { mutableStateOf(initialPath) }
    var dirs by remember { mutableStateOf<List<DavEntry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var showCreateFolder by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }

    LaunchedEffect(path, reload) {
        dirs = null
        error = null
        runCatching { client.list(path).filter { it.isDir } }
            .onSuccess { dirs = it }
            .onFailure { error = it.message ?: "加载失败" }
    }

    val atRoot = path.trimEnd('/') == rootPath.trimEnd('/')
    val crumbs = davBreadcrumbs(rootPath, path)
    AlertDialog(
        onDismissRequest = { if (!busy && !creating) onDismiss() },
        title = { Text(if (entry.isDir) "移动文件夹" else "移动文件") },
        text = {
            Column(Modifier.fillMaxWidth().height(380.dp)) {
                Text(
                    entry.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    crumbs.forEachIndexed { index, crumb ->
                        Text(
                            crumb.label,
                            fontSize = 12.sp,
                            color = if (index == crumbs.lastIndex) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .clickable { path = crumb.path }
                                .padding(horizontal = 2.dp, vertical = 5.dp)
                        )
                        if (index < crumbs.lastIndex) {
                            Text(
                                ">",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            val parent = davParentPath(path)
                            path = if (parent.startsWith(rootPath)) parent else rootPath
                        },
                        enabled = !atRoot && !busy
                    ) {
                        Text("↑ 上级")
                    }
                    TextButton(
                        onClick = {
                            newFolderName = ""
                            createError = null
                            showCreateFolder = true
                        },
                        enabled = !busy
                    ) {
                        Icon(
                            Icons.Rounded.CreateNewFolder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("新建文件夹")
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { reload++ }, enabled = !busy) { Text("刷新") }
                }
                HorizontalDivider(color = davExtra().hairline)
                val currentDirs = dirs?.filterNot { dir ->
                    // 文件夹不能移动到自身或其子目录里
                    entry.isDir && (
                        dir.href.trimEnd('/') == entry.href.trimEnd('/') ||
                            dir.href.trimEnd('/').startsWith(entry.href.trimEnd('/') + "/")
                        )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when {
                        error != null -> Column(
                            Modifier.fillMaxSize().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                "加载失败：$error",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = { reload++ }) { Text("重试") }
                        }
                        currentDirs == null -> Box(
                            Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) { CircularProgressIndicator() }
                        currentDirs.isEmpty() -> Box(
                            Modifier.fillMaxSize().padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "没有可移动到的子文件夹，可以直接移动到这里或点「新建文件夹」",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        else -> {
                            LazyColumn(Modifier.fillMaxSize()) {
                                items(currentDirs, key = { it.href }) { dir ->
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                path = if (dir.href.endsWith("/")) dir.href else dir.href + "/"
                                            }
                                            .padding(vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                        Text(dir.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onPick(if (path.endsWith("/")) path else "$path/") },
                enabled = !busy && !creating
            ) { Text(if (busy) "移动中…" else "移动到这里") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy && !creating) { Text("取消") }
        }
    )

    if (showCreateFolder) {
        AlertDialog(
            onDismissRequest = { if (!creating) showCreateFolder = false },
            title = { Text("新建文件夹") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "创建位置：${decodeName(path).ifBlank { "根目录" }}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    OutlinedTextField(
                        value = newFolderName,
                        onValueChange = { newFolderName = it; createError = null },
                        label = { Text("文件夹名称") },
                        singleLine = true,
                        enabled = !creating,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    createError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !creating,
                    onClick = {
                        val name = newFolderName.trim()
                        if (name.isBlank()) {
                            createError = "请输入文件夹名称"
                            return@TextButton
                        }
                        if ('/' in name || '\\' in name || name == "." || name == "..") {
                            createError = "名称不能包含斜杠或为 . / .."
                            return@TextButton
                        }
                        creating = true
                        createError = null
                        scope.launch {
                            runCatching { client.mkdir(path, name) }
                                .onSuccess { newHref ->
                                    onFolderCreated(path)
                                    showCreateFolder = false
                                    path = newHref
                                    reload++
                                    Toast.makeText(ctx, "已创建「$name」", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { e ->
                                    createError = e.message ?: "新建失败"
                                }
                            creating = false
                        }
                    }
                ) { Text(if (creating) "创建中…" else "创建") }
            },
            dismissButton = {
                TextButton(enabled = !creating, onClick = { showCreateFolder = false }) { Text("取消") }
            }
        )
    }
}

/**
 * 列表里的名称：默认折叠 [collapsedLines] 行，被截断时点标题即可展开看完整名称。
 * 点击「展开全名 / 收起」或直接点文字都能切换。
 */
@Composable
fun ExpandableName(
    text: String,
    modifier: Modifier = Modifier,
    collapsedLines: Int = 2,
    fontSize: TextUnit = 14.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
    lineHeight: TextUnit = 19.sp,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    var expanded by remember(text) { mutableStateOf(false) }
    var truncated by remember(text) { mutableStateOf(false) }
    val toggle = { expanded = !expanded }

    Column(modifier) {
        Text(
            text,
            fontSize = fontSize,
            fontWeight = fontWeight,
            lineHeight = lineHeight,
            color = color,
            maxLines = if (expanded) Int.MAX_VALUE else collapsedLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { result -> if (result.hasVisualOverflow) truncated = true },
            modifier = if (truncated || expanded) Modifier.clickable(onClick = toggle) else Modifier
        )
        if (truncated || expanded) {
            Text(
                if (expanded) "收起" else "展开全名",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(onClick = toggle)
                    .padding(top = 2.dp)
            )
        }
    }
}

/** 文件列表中的封面缩略图：已有封面才显示，否则显示默认图标 */
@Composable
fun FileCover(store: HistoryStore, href: String, tick: Int = 0, modifier: Modifier = Modifier) {
    var loaded by remember(href, tick) { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null, href, tick) {
        value = withContext(Dispatchers.IO) {
            val f = store.coverFile(href)
            if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
        }
        loaded = true
    }
    val b = bitmap
    val alpha by animateFloatAsState(
        targetValue = if (b != null) 1f else 0f,
        animationSpec = tween(MotionTokens.FadeInMs),
        label = "coverFade"
    )
    Box(modifier.davShimmer(active = !loaded), contentAlignment = Alignment.Center) {
        if (b != null) {
            Image(
                b,
                null,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = alpha },
                contentScale = ContentScale.Crop
            )
        } else if (loaded) {
            Icon(
                Icons.Default.Movie,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

private fun decodeName(path: String): String = runCatching {
    java.net.URLDecoder.decode(path.trimEnd('/').substringAfterLast('/'), "UTF-8")
}.getOrDefault(path)

/** 由 WebDAV 根路径与目标目录重建完整路径链，保证「回上级/回主目录」可用 */
fun buildPathChain(root: String, target: String?): List<String> {
    val chain = mutableListOf(root)
    if (target.isNullOrBlank() || target == root || !target.startsWith(root)) return chain
    val rel = target.removePrefix(root).trim('/')
    if (rel.isEmpty()) return chain
    var cur = root
    rel.split('/').filter { it.isNotEmpty() }.forEach { seg ->
        cur += "$seg/"
        chain.add(cur)
    }
    return chain
}

private data class DavBreadcrumb(val label: String, val path: String)

/** 目录面包屑：显示中文、保留真实编码路径用于跳转 */
private fun davBreadcrumbs(root: String, current: String): List<DavBreadcrumb> =
    buildPathChain(root, current).mapIndexed { index, path ->
        DavBreadcrumb(
            label = if (index == 0) "根目录" else decodeName(path).ifBlank { path },
            path = path
        )
    }

// ==================== 历史 ====================

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(onJumpToDir: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val store = remember { HistoryStore(ctx) }
    val settings = remember { Settings(ctx) }
    val extra = davExtra()

    var seg by remember { mutableStateOf(0) }   // 0=视频 1=漫画
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val syncRev = VideoSyncManager.revision
    val items = remember(resumeTick, syncRev) { store.list() }
    val syncScope = rememberCoroutineScope()
    val haptics = rememberDavHaptics()
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    var selectMode by remember { mutableStateOf(false) }
    var selectedHrefs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }

    LaunchedEffect(seg, items) {
        if (seg != 0 || items.isEmpty()) {
            selectMode = false
            selectedHrefs = emptySet()
        } else {
            val valid = items.mapTo(mutableSetOf()) { it.href }
            val pruned = selectedHrefs.intersect(valid)
            if (pruned != selectedHrefs) selectedHrefs = pruned
        }
    }

    BackHandler(enabled = selectMode) {
        selectMode = false
        selectedHrefs = emptySet()
    }

    LaunchedEffect(seg, resumeTick) {
        if (seg == 0 && settings.videoSyncPath.isNotBlank()) {
            VideoSyncManager.syncNow(ctx)
        }
    }

    // 漫画封面：加密缓存 + 认证（AES-GCM + Android KeyStore）
    val komgaClient = remember {
        if (settings.komgaUrl.isBlank()) null
        else KomgaClient(settings.komgaUrl, settings.komgaUser, settings.komgaPass)
    }
    val komgaLoader = remember { komgaClient?.let { buildKomgaImageLoader(ctx, it) } }

    // 漫画历史完全来自 Komga 服务端，不再读取本地漫画进度
    var comics by remember(komgaClient) { mutableStateOf<List<KomgaBook>?>(null) }
    var comicError by remember(komgaClient) { mutableStateOf<String?>(null) }
    var comicReload by remember(komgaClient) { mutableStateOf(0) }
    var comicLoading by remember(komgaClient) { mutableStateOf(false) }

    LaunchedEffect(seg, resumeTick, comicReload, komgaClient) {
        if (seg == 1 && komgaClient != null) {
            // 刷新时保留旧列表，避免切换漫画/视频瞬间 comics 变 null 被 UI 读取
            comicLoading = true
            comicError = null
            try {
                comics = komgaClient.readBooks()
            } catch (e: Exception) {
                comicError = e.message ?: "加载失败"
            } finally {
                comicLoading = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (selectMode) "已选 ${selectedHrefs.size} 项" else "历史",
                    style = if (selectMode) tnumStyle(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        letterSpacing = (-0.4).sp
                    ) else LocalTextStyle.current.copy(
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        letterSpacing = (-0.4).sp
                    )
                )
                val subText = if (selectMode) {
                    "点击记录勾选或取消，确认后可批量删除"
                } else if (seg == 0 && settings.videoSyncPath.isNotBlank()) {
                    when {
                        VideoSyncManager.syncing -> "正在同步视频进度…"
                        VideoSyncManager.lastError != null -> "同步失败：${VideoSyncManager.lastError}"
                        else -> "视频进度已开启 WebDAV 同步"
                    }
                } else {
                    "视频播放与漫画阅读记录"
                }
                Text(
                    subText,
                    fontSize = 10.sp,
                    color = if (!selectMode && seg == 0 && VideoSyncManager.lastError != null && !VideoSyncManager.syncing)
                        MaterialTheme.colorScheme.error else extra.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (seg == 0 && items.isNotEmpty()) {
                if (selectMode) {
                    val allSelected = selectedHrefs.size == items.size
                    TextButton(onClick = {
                        haptics.tick()
                        selectedHrefs = if (allSelected) emptySet() else items.mapTo(mutableSetOf()) { it.href }
                    }) {
                        Text(if (allSelected) "取消全选" else "全选", fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        selectMode = false
                        selectedHrefs = emptySet()
                    }) {
                        Text("完成", fontSize = 12.sp)
                    }
                } else {
                    TextButton(onClick = {
                        haptics.confirm()
                        selectMode = true
                        selectedHrefs = emptySet()
                    }) {
                        Icon(Icons.Rounded.Checklist, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("多选", fontSize = 12.sp)
                    }
                }
            }
            if (!selectMode && seg == 0 && settings.videoSyncPath.isNotBlank()) {
                IconButton(
                    enabled = !VideoSyncManager.syncing,
                    onClick = { syncScope.launch { VideoSyncManager.syncNow(ctx) } }
                ) {
                    if (VideoSyncManager.syncing) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, "同步视频进度", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(50))
                .background(extra.pill)
                .padding(3.dp)
        ) {
            HistorySegment(
                label = "视频 ${items.size}",
                selected = seg == 0,
                modifier = Modifier.weight(1f)
            ) { seg = 0 }
            HistorySegment(
                label = comics?.let { "漫画 ${it.size}" } ?: "漫画",
                selected = seg == 1,
                modifier = Modifier.weight(1f)
            ) { seg = 1 }
        }

        if (seg == 0) {
            // ---------- 视频历史 ----------
            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无视频播放历史", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else Column(Modifier.fillMaxSize()) {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(bottom = 8.dp)
                ) {
                items(items, key = { it.href }) { item ->
                    var menuOpen by remember(item.href) { mutableStateOf(false) }
                    val itemInteraction = remember { MutableInteractionSource() }
                    val hostView = LocalView.current
                    val isSelected = item.href in selectedHrefs
                    Box(Modifier.animateItem(placementSpec = MotionTokens.ListPlacementSpec)) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 5.dp)
                                .shadow(
                                    elevation = if (extra.isDark) 0.dp else 2.dp,
                                    shape = RoundedCornerShape(16.dp),
                                    ambientColor = Color(0x0A101828)
                                )
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else MaterialTheme.colorScheme.surface
                                )
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else extra.hairline,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .pressScale(itemInteraction)
                                .combinedClickable(
                                    interactionSource = itemInteraction,
                                    indication = androidx.compose.foundation.LocalIndication.current,
                                    onClick = {
                                        if (selectMode) {
                                            haptics.tick()
                                            selectedHrefs = if (isSelected) selectedHrefs - item.href
                                            else selectedHrefs + item.href
                                        } else {
                                            startVideoDetail(
                                                ctx = ctx,
                                                href = item.href,
                                                title = item.title,
                                                positionMs = item.positionMs,
                                                sourceView = hostView
                                            )
                                        }
                                    },
                                    onLongClick = {
                                        if (selectMode) {
                                            haptics.tick()
                                            selectedHrefs = if (isSelected) selectedHrefs - item.href
                                            else selectedHrefs + item.href
                                        } else {
                                            menuOpen = true
                                        }
                                    }
                                )
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selectMode) {
                                Checkbox(
                                    checked = isSelected,
                                    onCheckedChange = { checked ->
                                        haptics.tick()
                                        selectedHrefs = if (checked) selectedHrefs + item.href
                                        else selectedHrefs - item.href
                                    },
                                    modifier = Modifier.size(32.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            Box(
                                Modifier
                                    .size(if (selectMode) 112.dp else 132.dp, if (selectMode) 64.dp else 74.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(DavTheme.ThumbPlaceholder)
                                    .border(1.dp, extra.hairline, RoundedCornerShape(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                FileCover(store, item.href, resumeTick, Modifier.fillMaxSize())
                                // 右下角时长角标
                                Box(
                                    Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(bottom = 8.dp, end = 5.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.82f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        "${formatMs(item.positionMs)} / ${formatMs(item.durationMs)}",
                                        style = tnumStyle(
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color.White
                                        )
                                    )
                                }
                                // 底部进度
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .align(Alignment.BottomCenter)
                                        .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.25f))
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(item.progress)
                                            .fillMaxHeight()
                                            .background(DavTheme.BrandGradient)
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(
                                Modifier.weight(1f).heightIn(min = if (selectMode) 64.dp else 74.dp),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                ExpandableName(item.title)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "已看 ${(item.progress * 100).toInt()}% · ${fmt.format(Date(item.updatedAt))}",
                                    style = tnumStyle(fontSize = 11.sp, color = extra.textMuted)
                                )
                            }
                        }
                        // 长按菜单：跳转到视频所在目录 / 多选删除 / 删除记录
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text("跳转到视频目录")
                                        Text(
                                            decodeName(parentDirOf(item.href)).ifBlank { "/" },
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                },
                                leadingIcon = { Icon(Icons.Default.Folder, null) },
                                onClick = {
                                    menuOpen = false
                                    onJumpToDir(item.href)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("多选删除") },
                                leadingIcon = { Icon(Icons.Rounded.Checklist, null) },
                                onClick = {
                                    menuOpen = false
                                    selectMode = true
                                    selectedHrefs = setOf(item.href)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("删除这条记录") },
                                leadingIcon = { Icon(Icons.Default.Delete, null) },
                                onClick = {
                                    menuOpen = false
                                    store.remove(item.href)
                                    resumeTick++
                                    if (settings.videoSyncPath.isNotBlank()) {
                                        VideoSyncManager.syncInBackground(ctx, immediate = true)
                                    }
                                }
                            )
                        }
                    }
                }
                }

                if (selectMode) {
                    GlassSurface(
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                        style = GlassStyle.FLOATING_BAR,
                        dark = extra.isDark,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                "已选 ${selectedHrefs.size} / ${items.size} 条",
                                style = tnumStyle(
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            )
                            Button(
                                enabled = selectedHrefs.isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError
                                ),
                                shape = RoundedCornerShape(10.dp),
                                onClick = {
                                    haptics.confirm()
                                    confirmBatchDelete = true
                                }
                            ) {
                                Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("删除所选", fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            if (confirmBatchDelete) {
                AlertDialog(
                    onDismissRequest = { confirmBatchDelete = false },
                    title = { Text("批量删除播放历史") },
                    text = { Text("确定删除选中的 ${selectedHrefs.size} 条视频播放记录？${if (settings.videoSyncPath.isNotBlank()) "删除结果会同步到云端。" else ""}") },
                    confirmButton = {
                        TextButton(onClick = {
                            val targets = selectedHrefs
                            confirmBatchDelete = false
                            selectMode = false
                            selectedHrefs = emptySet()
                            store.removeAll(targets)
                            resumeTick++
                            if (settings.videoSyncPath.isNotBlank()) {
                                VideoSyncManager.syncInBackground(ctx, immediate = true)
                            }
                            Toast.makeText(ctx, "已删除 ${targets.size} 条记录", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("删除", color = MaterialTheme.colorScheme.error)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { confirmBatchDelete = false }) { Text("取消") }
                    }
                )
            }
        } else {
            // ---------- 漫画历史：服务端 Komga 进度 ----------
            val comicList = comics
            when {
                komgaClient == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("请先在「我的」里配置 Komga 服务器", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                comicError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("漫画历史加载失败：$comicError", color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { comicReload++ }) { Text("重试") }
                    }
                }
                comicList == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                comicList.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无漫画阅读历史", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> {
                    val client = komgaClient!!
                    val listContent: @Composable () -> Unit = {
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(comicList, key = { it.id }) { item ->
                                val time = item.progressTimestamp.take(16).replace('T', ' ')
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 5.dp)
                                        .shadow(2.dp, RoundedCornerShape(16.dp), ambientColor = Color(0x0A101828))
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(MaterialTheme.colorScheme.surface)
                                        .clickable {
                                            startReader(ctx, item.id, item.title, item.readPage, item.seriesTitle)
                                        }
                                        .padding(10.dp)
                                ) {
                                    Box(
                                        Modifier
                                            .size(62.dp, 90.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(DavTheme.ThumbPlaceholder)
                                            .border(1.dp, extra.hairline, RoundedCornerShape(8.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        AsyncImage(
                                            model = SecureImage(client.bookThumbUrl(item.id)),
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        // 底部进度
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(3.dp)
                                                .align(Alignment.BottomCenter)
                                                .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.25f))
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth(item.progress)
                                                    .fillMaxHeight()
                                                    .background(DavTheme.BrandGradient)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        ExpandableName(item.title)
                                        if (item.seriesTitle.isNotBlank()) {
                                            Text(
                                                item.seriesTitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            if (time.isBlank()) "服务端进度：第 ${item.readPage} / ${item.pagesCount} 页"
                                            else "第 ${item.readPage} / ${item.pagesCount} 页 · $time",
                                            fontSize = 11.sp,
                                            color = extra.textMuted
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (komgaLoader != null) {
                        CompositionLocalProvider(LocalImageLoader provides komgaLoader) { listContent() }
                    } else {
                        listContent()
                    }
                }
            }
        }
    }
}

@Composable
private fun HistorySegment(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(34.dp)
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.surface else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ==================== 设置（已拆至 SettingsUi.kt） ====================

/** 日志查看器：实时刷新显示最近的请求与缓存日志 */
@Composable
fun LogViewerDialog(onDismiss: () -> Unit) {
    var entries by remember { mutableStateOf(AppLog.entries()) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(800)
            entries = AppLog.entries()
        }
    }
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("运行日志", modifier = Modifier.weight(1f))
                TextButton(
                    enabled = !exporting,
                    onClick = {
                        exporting = true
                        scope.launch {
                            val ok = runCatching {
                                val base = ctx.getExternalFilesDir(null) ?: ctx.filesDir
                                val dir = File(base, "logs").apply { mkdirs() }
                                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                                val file = File(dir, "davplayer-log-$stamp.txt")
                                val pkg = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                                val header = buildString {
                                    appendLine("DavPlayer ${pkg.versionName}")
                                    appendLine("Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT}")
                                    appendLine("Device ${Build.MANUFACTURER} ${Build.MODEL}")
                                    appendLine()
                                }
                                val body = AppLog.entries().asReversed().joinToString("\n") {
                                    "${timeFmt.format(Date(it.timeMs))} [${it.tag}] ${it.message}"
                                }
                                file.writeText(header + body)
                                val uri = FileProvider.getUriForFile(
                                    ctx,
                                    "${ctx.packageName}.fileprovider",
                                    file
                                )
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putExtra(Intent.EXTRA_SUBJECT, "DavPlayer 运行日志")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                ctx.startActivity(Intent.createChooser(intent, "导出日志"))
                                true
                            }.getOrDefault(false)
                            withContext(Dispatchers.Main) {
                                exporting = false
                                Toast.makeText(
                                    ctx,
                                    if (ok) "日志已生成，请选择保存位置" else "日志导出失败",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                ) { Text(if (exporting) "导出中" else "导出") }
                TextButton(
                    enabled = !exporting,
                    onClick = { AppLog.clear(); entries = emptyList() }
                ) { Text("清空") }
            }
        },
        text = {
            if (entries.isEmpty()) {
                Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text("暂无日志", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().height(400.dp)) {
                    items(entries.size) { i ->
                        val e = entries[i]
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                            Text(
                                timeFmt.format(Date(e.timeMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                e.tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (e.tag == "CACHE") MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.secondary
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                e.message,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        HorizontalDivider(thickness = 0.3.dp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}
