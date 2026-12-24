package com.davplayer.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.compose.LocalImageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class ReaderActivity : ComponentActivity() {

    companion object {
        const val EXTRA_BOOK_ID = "bookId"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SERIES = "seriesTitle"
        const val EXTRA_PAGE = "page"
        const val EXTRA_MODE = "readMode"
    }

    private fun closeReader() {
        // 明确回到主界面，避免部分系统/任务栈场景下 finish 后直接露出桌面
        startActivity(
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        )
        finish()
    }

    override fun onResume() {
        super.onResume()
        // 隐私模式重新上锁后，不允许停留在阅读器
        if (PrivacyGate.locked) {
            closeReader()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                closeReader()
            }
        })
        val bookId = intent.getStringExtra(EXTRA_BOOK_ID) ?: run { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: ""
        val seriesTitle = intent.getStringExtra(EXTRA_SERIES) ?: ""
        val startPage = intent.getIntExtra(EXTRA_PAGE, 0)
        val initialMode = intent.getStringExtra(EXTRA_MODE)
            ?.let { runCatching { ReadMode.valueOf(it) }.getOrNull() }
            ?: ReadMode.LTR

        val settings = Settings(this)
        if (settings.komgaUrl.isBlank()) { finish(); return }
        val client = KomgaClient(settings.komgaUrl, settings.komgaUser, settings.komgaPass)

        setContent {
            // 阅读器始终深色
            DavThemeProvider(dark = true) {
                ReaderScreen(
                    client = client,
                    bookId = bookId,
                    title = title,
                    seriesTitle = seriesTitle,
                    startPage = startPage,
                    initialMode = initialMode,
                    onBack = { closeReader() },
                    onOpenBook = { next, currentMode ->
                        startReader(
                            this@ReaderActivity,
                            bookId = next.id,
                            title = next.title,
                            page = if (next.readCompleted) 0 else next.readPage,
                            seriesTitle = seriesTitle.ifBlank { next.seriesTitle },
                            mode = currentMode
                        )
                        finish()
                    }
                )
            }
        }
    }
}

fun startReader(
    ctx: Context,
    bookId: String,
    title: String,
    page: Int = 0,
    seriesTitle: String = "",
    mode: ReadMode = ReadMode.LTR
) {
    ctx.startActivity(Intent(ctx, ReaderActivity::class.java).apply {
        putExtra(ReaderActivity.EXTRA_BOOK_ID, bookId)
        putExtra(ReaderActivity.EXTRA_TITLE, title)
        putExtra(ReaderActivity.EXTRA_SERIES, seriesTitle)
        putExtra(ReaderActivity.EXTRA_PAGE, page)
        putExtra(ReaderActivity.EXTRA_MODE, mode.name)
    })
}

enum class ReadMode(val label: String) {
    LTR("左 → 右"), RTL("右 → 左"), VERTICAL("竖向滚动")
}

@Composable
fun ReaderScreen(
    client: KomgaClient,
    bookId: String,
    title: String,
    seriesTitle: String,
    startPage: Int,
    initialMode: ReadMode = ReadMode.LTR,
    onBack: () -> Unit,
    onOpenBook: (KomgaBook, ReadMode) -> Unit = { _, _ -> }
) {
    var pages by remember(bookId) { mutableStateOf<List<KomgaPage>?>(null) }
    var serverPage by remember(bookId) { mutableStateOf(startPage) }
    var nextBook by remember(bookId) { mutableStateOf<KomgaBook?>(null) }
    var error by remember(bookId) { mutableStateOf<String?>(null) }

    LaunchedEffect(bookId) {
        try {
            // 打开阅读器时以服务端 GET /books/{id} 的进度为准；已读完则从第 1 页重读
            serverPage = runCatching {
                val b = client.book(bookId)
                if (b.readCompleted) 0 else b.readPage
            }.getOrDefault(startPage)
            pages = client.bookPages(bookId)
            nextBook = runCatching { client.nextBook(bookId) }.getOrNull()
        } catch (e: Exception) {
            error = e.message
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("加载失败：$error", color = Color.White)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onBack) { Text("返回") }
                }
            }
            pages == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            pages!!.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("这本书没有页面", color = Color.White)
            }
            else -> ReaderContent(
                client = client,
                bookId = bookId,
                title = title,
                seriesTitle = seriesTitle,
                pages = pages!!,
                startPage = serverPage,
                initialMode = initialMode,
                nextBook = nextBook,
                onBack = onBack,
                onOpenBook = onOpenBook
            )
        }
    }
}

@Composable
private fun ReaderContent(
    client: KomgaClient,
    bookId: String,
    title: String,
    seriesTitle: String,
    pages: List<KomgaPage>,
    startPage: Int,
    initialMode: ReadMode,
    nextBook: KomgaBook?,
    onBack: () -> Unit,
    onOpenBook: (KomgaBook, ReadMode) -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val imageLoader = remember(client) { buildKomgaImageLoader(ctx, client) }
    val syncScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    val pageCount = pages.size
    var mode by remember { mutableStateOf(initialMode) }
    val controlsVisible = remember { mutableStateOf(false) }
    val currentPage = remember { mutableStateOf((startPage - 1).coerceIn(0, pageCount - 1)) } // 0-based
    var sliderDrag by remember { mutableStateOf<Float?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var hasNavigated by remember { mutableStateOf(false) }
    var markedCompleted by remember { mutableStateOf(false) }
    var lastWrittenPage by remember { mutableStateOf(startPage) }
    var showNextBookDialog by remember { mutableStateOf(false) }
    var switchingBook by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(initialPage = currentPage.value) { pageCount }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPage.value)

    // 模式切换时保持页码
    LaunchedEffect(mode) {
        if (mode == ReadMode.VERTICAL) listState.scrollToItem(currentPage.value)
        else pagerState.scrollToPage(currentPage.value)
    }

    // 跟踪当前页
    LaunchedEffect(pagerState, mode) {
        if (mode != ReadMode.VERTICAL) {
            snapshotFlow { pagerState.settledPage }.collectLatest { currentPage.value = it }
        }
    }
    LaunchedEffect(listState, mode) {
        if (mode == ReadMode.VERTICAL) {
            snapshotFlow { listState.firstVisibleItemIndex }.collectLatest { currentPage.value = it }
        }
    }

    val scrolling = if (mode == ReadMode.VERTICAL) listState.isScrollInProgress
    else pagerState.isScrollInProgress

    // 只同步 Komga 服务端；打开阅读器的初始页不写，避免旧本地状态覆盖服务端
    fun saveProgress(pageIndex: Int) {
        val page = pageIndex + 1
        val completed = pageIndex >= pageCount - 1
        syncScope.launch {
            runCatching {
                client.markReadProgress(bookId, page = page, completed = completed)
                lastWrittenPage = page
                markedCompleted = completed
            }
        }
    }

    LaunchedEffect(currentPage.value) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        hasNavigated = true
        delay(1200)
        if (!switchingBook) {
            saveProgress(currentPage.value)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            val page = currentPage.value + 1
            if (hasNavigated && !switchingBook && page != lastWrittenPage) {
                syncScope.launch {
                    runCatching { client.markReadProgress(bookId, page, page >= pageCount) }
                }
            }
        }
    }

    fun openNextBook(target: KomgaBook) {
        if (switchingBook) return
        switchingBook = true
        scope.launch {
            if (!markedCompleted) {
                runCatching {
                    client.markReadProgress(bookId, page = pageCount, completed = true)
                    lastWrittenPage = pageCount
                    markedCompleted = true
                }
            }
            onOpenBook(target, mode)
        }
    }

    fun jumpTo(index: Int) {
        val target = index.coerceIn(0, pageCount - 1)
        currentPage.value = target
        scope.launch {
            if (mode == ReadMode.VERTICAL) listState.scrollToItem(target)
            else pagerState.scrollToPage(target)
        }
    }

    CompositionLocalProvider(LocalImageLoader provides imageLoader) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {

            // -------- 阅读内容 --------
            if (mode == ReadMode.VERTICAL) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { controlsVisible.value = !controlsVisible.value }
                ) {
                    items(pageCount, key = { it }) { i ->
                        val page = pages[i]
                        val pageModifier = if (page.width > 0 && page.height > 0) {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(page.width.toFloat() / page.height.toFloat())
                        } else {
                            Modifier.fillMaxWidth()
                        }
                        AsyncImage(
                            model = SecureImage(client.pageUrl(bookId, page.number)),
                            contentDescription = "第 ${i + 1} 页",
                            contentScale = ContentScale.FillWidth,
                            modifier = pageModifier
                        )
                    }
                }
            } else {
                val zoomed = remember { mutableStateOf(false) }
                HorizontalPager(
                    state = pagerState,
                    reverseLayout = mode == ReadMode.RTL,
                    userScrollEnabled = !zoomed.value,
                    modifier = Modifier.fillMaxSize()
                ) { index ->
                    PagerPage(
                        client = client,
                        bookId = bookId,
                        pageNumber = pages[index].number,
                        zoomed = zoomed,
                        onTapZone = { zone ->
                            when (zone) {
                                0 -> {
                                    val target = if (mode == ReadMode.RTL) pagerState.currentPage + 1 else pagerState.currentPage - 1
                                    when {
                                        target in 0 until pageCount -> scope.launch { pagerState.animateScrollToPage(target) }
                                        target >= pageCount && nextBook != null -> showNextBookDialog = true
                                        else -> controlsVisible.value = !controlsVisible.value
                                    }
                                }
                                2 -> {
                                    val target = if (mode == ReadMode.RTL) pagerState.currentPage - 1 else pagerState.currentPage + 1
                                    when {
                                        target in 0 until pageCount -> scope.launch { pagerState.animateScrollToPage(target) }
                                        target >= pageCount && nextBook != null -> showNextBookDialog = true
                                        else -> controlsVisible.value = !controlsVisible.value
                                    }
                                }
                                else -> controlsVisible.value = !controlsVisible.value
                            }
                        }
                    )
                }
                // 预取后 2 页
                LaunchedEffect(currentPage.value) {
                    for (offset in 1..2) {
                        val next = currentPage.value + offset
                        if (next < pageCount) {
                            imageLoader.enqueue(
                                ImageRequest.Builder(ctx)
                                    .data(SecureImage(client.pageUrl(bookId, pages[next].number)))
                                    .build()
                            )
                        }
                    }
                }
            }

            // -------- 最后一页：同系列下一本提示条 --------
            val atEndOfBook by remember(mode, pageCount) {
                derivedStateOf {
                    if (mode == ReadMode.VERTICAL) {
                        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()
                        !listState.canScrollForward &&
                            lastVisible != null &&
                            lastVisible.index == pageCount - 1 &&
                            lastVisible.size > 0
                    } else {
                        currentPage.value >= pageCount - 1
                    }
                }
            }
            if (atEndOfBook && nextBook != null && !controlsVisible.value) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 28.dp)
                        .fillMaxWidth()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { },
                    color = Color(0xE61C1C1E),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "已读完本话",
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.labelMedium
                            )
                            Text(
                                nextBook.title,
                                color = Color.White,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            enabled = !switchingBook,
                            onClick = { openNextBook(nextBook) },
                            colors = ButtonDefaults.buttonColors(containerColor = DavTheme.Accent)
                        ) {
                            Text(if (switchingBook) "切换中…" else "下一本", color = Color.White)
                        }
                    }
                }
            }

            if (showNextBookDialog && nextBook != null) {
                AlertDialog(
                    onDismissRequest = { if (!switchingBook) showNextBookDialog = false },
                    title = { Text("已到最后一页") },
                    text = { Text("是否继续阅读同系列的下一本？\n\n${nextBook.title}") },
                    confirmButton = {
                        Button(
                            enabled = !switchingBook,
                            onClick = {
                                showNextBookDialog = false
                                openNextBook(nextBook)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DavTheme.Accent)
                        ) {
                            Text(if (switchingBook) "切换中…" else "继续阅读", color = Color.White)
                        }
                    },
                    dismissButton = {
                        TextButton(
                            enabled = !switchingBook,
                            onClick = { showNextBookDialog = false }
                        ) {
                            Text("留在本页")
                        }
                    }
                )
            }

            // -------- 滑动中的页数提示 --------
            if (scrolling && !controlsVisible.value) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text(
                        "第 ${currentPage.value + 1} / $pageCount 页",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                }
            }

            // -------- 顶部栏 --------
            AnimatedVisibility(
                visible = controlsVisible.value,
                enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                            )
                        )
                        .statusBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .padding(bottom = 20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
                    }
                    Text(
                        title, color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = {
                        mode = when (mode) {
                            ReadMode.LTR -> ReadMode.RTL
                            ReadMode.RTL -> ReadMode.VERTICAL
                            ReadMode.VERTICAL -> ReadMode.LTR
                        }
                    }) {
                        Text(mode.label, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            // -------- 底部：可拖动进度条（拖动只变数字，松手跳转） --------
            AnimatedVisibility(
                visible = controlsVisible.value,
                enter = fadeIn(), exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomStart)
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                        .navigationBarsPadding()
                        .padding(top = 28.dp)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = 8.dp)
                ) {
                    Text(
                        "第 ${(sliderDrag?.roundToInt() ?: (currentPage.value + 1))} / $pageCount 页",
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = sliderDrag ?: (currentPage.value + 1).toFloat(),
                        valueRange = 1f..pageCount.toFloat().coerceAtLeast(1f),
                        onValueChange = { sliderDrag = it },        // 拖动中只更新数字
                        onValueChangeFinished = {                    // 松手才跳转
                            sliderDrag?.let { jumpTo(it.roundToInt() - 1) }
                            sliderDrag = null
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Color.White,
                            activeTrackColor = DavTheme.Accent,
                            inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** 横滑模式的单页：支持双指缩放，左/中/右点击区 */
@Composable
private fun PagerPage(
    client: KomgaClient,
    bookId: String,
    pageNumber: Int,
    zoomed: MutableState<Boolean>,
    onTapZone: (Int) -> Unit  // 0=左 1=中 2=右
) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val currentOnTapZone by rememberUpdatedState(onTapZone)

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                // 只在双指缩放或已放大时消费手势；单指未放大时放行给翻页
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount >= 2 || scale > 1.02f) {
                            val newScale = (scale * event.calculateZoom()).coerceIn(1f, 4f)
                            scale = newScale
                            zoomed.value = newScale > 1.02f
                            if (zoomed.value) {
                                offset += event.calculatePan()
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) { scale = 1f; offset = Offset.Zero; zoomed.value = false }
                        else { scale = 2f; zoomed.value = true }
                    },
                    onTap = { p ->
                        val zone = when {
                            p.x < size.width * 0.3f -> 0
                            p.x > size.width * 0.7f -> 2
                            else -> 1
                        }
                        currentOnTapZone(zone)
                    }
                )
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            },
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = SecureImage(client.pageUrl(bookId, pageNumber)),
            contentDescription = "第 $pageNumber 页",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )
    }
}
