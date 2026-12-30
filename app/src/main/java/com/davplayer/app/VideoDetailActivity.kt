package com.davplayer.app

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.net.URLDecoder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@OptIn(UnstableApi::class)
class VideoDetailActivity : ComponentActivity() {
    companion object {
        const val EXTRA_HREF = "href"
        const val EXTRA_TITLE = "title"
        const val EXTRA_POSITION = "pos"
        const val EXTRA_SUBTITLE_HREF = "subtitle_href"
        const val EXTRA_SUBTITLE_NAME = "subtitle_name"
        const val EXTRA_SUBTITLE_SIZE = "subtitle_size"
        const val EXTRA_SIZE = "size"
        const val EXTRA_LAST_MODIFIED = "last_modified"
        private const val EXTERNAL_SUBTITLE_LABEL = "davplayer-external:"
        private const val COVER_MAX_WIDTH = 640
    }

    private val playerState = mutableStateOf<ExoPlayer?>(null)
    private var player: ExoPlayer?
        get() = playerState.value
        set(value) { playerState.value = value }
    private var davClient: WebDavClient? = null
    private var selectedSource: DavSource? = null
    private var videoUrl = ""
    private var videoHref = ""
    private var videoTitle = ""
    private var playbackStarted = false
    private var lastCoverCaptureAt = 0L
    private val mainHandler = Handler(Looper.getMainLooper())
    private var switchingPlayer = false
    private var currentSpeed = 1f
    private var activeShadowPlayer: ExoPlayer? = null
    private var pendingStartPlayer: ExoPlayer? = null
    private var pendingOldPlayer: ExoPlayer? = null
    private var pendingPlayWhenReady = false
    private var switchTimeoutRunnable: Runnable? = null
    private var switchSyncTimeoutRunnable: Runnable? = null
    private var switchRendezvousPollRunnable: Runnable? = null
    private var switchFinishFallbackRunnable: Runnable? = null
    private var oldReleaseRunnable: Runnable? = null
    private var dummySurface: Surface? = null
    private var dummySurfaceTexture: SurfaceTexture? = null
    private val historyStore by lazy { HistoryStore(this) }
    private val historyExecutor = Executors.newSingleThreadExecutor()
    private val playbackHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .addInterceptor(HttpLogInterceptor())
            .build()
    }
    private val fullscreen = mutableStateOf(false)
    private val switching = mutableStateOf(false)
    private val decodeMode = mutableStateOf(VideoDecodeMode.HW_PLUS)
    private val embeddedGroups = mutableStateOf<List<Tracks.Group>>(emptyList())
    private val subtitleHref = mutableStateOf<String?>(null)
    private val subtitleName = mutableStateOf<String?>(null)
    private val playbackError = mutableStateOf<String?>(null)
    private val videoBitrateBps = mutableIntStateOf(0)
    private val videoResolutionText = mutableStateOf<String?>(null)
    private val subtitleStyleState = mutableStateOf(SubtitleStyleConfig())
    private val longPressSpeedState = mutableFloatStateOf(2.0f)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val href = intent.getStringExtra(EXTRA_HREF) ?: run { finish(); return }
        val title = intent.getStringExtra(EXTRA_TITLE) ?: href.substringAfterLast('/')
        videoHref = href
        videoTitle = title
        val startPosition = intent.getLongExtra(EXTRA_POSITION, 0L)
        subtitleHref.value = intent.getStringExtra(EXTRA_SUBTITLE_HREF)
        subtitleName.value = intent.getStringExtra(EXTRA_SUBTITLE_NAME)
        val subtitleSize = intent.getLongExtra(EXTRA_SUBTITLE_SIZE, 0L)
        val size = intent.getLongExtra(EXTRA_SIZE, 0L)
        val lastModified = intent.getLongExtra(EXTRA_LAST_MODIFIED, 0L)
        val settings = Settings(this)
        subtitleStyleState.value = SubtitleStyleConfig.fromSettings(settings)
        longPressSpeedState.floatValue = settings.longPressSpeed
        val source = settings.activeSource()
        val unsupported = isUnsupportedVideo(title.ifBlank { href })

        selectedSource = source
        davClient = source?.let { WebDavClient(it.url, it.user, it.pass) }
        videoUrl = davClient?.fileUrl(href).orEmpty()
        val initialMode = if (looksLike10Bit(title)) {
            VideoDecodeMode.SW
        } else {
            VideoDecodeMode.fromSetting(settings.decodeMode)
        }
        decodeMode.value = initialMode
        player = if (source == null || unsupported) {
            null
        } else {
            createPlayer(initialMode, startPosition, playWhenReady = true, speed = 1f)
        }
        lifecycleScope.launch {
            while (true) {
                delay(5000)
                if (player?.isPlaying == true) saveHistory()
            }
        }

        setContent {
            DavThemeProvider(dark = resolveDark(settings.themeMode)) {
                VideoDetailScreen(
                    title = title,
                    href = href,
                    size = size,
                    lastModified = lastModified,
                    subtitleHref = subtitleHref.value,
                    subtitleName = subtitleName.value,
                    subtitleSize = subtitleSize,
                    player = player,
                    longPressSpeed = longPressSpeedState.floatValue,
                    subtitleStyle = subtitleStyleState.value,
                    onSubtitleStyleChange = { updated ->
                        subtitleStyleState.value = updated
                        updated.saveTo(settings)
                    },
                    onLongPressSpeedChange = { updated ->
                        longPressSpeedState.floatValue = updated
                        settings.longPressSpeed = updated
                    },
                    error = when {
                        source == null -> "没有可用的 WebDAV 源"
                        unsupported -> unsupportedMessage(title.ifBlank { href })
                        player == null -> "播放器初始化失败"
                        else -> null
                    } ?: playbackError.value,
                    client = davClient,
                    embedded = embeddedGroups.value,
                    subtitlesEnabled = embeddedGroups.value.any { it.isSelected } || subtitleHref.value != null,
                    fullscreen = fullscreen.value,
                    switching = switching.value,
                    decodeMode = decodeMode.value,
                    currentSpeed = currentSpeed,
                    videoBitrateBps = videoBitrateBps.intValue,
                    videoResolutionText = videoResolutionText.value,
                    onSwitchDecodeMode = { switchDecodeMode(it) },
                    onSpeedChanged = { currentSpeed = it },
                    onSurfaceReady = { onPlayerSurfaceReady() },
                    onBack = {
                        if (fullscreen.value) setPlayerFullscreen(false) else finish()
                    },
                    onToggleFullscreen = { setPlayerFullscreen(!fullscreen.value) },
                    onCaptureCover = { view -> captureCover(view) },
                    onPickSubtitle = { entry -> loadSubtitle(entry) },
                    onSelectEmbedded = { group ->
                        player?.let {
                            applyTextTrack(it, group)
                            subtitleName.value = subtitleLabel(group.getTrackFormat(0))
                            subtitleHref.value = null
                        }
                    },
                    onDisableSubtitles = {
                        player?.let {
                            it.trackSelectionParameters = it.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                                .build()
                        }
                        subtitleName.value = null
                        subtitleHref.value = null
                    }
                )
            }
        }
    }

    private fun createPlayer(
        mode: VideoDecodeMode,
        startPosition: Long,
        playWhenReady: Boolean,
        speed: Float,
        muted: Boolean = false
    ): ExoPlayer? {
        val source = selectedSource ?: return null
        val client = davClient ?: WebDavClient(source.url, source.user, source.pass).also {
            davClient = it
        }
        if (videoUrl.isBlank()) videoUrl = client.fileUrl(videoHref)
        return runCatching {
            val headers = client.authHeaders()
            val dataSource = OkHttpDataSource.Factory(playbackHttpClient)
                .setTransferListener(object : TransferListener {
                    private val windowBytes = AtomicLong(0L)
                    private val windowStart = AtomicLong(android.os.SystemClock.elapsedRealtime())

                    override fun onTransferInitializing(
                        source: DataSource,
                        dataSpec: DataSpec,
                        isNetwork: Boolean
                    ) = Unit

                    override fun onTransferStart(
                        source: DataSource,
                        dataSpec: DataSpec,
                        isNetwork: Boolean
                    ) {
                        AppLog.log(
                            "NET",
                            "open pos=${dataSpec.position} len=${dataSpec.length} uri=${dataSpec.uri.path}"
                        )
                    }

                    override fun onBytesTransferred(
                        source: DataSource,
                        dataSpec: DataSpec,
                        isNetwork: Boolean,
                        bytesTransferred: Int
                    ) {
                        windowBytes.addAndGet(bytesTransferred.toLong())
                        val now = android.os.SystemClock.elapsedRealtime()
                        val start = windowStart.get()
                        val elapsed = now - start
                        if (elapsed >= 3000L && windowStart.compareAndSet(start, now)) {
                            val bytes = windowBytes.getAndSet(0L)
                            val kbps = bytes * 8 / elapsed.coerceAtLeast(1L)
                            AppLog.log("NET", "throughput ${kbps}kbps bytes=$bytes window=${elapsed}ms")
                        }
                    }

                    override fun onTransferEnd(
                        source: DataSource,
                        dataSpec: DataSpec,
                        isNetwork: Boolean
                    ) = Unit
                })
                .setDefaultRequestProperties(headers)
            val sub = subtitleHref.value?.let { subHref ->
                MediaItem.SubtitleConfiguration.Builder(
                    android.net.Uri.parse(client.fileUrl(subHref))
                )
                    .setMimeType(subtitleMime(subHref))
                    .setLanguage("und")
                    .setLabel(EXTERNAL_SUBTITLE_LABEL + subHref.substringAfterLast('/'))
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            }
            val item = MediaItem.Builder()
                .setUri(videoUrl)
                .apply { if (sub != null) setSubtitleConfigurations(listOf(sub)) }
                .build()
            val sw = mode == VideoDecodeMode.SW
            // 普通 8bit 优先系统软件解码器：解码结果直接送 Surface，避免旧版 NextLib
            // FFmpeg 的 CPU 拷贝 + swscale 开销；10bit 文件名直接优先 FFmpeg，
            // 其余格式（如未带文件名标记的 10bit）由排在后面的 FFmpeg 兜底。
            val preferFfmpeg = sw && looksLike10Bit(videoTitle)
            val ffmpegFallback = sw && !preferFfmpeg
            val display = getSystemService(android.hardware.display.DisplayManager::class.java)
                ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val displayInfo = if (display != null) {
                val rates = display.supportedModes.joinToString(",") { "${it.refreshRate.toInt()}Hz" }
                "refresh=${display.mode.refreshRate}Hz modeId=${display.mode.modeId} supported=[$rates]"
            } else {
                "refresh=unknown"
            }
            AppLog.log(
                "PLAYER",
                "init mode=${mode.label} storage=${mode.storage} sw=$sw " +
                    "preferFfmpeg=$preferFfmpeg ffmpegFallback=$ffmpegFallback " +
                    "media3=1.11.2 $displayInfo title=$videoTitle"
            )
            val renderersFactory = FfmpegRenderersFactory(
                this,
                preferFfmpeg = preferFfmpeg,
                includeFfmpegFallback = ffmpegFallback
            ).apply {
                setEnableDecoderFallback(true)
                if (sw) {
                    setMediaCodecSelector { mimeType, secure, tunneling ->
                        MediaCodecSelector.DEFAULT
                            .getDecoderInfos(mimeType, secure, tunneling)
                            .filter { it.softwareOnly }
                    }
                }
            }
            val loadControl = if (muted) {
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 45_000, 1_000, 1_500)
                    .build()
            } else {
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 45_000, 2_500, 3_000)
                    .build()
            }
            ExoPlayer.Builder(this, renderersFactory)
                .setLoadControl(loadControl)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSource, Mp4PocFixExtractorsFactory()))
                .build()
                .apply {
                    val exoPlayer = this
                    addListener(object : Player.Listener {
                        override fun onTracksChanged(tracks: Tracks) {
                            val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
                            val external = if (subtitleHref.value != null) {
                                textGroups.firstOrNull {
                                    it.getTrackFormat(0).label?.startsWith(EXTERNAL_SUBTITLE_LABEL) == true
                                } ?: textGroups.lastOrNull()
                            } else {
                                textGroups.firstOrNull {
                                    it.getTrackFormat(0).label?.startsWith(EXTERNAL_SUBTITLE_LABEL) == true
                                }
                            }
                            embeddedGroups.value = textGroups.filterNot { group ->
                                group === external ||
                                    group.getTrackFormat(0).label?.startsWith(EXTERNAL_SUBTITLE_LABEL) == true
                            }
                            if (external != null && !external.isSelected) {
                                applyTextTrack(exoPlayer, external)
                            }
                        }

                        override fun onPlaybackStateChanged(playbackState: Int) {
                            AppLog.log(
                                "PLAY",
                                "state=${playbackStateName(playbackState)} pos=${exoPlayer.currentPosition}ms " +
                                    "ahead=${exoPlayer.bufferedPosition - exoPlayer.currentPosition}ms"
                            )
                            if (playbackState == Player.STATE_READY) {
                                this@VideoDetailActivity.saveHistory()
                            }
                        }

                        override fun onIsPlayingChanged(isPlaying: Boolean) {
                            AppLog.log("PLAY", "isPlaying=$isPlaying pos=${exoPlayer.currentPosition}ms")
                            if (isPlaying) playbackStarted = true
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            if (!switchingPlayer) playingError(error)
                        }
                    })
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onTracksChanged(
                            eventTime: AnalyticsListener.EventTime,
                            tracks: Tracks
                        ) {
                            logTrackInfo(tracks)
                        }

                        override fun onVideoDecoderInitialized(
                            eventTime: AnalyticsListener.EventTime,
                            decoderName: String,
                            initializedTimestampMs: Long,
                            initializationDurationMs: Long
                        ) {
                            AppLog.log(
                                "CODEC",
                                "video decoder=$decoderName init=${initializationDurationMs}ms"
                            )
                        }

                        override fun onVideoInputFormatChanged(
                            eventTime: AnalyticsListener.EventTime,
                            format: Format,
                            decoderReuseEvaluation: DecoderReuseEvaluation?
                        ) {
                            videoBitrateBps.intValue = format.bitrate
                            if (format.width > 0 && format.height > 0) {
                                videoResolutionText.value = "${format.width}×${format.height}"
                            }
                            AppLog.log(
                                "VIDEO",
                                "codec=${format.codecs ?: "-"} ${format.width}x${format.height} " +
                                    "bitrate=${format.bitrate}"
                            )
                        }

                        override fun onVideoCodecError(
                            eventTime: AnalyticsListener.EventTime,
                            error: Exception
                        ) {
                            AppLog.log(
                                "CODEC",
                                "video codec error ${error.javaClass.simpleName}: ${error.message}"
                            )
                        }

                        override fun onDroppedVideoFrames(
                            eventTime: AnalyticsListener.EventTime,
                            droppedFrames: Int,
                            elapsedMsSinceLastDrop: Long
                        ) {
                            AppLog.log(
                                "DROP",
                                "dropped=$droppedFrames in ${elapsedMsSinceLastDrop}ms pos=${exoPlayer.currentPosition}ms"
                            )
                        }

                        override fun onAudioUnderrun(
                            eventTime: AnalyticsListener.EventTime,
                            bufferSize: Int,
                            bufferSizeMs: Long,
                            elapsedSinceLastUnderrunMs: Long
                        ) {
                            AppLog.log(
                                "AUDIO",
                                "underrun bufferSize=$bufferSize bufferMs=$bufferSizeMs " +
                                    "sinceLastMs=$elapsedSinceLastUnderrunMs pos=${exoPlayer.currentPosition}ms"
                            )
                        }

                        override fun onLoadError(
                            eventTime: AnalyticsListener.EventTime,
                            loadEventInfo: LoadEventInfo,
                            mediaLoadData: MediaLoadData,
                            error: java.io.IOException,
                            wasCanceled: Boolean
                        ) {
                            AppLog.log(
                                "LOAD",
                                "error canceled=$wasCanceled ${error.javaClass.simpleName}: ${error.message} " +
                                    "pos=${loadEventInfo.dataSpec.position} bytes=${loadEventInfo.bytesLoaded}"
                            )
                        }

                        override fun onPlayerError(
                            eventTime: AnalyticsListener.EventTime,
                            error: PlaybackException
                        ) {
                            AppLog.log(
                                "PLAYER",
                                "analytic error ${error.errorCodeName}: ${error.message}; " +
                                    "cause=${error.cause?.javaClass?.simpleName}: ${error.cause?.message}\n" +
                                    error.stackTraceToString()
                            )
                        }
                    })
                    if (muted) attachDummySurface(exoPlayer)
                    setMediaItem(item)
                    prepare()
                    if (startPosition > 0) seekTo(startPosition)
                    if (speed != 1f) playbackParameters = PlaybackParameters(speed)
                    volume = if (muted) 0f else 1f
                    this.playWhenReady = playWhenReady
                    if (!muted) currentSpeed = speed
                }
        }.onFailure {
            AppLog.log("PLAYER", "create failed mode=${mode.label}: ${it.message}")
        }.getOrNull()
    }

    private fun attachDummySurface(player: ExoPlayer) {
        releaseDummySurface()
        runCatching {
            val texture = SurfaceTexture(0)
            texture.setDefaultBufferSize(1920, 1080)
            val surface = Surface(texture)
            player.setVideoSurface(surface)
            dummySurface = surface
            dummySurfaceTexture = texture
            AppLog.log("PLAYER", "shadow dummy surface attached")
        }.onFailure {
            AppLog.log("PLAYER", "shadow dummy surface failed: ${it.message}")
        }
    }

    private fun releaseDummySurface() {
        dummySurface?.release()
        dummySurfaceTexture?.release()
        dummySurface = null
        dummySurfaceTexture = null
    }

    private fun cancelSwitchCallbacks() {
        switchTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        switchTimeoutRunnable = null
        switchSyncTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        switchSyncTimeoutRunnable = null
        switchRendezvousPollRunnable?.let { mainHandler.removeCallbacks(it) }
        switchRendezvousPollRunnable = null
        switchFinishFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        switchFinishFallbackRunnable = null
        oldReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        oldReleaseRunnable = null
    }

    private fun switchDecodeMode(mode: VideoDecodeMode) {
        if (mode == decodeMode.value || switchingPlayer) return
        val old = player ?: return
        val oldMode = decodeMode.value

        // HW copy 和 HW+ 共用 MediaCodec，只替换输出 Surface，不重建播放器。
        // 音频 Renderer 和播放时钟都保持不动。
        if (oldMode.usesMediaCodec && mode.usesMediaCodec) {
            switching.value = true
            decodeMode.value = mode
            Settings(this).decodeMode = mode.storage
            AppLog.log("PLAYER", "surface switch mode=${mode.label}")
            mainHandler.postDelayed({
                if (!isFinishing && !isDestroyed) switching.value = false
            }, 220L)
            Toast.makeText(this, "解码：${mode.label}", Toast.LENGTH_SHORT).show()
            return
        }

        val position = old.currentPosition.coerceAtLeast(0)
        val duration = old.duration
        val playing = old.isPlaying || old.playWhenReady
        val speed = old.playbackParameters.speed
        val leadMs = (2_500L * speed).toLong().coerceIn(1_500L, 6_000L)
        val initialTarget = if (playing && (duration <= 0L || position + leadMs + 2_000L < duration)) {
            position + leadMs
        } else {
            position
        }
        switchingPlayer = true
        switching.value = true
        playbackError.value = null
        saveHistory()
        AppLog.log(
            "PLAYER",
            "prepare switch ${oldMode.label} -> ${mode.label} at ${position}ms target=${initialTarget}ms"
        )

        // 未来时间点会合：先让 shadow 在目标未来位置静音待命，旧播放器继续流畅播放。
        val shadow = createPlayer(
            mode = mode,
            startPosition = initialTarget,
            playWhenReady = false,
            speed = speed,
            muted = true
        )
        if (shadow == null) {
            switchingPlayer = false
            switching.value = false
            Toast.makeText(this, "切换 ${mode.label} 失败，继续使用当前解码", Toast.LENGTH_SHORT).show()
            return
        }
        activeShadowPlayer = shadow

        var syncSeekCount = 0
        var waitingForRendezvous = false
        var finished = false
        lateinit var shadowListener: Player.Listener

        fun stopRendezvousPoll() {
            switchRendezvousPollRunnable?.let { mainHandler.removeCallbacks(it) }
            switchRendezvousPollRunnable = null
            waitingForRendezvous = false
        }

        fun failSwitch(reason: String) {
            if (finished) return
            finished = true
            shadow.removeListener(shadowListener)
            stopRendezvousPoll()
            switchTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            switchTimeoutRunnable = null
            switchSyncTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            switchSyncTimeoutRunnable = null
            if (activeShadowPlayer === shadow) activeShadowPlayer = null
            switchingPlayer = false
            switching.value = false
            releaseDummySurface()
            shadow.release()
            AppLog.log("PLAYER", "switch failed mode=${mode.label}: $reason")
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, "切换失败，继续使用当前解码", Toast.LENGTH_SHORT).show()
            }
        }

        fun commitSwap() {
            if (finished) return
            if (isFinishing || isDestroyed) {
                failSwitch("activity finishing")
                return
            }
            finished = true
            shadow.removeListener(shadowListener)
            stopRendezvousPoll()
            switchTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            switchTimeoutRunnable = null
            switchSyncTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            switchSyncTimeoutRunnable = null

            val livePlaying = old.isPlaying || old.playWhenReady
            val liveSpeed = old.playbackParameters.speed
            val driftMs = kotlin.math.abs(old.currentPosition - shadow.currentPosition)
            shadow.playbackParameters = PlaybackParameters(liveSpeed)
            // 会合切换：交接瞬间绝不调用 shadow.seekTo()，避免触发 HTTP 取消重连与重新缓冲。
            old.volume = 0f
            old.pause()
            shadow.volume = 1f
            shadow.playWhenReady = livePlaying

            currentSpeed = liveSpeed
            activeShadowPlayer = null
            decodeMode.value = mode
            player = shadow
            pendingStartPlayer = shadow
            pendingOldPlayer = old
            pendingPlayWhenReady = livePlaying
            Settings(this).decodeMode = mode.storage
            AppLog.log(
                "PLAYER",
                "switch applied mode=${mode.label} at ${shadow.currentPosition}ms drift=${driftMs}ms"
            )

            // 正常情况下 AndroidView.update 会立刻把真实 Surface 接给 shadow 并回调 onSurfaceReady。
            val fallback = Runnable { completePendingSwitch() }
            switchFinishFallbackRunnable = fallback
            mainHandler.postDelayed(fallback, 350L)
            Toast.makeText(this, "解码：${mode.label}", Toast.LENGTH_SHORT).show()
        }

        fun onShadowReady() {
            if (finished || waitingForRendezvous) return
            if (isFinishing || isDestroyed) {
                failSwitch("activity finishing")
                return
            }
            switchSyncTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
            switchSyncTimeoutRunnable = null

            val livePos = old.currentPosition.coerceAtLeast(0)
            val livePlaying = old.isPlaying || old.playWhenReady
            val liveSpeed = old.playbackParameters.speed
            shadow.playbackParameters = PlaybackParameters(liveSpeed)

            if (!livePlaying) {
                if (kotlin.math.abs(livePos - shadow.currentPosition) > 300L && syncSeekCount < 1) {
                    syncSeekCount++
                    shadow.seekTo(livePos)
                    val syncTimeout = Runnable { commitSwap() }
                    switchSyncTimeoutRunnable = syncTimeout
                    mainHandler.postDelayed(syncTimeout, 1_500L)
                } else {
                    commitSwap()
                }
                return
            }

            val aheadMs = shadow.currentPosition - livePos
            when {
                aheadMs in 40L..6_000L -> {
                    waitingForRendezvous = true
                    var lastPolledOldPos = livePos
                    val waitDeadline = android.os.SystemClock.elapsedRealtime() + aheadMs + 1_500L
                    lateinit var poll: Runnable
                    poll = Runnable {
                        if (finished || isFinishing || isDestroyed) return@Runnable
                        val curOldPos = old.currentPosition.coerceAtLeast(0)
                        val curOldPlaying = old.isPlaying || old.playWhenReady
                        if (!curOldPlaying) {
                            stopRendezvousPoll()
                            onShadowReady()
                            return@Runnable
                        }
                        if (kotlin.math.abs(curOldPos - lastPolledOldPos) > 1_200L) {
                            stopRendezvousPoll()
                            onShadowReady()
                            return@Runnable
                        }
                        lastPolledOldPos = curOldPos
                        if (curOldPos >= shadow.currentPosition - 25L ||
                            android.os.SystemClock.elapsedRealtime() >= waitDeadline
                        ) {
                            stopRendezvousPoll()
                            commitSwap()
                            return@Runnable
                        }
                        mainHandler.postDelayed(poll, 20L)
                    }
                    switchRendezvousPollRunnable = poll
                    mainHandler.postDelayed(poll, 20L)
                }
                aheadMs in -350L..39L -> {
                    commitSwap()
                }
                syncSeekCount < 1 -> {
                    syncSeekCount++
                    val retryLeadMs = (1_200L * liveSpeed).toLong().coerceIn(800L, 3_000L)
                    val dur = old.duration
                    val nextTarget = if (dur > 0L) {
                        (livePos + retryLeadMs).coerceAtMost((dur - 1_000L).coerceAtLeast(livePos))
                    } else {
                        livePos + retryLeadMs
                    }
                    shadow.seekTo(nextTarget)
                    val syncTimeout = Runnable { commitSwap() }
                    switchSyncTimeoutRunnable = syncTimeout
                    mainHandler.postDelayed(syncTimeout, 2_000L)
                }
                else -> {
                    commitSwap()
                }
            }
        }

        shadowListener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    onShadowReady()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                failSwitch(error.errorCodeName)
            }
        }
        shadow.addListener(shadowListener)
        if (shadow.playbackState == Player.STATE_READY) {
            onShadowReady()
        }

        val timeout = Runnable { failSwitch("准备超时") }
        switchTimeoutRunnable = timeout
        mainHandler.postDelayed(timeout, 10_000L)
    }

    private fun onPlayerSurfaceReady() {
        completePendingSwitch()
    }

    private fun completePendingSwitch() {
        val target = pendingStartPlayer ?: return
        switchFinishFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        switchFinishFallbackRunnable = null
        if (player !== target) {
            pendingStartPlayer = null
            pendingOldPlayer?.release()
            pendingOldPlayer = null
            switchingPlayer = false
            switching.value = false
            return
        }
        pendingStartPlayer = null
        target.playWhenReady = pendingPlayWhenReady
        switching.value = false
        AppLog.log("PLAYER", "switch start mode=${decodeMode.value.label}")
        val old = pendingOldPlayer
        pendingOldPlayer = null
        oldReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        val releaseTask = Runnable {
            oldReleaseRunnable = null
            old?.release()
            releaseDummySurface()
            switchingPlayer = false
        }
        oldReleaseRunnable = releaseTask
        mainHandler.postDelayed(releaseTask, 260L)
    }

    private fun playingError(error: PlaybackException) {
        AppLog.log(
            "PLAYER",
            "播放失败 ${error.errorCodeName}: ${error.message}; " +
                "cause=${error.cause?.javaClass?.simpleName}: ${error.cause?.message}\n" +
                error.stackTraceToString()
        )
        val base = describePlaybackError(error)
        playbackError.value = if (looksLike10Bit(videoTitle)) {
            "$base\n\n检测到 10bit H.264（Hi10P）。内置播放器已尝试软件解码；若设备没有可用软件解码器，" +
                "请点右上角「外部播放」用 VLC 等播放器打开。"
        } else {
            base
        }
    }

    private fun captureCover(view: View) {
        if (videoHref.isBlank()) return
        val exo = player ?: return
        // 必须等解码器真正出画面，避免刚进页面/退出时截到黑帧
        if (exo.playbackState != Player.STATE_READY ||
            exo.videoSize.width <= 0 ||
            exo.currentPosition < 2000L
        ) return
        val now = android.os.SystemClock.elapsedRealtime()
        // 同一张封面每 10 秒覆盖一次，避免生成大量文件
        if (lastCoverCaptureAt > 0 && now - lastCoverCaptureAt < 10_000L) return
        val href = videoHref
        when (view) {
            is TextureView -> {
                val bitmap = view.bitmap ?: return
                lastCoverCaptureAt = now
                saveCoverBitmapAsync(bitmap, href)
            }
            is SurfaceView -> {
                if (view.width <= 0 || view.height <= 0) return
                lastCoverCaptureAt = now
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                PixelCopy.request(
                    view,
                    bitmap,
                    { result ->
                        if (result == PixelCopy.SUCCESS) {
                            if (isDestroyed) bitmap.recycle()
                            else saveCoverBitmapAsync(bitmap, href)
                        } else {
                            bitmap.recycle()
                        }
                    },
                    Handler(Looper.getMainLooper())
                )
            }
        }
    }

    /** 缩放 + 黑帧检测 + JPEG 编码全部放到 IO 线程，避免播放中卡主线程 */
    private fun saveCoverBitmapAsync(bitmap: Bitmap, href: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (isMostlyBlack(bitmap)) return@launch
                val scaled = if (bitmap.width > COVER_MAX_WIDTH) {
                    val height = (bitmap.height.toLong() * COVER_MAX_WIDTH / bitmap.width)
                        .coerceAtLeast(1L).toInt()
                    Bitmap.createScaledBitmap(bitmap, COVER_MAX_WIDTH, height, true)
                } else {
                    bitmap
                }
                try {
                    runCatching {
                        historyStore.coverFile(href).outputStream().use { output ->
                            scaled.compress(Bitmap.CompressFormat.JPEG, 86, output)
                        }
                    }
                } finally {
                    if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
            }
        }
    }

    private fun isMostlyBlack(bitmap: Bitmap): Boolean {
        val sample = runCatching {
            Bitmap.createScaledBitmap(bitmap, 12, 12, false)
        }.getOrNull() ?: return false
        val pixels = IntArray(12 * 12)
        sample.getPixels(pixels, 0, 12, 0, 0, 12, 12)
        if (sample !== bitmap) sample.recycle()
        var total = 0L
        pixels.forEach { color ->
            val r = (color shr 16) and 0xFF
            val g = (color shr 8) and 0xFF
            val b = color and 0xFF
            total += (r * 299 + g * 587 + b * 114) / 1000
        }
        return total / pixels.size < 5
    }

    private fun loadSubtitle(entry: DavEntry) {
        val exo = player ?: return
        val client = davClient ?: return
        playbackError.value = null
        val wasPlaying = exo.isPlaying
        val position = exo.currentPosition.coerceAtLeast(0)
        val sub = MediaItem.SubtitleConfiguration.Builder(
            android.net.Uri.parse(client.fileUrl(entry.href))
        )
            .setMimeType(subtitleMime(entry.name))
            .setLanguage("und")
            .setLabel(EXTERNAL_SUBTITLE_LABEL + entry.name)
            .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
            .build()
        val item = MediaItem.Builder()
            .setUri(videoUrl)
            .setSubtitleConfigurations(listOf(sub))
            .build()
        subtitleHref.value = entry.href
        subtitleName.value = entry.name
        exo.setMediaItem(item, position)
        exo.prepare()
        exo.playWhenReady = wasPlaying
    }

    private fun setPlayerFullscreen(fs: Boolean) {
        fullscreen.value = fs
        if (fs) {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            applyImmersive(true)
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            applyImmersive(false)
        }
    }

    private fun applyImmersive(hide: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (hide) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun saveHistory(immediate: Boolean = false) {
        val exo = player ?: return
        if (videoHref.isBlank()) return
        // 仅打开页面/停在起点未真正播放时，不刷新历史时间戳，避免旧进度在 LWW 合并里覆盖其他设备的新进度
        if (!playbackStarted) return
        val position = exo.currentPosition.coerceAtLeast(0)
        val duration = exo.duration
        val href = videoHref
        val title = videoTitle
        val appCtx = applicationContext
        if (historyExecutor.isShutdown) return
        // 历史读写和同步节流都放到独立单线程按顺序执行：
        // 避免每 5 秒读写 JSON / 触发同步卡主线程，也避免旧任务覆盖暂停时的最终进度。
        historyExecutor.execute {
            runCatching {
                val previous = historyStore.get(href)
                val dur = duration.coerceAtLeast(previous?.durationMs ?: 0L).coerceAtLeast(1L)
                var pos = position
                if (dur > 1 && dur - pos < 8000) pos = 0
                historyStore.upsert(
                    HistoryItem(
                        href = href,
                        title = title,
                        positionMs = pos,
                        durationMs = dur,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                VideoSyncManager.syncInBackground(appCtx, immediate = immediate)
            }
        }
    }

    override fun onPause() {
        saveHistory(immediate = true)
        player?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        cancelSwitchCallbacks()
        activeShadowPlayer?.release()
        activeShadowPlayer = null
        pendingOldPlayer?.release()
        pendingOldPlayer = null
        pendingStartPlayer = null
        releaseDummySurface()
        player?.release()
        player = null
        historyExecutor.shutdown()
        super.onDestroy()
    }
}

@Composable
private fun VideoDetailScreen(
    title: String,
    href: String,
    size: Long,
    lastModified: Long,
    subtitleHref: String?,
    subtitleName: String?,
    subtitleSize: Long,
    player: ExoPlayer?,
    longPressSpeed: Float,
    subtitleStyle: SubtitleStyleConfig,
    onSubtitleStyleChange: (SubtitleStyleConfig) -> Unit,
    onLongPressSpeedChange: (Float) -> Unit,
    error: String?,
    client: WebDavClient?,
    embedded: List<Tracks.Group>,
    subtitlesEnabled: Boolean,
    fullscreen: Boolean,
    switching: Boolean,
    decodeMode: VideoDecodeMode,
    currentSpeed: Float,
    videoBitrateBps: Int,
    videoResolutionText: String?,
    onSwitchDecodeMode: (VideoDecodeMode) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onSurfaceReady: () -> Unit,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onCaptureCover: (View) -> Unit,
    onPickSubtitle: (DavEntry) -> Unit,
    onSelectEmbedded: (Tracks.Group) -> Unit,
    onDisableSubtitles: () -> Unit
) {
    var showSubtitlePicker by remember { mutableStateOf(false) }
    var panelVisible by remember { mutableStateOf(false) }
    var panelTab by remember { mutableStateOf(PlayerPanelTab.SUBTITLE) }
    val meta = parseVideoMeta(title)
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val copyLink: () -> Unit = {
        client?.let {
            clipboard.setText(AnnotatedString(it.fileUrl(href)))
            Toast.makeText(ctx, "已复制直链", Toast.LENGTH_SHORT).show()
        }
        Unit
    }
    val externalPlay: () -> Unit = {
        client?.let {
            player?.pause()
            if (!openWithExternalPlayer(ctx, it.fileUrlWithCredentials(href), title)) {
                Toast.makeText(ctx, "没有找到可用的外部播放器", Toast.LENGTH_SHORT).show()
            }
        }
        Unit
    }

    if (fullscreen) {
        BackHandler {
            if (panelVisible) panelVisible = false else onBack()
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (player != null && error == null) {
                InlineVideoPlayer(
                    player = player,
                    title = title,
                    quality = meta.labels.firstOrNull(),
                    longPressSpeed = longPressSpeed,
                    fullscreen = true,
                    switching = switching,
                    decodeMode = decodeMode,
                    initialSpeed = currentSpeed,
                    subtitleStyle = subtitleStyle,
                    onSwitchDecodeMode = onSwitchDecodeMode,
                    onSpeedChanged = onSpeedChanged,
                    onOpenPanel = { tab ->
                        panelTab = tab
                        panelVisible = true
                    },
                    onSurfaceReady = onSurfaceReady,
                    onBack = onBack,
                    onToggleFullscreen = onToggleFullscreen,
                    onCopyLink = copyLink,
                    onExternalPlay = externalPlay,
                    onCaptureCover = onCaptureCover,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    Modifier.align(Alignment.Center).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(error ?: "无法播放", color = Color.White)
                    if (client != null) {
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = externalPlay) {
                            Text("用外部播放器打开", color = Color.White)
                        }
                    }
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
            if (player != null && error == null) {
                InlineVideoPlayer(
                    player = player,
                    title = title,
                    quality = meta.labels.firstOrNull(),
                    longPressSpeed = longPressSpeed,
                    fullscreen = false,
                    switching = switching,
                    decodeMode = decodeMode,
                    initialSpeed = currentSpeed,
                    subtitleStyle = subtitleStyle,
                    onSwitchDecodeMode = onSwitchDecodeMode,
                    onSpeedChanged = onSpeedChanged,
                    onOpenPanel = { tab ->
                        panelTab = tab
                        panelVisible = true
                    },
                    onSurfaceReady = onSurfaceReady,
                    onBack = onBack,
                    onToggleFullscreen = onToggleFullscreen,
                    onCopyLink = copyLink,
                    onExternalPlay = externalPlay,
                    onCaptureCover = onCaptureCover,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                )
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Brush.linearGradient(listOf(Color(0xFF111827), Color(0xFF25314C)))),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            error ?: "无法播放",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        if (client != null) {
                            Spacer(Modifier.height(8.dp))
                            TextButton(onClick = externalPlay) {
                                Text("用外部播放器打开", color = Color.White)
                            }
                        }
                    }
                }
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .navigationBarsPadding()
            ) {
                Spacer(Modifier.height(14.dp))
                Text(
                    title,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    lineHeight = 26.sp
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    buildString {
                        append(if (size > 0) formatSize(size) else "视频")
                        formatBitrate(videoBitrateBps)?.let { append(" · $it") }
                        formatDavModified(lastModified)?.let { append(" · $it") }
                    },
                    style = tnumStyle(fontSize = 11.sp, color = davExtra().textMuted)
                )
                Spacer(Modifier.height(9.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    meta.labels.forEach { label ->
                        VideoSpecBadge(label = label)
                    }
                    videoResolutionText?.let { res ->
                        if (meta.resolution == null) VideoSpecBadge(label = res)
                    }
                    formatBitrate(videoBitrateBps)?.let { br ->
                        VideoSpecBadge(label = br)
                    }
                }

                Spacer(Modifier.height(14.dp))
                DetailCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "轨道与外挂字幕",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            panelTab = PlayerPanelTab.SUBTITLE
                            panelVisible = true
                        }) {
                            Text("调整样式", fontSize = 11.sp)
                        }
                        TextButton(onClick = { showSubtitlePicker = true }) {
                            Text("选择字幕", fontSize = 11.sp)
                        }
                    }

                    if (subtitleHref != null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .clickable { showSubtitlePicker = true }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Subtitles, null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    subtitleName ?: subtitleHref.substringAfterLast('/'),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    buildString {
                                        append(subtitleHref.substringAfterLast('.', "").uppercase())
                                        if (subtitleSize > 0) append(" · ${formatSize(subtitleSize)}")
                                        append(" · 外挂")
                                    },
                                    fontSize = 9.sp,
                                    color = davExtra().textMuted
                                )
                            }
                            Text("已载入", fontSize = 10.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }

                    if (embedded.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("内嵌字幕", fontSize = 10.sp, color = davExtra().textMuted)
                        embedded.forEach { group ->
                            val format = group.getTrackFormat(0)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectEmbedded(group) }
                                    .padding(vertical = 8.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.Subtitles, null,
                                    tint = if (group.isSelected) MaterialTheme.colorScheme.primary
                                    else davExtra().textMuted,
                                    modifier = Modifier.size(17.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        subtitleLabel(format),
                                        fontSize = 11.sp,
                                        color = if (group.isSupported) MaterialTheme.colorScheme.onSurface
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (!group.isSupported) {
                                        Text(
                                            "图形字幕，内置播放器无法渲染",
                                            fontSize = 9.sp,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                if (group.isSelected) {
                                    Text("当前", fontSize = 9.sp, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }

                    if (subtitleHref == null && embedded.isEmpty()) {
                        Text(
                            "没有内嵌字幕，也没有找到同名外挂字幕。可以点「选择字幕」从其他目录选。",
                            fontSize = 10.sp,
                            color = davExtra().textMuted
                        )
                    }

                    if (subtitlesEnabled || subtitleHref != null) {
                        TextButton(
                            onClick = onDisableSubtitles,
                            modifier = Modifier.align(Alignment.End)
                        ) { Text("关闭字幕", fontSize = 10.sp) }
                    }
                }

                Spacer(Modifier.height(10.dp))
                DetailCard {
                    Text("文件信息", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    DetailLine("类型", "视频")
                    DetailLine("大小", if (size > 0) formatSize(size) else "未知")
                    videoResolutionText?.let { DetailLine("分辨率", it) }
                    formatBitrate(videoBitrateBps)?.let { DetailLine("码率", it) }
                    formatDavModified(lastModified)?.let { DetailLine("修改时间", it) }
                    DetailLine("路径", prettyDavPath(href))
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (player != null && error == null) {
        PlayerControlPanel(
            visible = panelVisible,
            fullscreen = fullscreen,
            activeTab = panelTab,
            onTabChange = { panelTab = it },
            currentSpeed = currentSpeed,
            longPressSpeed = longPressSpeed,
            onSpeedChange = { newSpeed ->
                player.setPlaybackSpeed(newSpeed)
                onSpeedChanged(newSpeed)
            },
            onLongPressSpeedChange = onLongPressSpeedChange,
            embedded = embedded,
            externalSubName = if (subtitleHref != null) subtitleName else null,
            subtitlesEnabled = subtitlesEnabled,
            subtitleStyle = subtitleStyle,
            onSubtitleStyleChange = onSubtitleStyleChange,
            onSelectEmbedded = onSelectEmbedded,
            onDisableSubtitles = onDisableSubtitles,
            onOpenExternalPicker = {
                panelVisible = false
                showSubtitlePicker = true
            },
            onDismiss = { panelVisible = false }
        )
    }

    if (showSubtitlePicker && client != null) {
        SubtitlePickerDialog(
            client = client,
            startDir = parentDirOf(href),
            embedded = embedded,
            subtitlesEnabled = subtitlesEnabled,
            onDismiss = { showSubtitlePicker = false },
            onDisableSubtitles = {
                showSubtitlePicker = false
                onDisableSubtitles()
            },
            onSelectEmbedded = { index ->
                showSubtitlePicker = false
                embedded.getOrNull(index)?.let(onSelectEmbedded)
            },
            onPick = {
                showSubtitlePicker = false
                onPickSubtitle(it)
            }
        )
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun InlineVideoPlayer(
    player: ExoPlayer,
    title: String,
    quality: String?,
    longPressSpeed: Float,
    fullscreen: Boolean,
    switching: Boolean,
    decodeMode: VideoDecodeMode,
    initialSpeed: Float,
    subtitleStyle: SubtitleStyleConfig,
    onSwitchDecodeMode: (VideoDecodeMode) -> Unit,
    onSpeedChanged: (Float) -> Unit,
    onOpenPanel: (PlayerPanelTab) -> Unit,
    onSurfaceReady: () -> Unit,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onCopyLink: () -> Unit,
    onExternalPlay: () -> Unit,
    onCaptureCover: (View) -> Unit,
    modifier: Modifier = Modifier
) {
    var playing by remember { mutableStateOf(player.isPlaying) }
    var buffering by remember(player) { mutableStateOf(player.playbackState == Player.STATE_BUFFERING) }
    var showBufferingPill by remember(player) { mutableStateOf(false) }
    var videoSurface by remember { mutableStateOf<View?>(null) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition.coerceAtLeast(0)) }
    var bufferedPosition by remember(player) { mutableLongStateOf(player.bufferedPosition.coerceAtLeast(0)) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0)) }
    var seekFraction by remember { mutableStateOf<Float?>(null) }
    var seekStartMs by remember { mutableLongStateOf(0L) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var hudBrightness by remember { mutableStateOf<Float?>(null) }
    var hudVolume by remember { mutableStateOf<Float?>(null) }
    var seekBarWidthPx by remember { mutableIntStateOf(1) }
    var speed by remember(player) { mutableFloatStateOf(initialSpeed) }
    var boosting by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interactTick by remember { mutableIntStateOf(0) }
    var menuOpen by remember { mutableStateOf(false) }
    var decodeMenuOpen by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val audioManager = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val density = LocalDensity.current
    val haptics = rememberDavHaptics()
    val latestSpeed by rememberUpdatedState(speed)
    val latestLongPressSpeed by rememberUpdatedState(longPressSpeed)
    val latestDuration by rememberUpdatedState(duration)
    val latestOnToggleFullscreen by rememberUpdatedState(onToggleFullscreen)

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                val d = player.duration
                if (d > 0L) duration = d
            }

            override fun onPlayerError(error: PlaybackException) {
                playing = false
                buffering = false
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(player) {
        while (true) {
            if (seekFraction == null && seekPreview == null) {
                position = player.currentPosition.coerceAtLeast(0)
            }
            bufferedPosition = player.bufferedPosition.coerceAtLeast(0)
            val d = player.duration
            if (d > 0L) duration = d
            delay(500)
        }
    }

    LaunchedEffect(initialSpeed) {
        speed = initialSpeed
    }

    LaunchedEffect(buffering) {
        if (buffering) {
            delay(300)
            showBufferingPill = true
        } else {
            showBufferingPill = false
        }
    }

    LaunchedEffect(videoSurface, position) {
        if (position > 2000) {
            videoSurface?.let { onCaptureCover(it) }
        }
    }

    LaunchedEffect(controlsVisible, playing, seekFraction != null, seekPreview != null, interactTick) {
        if (controlsVisible && playing && seekFraction == null && seekPreview == null) {
            delay(4000)
            controlsVisible = false
        }
    }

    Box(modifier.background(Color.Black)) {
        val useTextureView = decodeMode == VideoDecodeMode.HW_COPY
        key(useTextureView) {
            AndroidView(
                factory = { ctx ->
                    val layout = if (useTextureView) {
                        R.layout.view_player_texture
                    } else {
                        R.layout.view_player_surface
                    }
                    (LayoutInflater.from(ctx).inflate(layout, null) as PlayerView).apply {
                        this.player = player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        setKeepContentOnPlayerReset(true)
                        setBackgroundColor(android.graphics.Color.BLACK)
                        isClickable = false
                        isFocusable = false
                        setOnTouchListener { _, _ -> false }
                        (getVideoSurfaceView() as? SurfaceView)?.apply {
                            isClickable = false
                            isFocusable = false
                            setZOrderOnTop(false)
                            setZOrderMediaOverlay(false)
                        }
                        subtitleStyle.applyTo(subtitleView)
                    }
                },
                update = { view ->
                    if (view.player !== player) {
                        view.player = player
                    }
                    subtitleStyle.applyTo(view.subtitleView)
                    videoSurface = view.getVideoSurfaceView() as? View
                    onSurfaceReady()
                },
                modifier = Modifier.fillMaxSize().zIndex(-1f)
            )
        }

        // 空白区域手势：单击显隐控制层，双击全屏，长按临时倍速，横滑调进度，左/右竖滑亮度与音量。
        // 必须盖在 SurfaceView 上方，否则切到 surface_view 后手势会被原生视图吃掉。
        val edgeGuardPx = with(density) { 24.dp.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(player) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = {
                            haptics.confirm()
                            latestOnToggleFullscreen()
                        },
                        onLongPress = {
                            haptics.heavy()
                            boosting = true
                            player.setPlaybackSpeed(latestLongPressSpeed)
                        },
                        onPress = {
                            try {
                                awaitRelease()
                            } finally {
                                if (boosting) {
                                    player.setPlaybackSpeed(latestSpeed)
                                    boosting = false
                                }
                            }
                        }
                    )
                }
                .pointerInput(player) {
                    var target = 0L
                    var lastDetent = -1L
                    detectHorizontalDragGestures(
                        onDragStart = {
                            target = player.currentPosition.coerceAtLeast(0)
                            lastDetent = target / 5_000L
                            seekPreview = target
                            haptics.confirm()
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val dur = latestDuration.takeIf { it > 0L } ?: player.duration
                            if (dur > 0) {
                                target = (target + dragAmount / size.width.coerceAtLeast(1) * 120_000).toLong()
                                    .coerceIn(0, dur)
                                seekPreview = target
                                val detent = target / 5_000L
                                if (detent != lastDetent) {
                                    lastDetent = detent
                                    haptics.tick()
                                }
                            }
                        },
                        onDragEnd = {
                            seekPreview?.let {
                                player.seekTo(it)
                                position = it
                            }
                            seekPreview = null
                        },
                        onDragCancel = { seekPreview = null }
                    )
                }
                .pointerInput(Unit) {
                    var activeSide = 0 // -1 left(brightness), 1 right(volume), 0 ignored
                    var value = 0f
                    var lastStep = -1
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.coerceAtLeast(1)
                            if (offset.x < edgeGuardPx || offset.x > w - edgeGuardPx) {
                                activeSide = 0
                                return@detectVerticalDragGestures
                            }
                            val frac = offset.x / w
                            activeSide = when {
                                frac < 0.35f -> -1
                                frac > 0.65f -> 1
                                else -> 0
                            }
                            value = if (activeSide == -1) {
                                (activity?.window?.attributes?.screenBrightness ?: 0.5f)
                                    .let { if (it < 0f) 0.5f else it }
                                    .coerceIn(0.05f, 1f)
                            } else if (activeSide == 1) {
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
                            } else 0f
                            lastStep = (value * 10f).roundToInt()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            if (activeSide == 0) return@detectVerticalDragGestures
                            change.consume()
                            val delta = -dragAmount / (size.height.coerceAtLeast(1) * 0.72f)
                            value = (value + delta).coerceIn(0f, 1f)
                            val step = (value * 10f).roundToInt()
                            if (step != lastStep) {
                                lastStep = step
                                haptics.tick()
                            }
                            if (activeSide == -1) {
                                val b = value.coerceAtLeast(0.05f)
                                activity?.window?.attributes = activity?.window?.attributes?.apply {
                                    screenBrightness = b
                                }
                                hudBrightness = b
                            } else {
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                audioManager.setStreamVolume(
                                    AudioManager.STREAM_MUSIC,
                                    (value * max).roundToInt().coerceIn(0, max),
                                    0
                                )
                                hudVolume = value
                            }
                        },
                        onDragEnd = {
                            hudBrightness = null
                            hudVolume = null
                        },
                        onDragCancel = {
                            hudBrightness = null
                            hudVolume = null
                        }
                    )
                }
        )

        // 高可见度底部流光缓冲指示条 + 延迟缓冲毛玻璃胶囊（替代 Media3 灰转圈）
        if (buffering) {
            PlayerBufferShimmerBar(
                Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(3f)
            )
        }
        AnimatedVisibility(
            visible = showBufferingPill && seekPreview == null && hudBrightness == null && hudVolume == null,
            enter = fadeIn(tween(180)) + scaleIn(MotionTokens.SnappyFloatSpec, initialScale = 0.92f),
            exit = fadeOut(tween(140)),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(top = if (controlsVisible) 104.dp else 0.dp)
                .zIndex(3f)
        ) {
            PlayerBufferingPill()
        }

        AnimatedVisibility(
            visible = boosting,
            enter = fadeIn(tween(MotionTokens.FadeInMs)) + scaleIn(MotionTokens.SnappyFloatSpec, initialScale = 0.9f),
            exit = fadeOut(tween(MotionTokens.FadeOutMs)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp)
        ) {
            GlassSurface(
                shape = CircleShape,
                style = GlassStyle.CONTROL_OVERLAY,
                dark = true
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = DavTheme.AccentOrange,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        "${"%.1f".format(longPressSpeed)}x 倍速播放中",
                        style = tnumStyle(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        )
                    )
                }
            }
        }

        val activeHudValue = hudBrightness ?: hudVolume
        AnimatedVisibility(
            visible = activeHudValue != null,
            enter = fadeIn(tween(120)) + scaleIn(MotionTokens.SnappyFloatSpec, initialScale = 0.92f),
            exit = fadeOut(tween(160)),
            modifier = Modifier.align(Alignment.Center)
        ) {
            val isBright = hudBrightness != null
            val frac = (activeHudValue ?: 0f).coerceIn(0f, 1f)
            GlassSurface(
                shape = RoundedCornerShape(14.dp),
                style = GlassStyle.CONTROL_OVERLAY,
                dark = true
            ) {
                Row(
                    Modifier
                        .padding(horizontal = 15.dp, vertical = 11.dp)
                        .width(156.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = when {
                            isBright -> Icons.Rounded.LightMode
                            frac <= 0.001f -> Icons.AutoMirrored.Rounded.VolumeOff
                            else -> Icons.AutoMirrored.Rounded.VolumeUp
                        },
                        contentDescription = if (isBright) "亮度" else "音量",
                        tint = if (isBright) Color(0xFFFCD34D) else Color(0xFFA5B4FC),
                        modifier = Modifier.size(19.dp)
                    )
                    Box(
                        Modifier
                            .weight(1f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(frac)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(if (isBright) Color(0xFFFCD34D) else Color(0xFFA5B4FC))
                        )
                    }
                    Text(
                        "${(frac * 100).roundToInt()}%",
                        style = tnumStyle(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White
                        ),
                        modifier = Modifier.width(32.dp)
                    )
                }
            }
        }

        seekPreview?.let { target ->
            GlassSurface(
                modifier = Modifier.align(Alignment.Center),
                shape = RoundedCornerShape(10.dp),
                style = GlassStyle.CONTROL_OVERLAY,
                dark = true
            ) {
                Text(
                    "${formatMs(target)} / ${formatMs(duration)}",
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = tnumStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                )
            }
        }

        AnimatedVisibility(
            visible = switching,
            enter = fadeIn(tween(MotionTokens.FadeInMs)),
            exit = fadeOut(tween(MotionTokens.FadeOutMs)),
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp)
        ) {
            GlassSurface(
                shape = CircleShape,
                style = GlassStyle.CONTROL_OVERLAY,
                dark = true
            ) {
                Text(
                    "切换解码中…",
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                    style = tnumStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(MotionTokens.FadeInMs)) +
                slideInVertically(MotionTokens.ResponsiveIntOffsetSpec) { -it / 3 },
            exit = fadeOut(tween(MotionTokens.FadeOutMs)) +
                slideOutVertically(MotionTokens.ResponsiveIntOffsetSpec) { -it / 3 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color(0xCC07090E),
                        0.6f to Color(0x5A07090E),
                        1f to Color.Transparent
                    )
                )
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
            }
            Text(
                title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            quality?.let {
                VideoSpecBadge(
                    label = it,
                    onMediaOverlay = true,
                    modifier = Modifier.padding(end = 2.dp)
                )
            }
            IconButton(onClick = {
                haptics.confirm()
                onOpenPanel(PlayerPanelTab.SUBTITLE)
            }) {
                Icon(Icons.Default.Subtitles, "字幕与样式", tint = Color.White)
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, "更多", tint = Color.White)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("复制直链") },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                        onClick = {
                            menuOpen = false
                            onCopyLink()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("外部播放") },
                        leadingIcon = { Icon(Icons.Default.OpenInNew, null) },
                        onClick = {
                            menuOpen = false
                            onExternalPlay()
                        }
                    )
                }
            }
        }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(160)) + scaleIn(MotionTokens.SnappyFloatSpec, initialScale = 0.88f),
            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.90f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            GlassSurface(
                shape = CircleShape,
                style = GlassStyle.CONTROL_OVERLAY,
                dark = true,
                modifier = Modifier
                    .size(if (fullscreen) 64.dp else 52.dp)
                    .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                        haptics.confirm()
                        if (player.isPlaying) player.pause() else player.play()
                    }
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        if (playing) "暂停" else "播放",
                        tint = Color.White,
                        modifier = Modifier.size(if (fullscreen) 32.dp else 26.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(MotionTokens.FadeInMs)) +
                slideInVertically(MotionTokens.ResponsiveIntOffsetSpec) { it / 3 },
            exit = fadeOut(tween(MotionTokens.FadeOutMs)) +
                slideOutVertically(MotionTokens.ResponsiveIntOffsetSpec) { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color(0x6607090E),
                        1f to Color(0xDC07090E)
                    )
                )
                .pointerInput(Unit) { detectTapGestures { interactTick++ } }
                .navigationBarsPadding()
                .padding(horizontal = 10.dp)
                .padding(top = 8.dp, bottom = 10.dp)
        ) {
            val dur = duration.coerceAtLeast(1L)
            val draggingSeek = seekFraction != null
            val fraction = (seekFraction ?: (position.toFloat() / dur.toFloat())).coerceIn(0f, 1f)
            val bufferFraction = (bufferedPosition.toFloat() / dur.toFloat()).coerceIn(fraction, 1f)
            val trackHeight by animateDpAsState(
                targetValue = if (draggingSeek) 6.dp else 3.dp,
                animationSpec = MotionTokens.SnappyDpSpec,
                label = "seekTrackHeight"
            )
            val thumbSize by animateDpAsState(
                targetValue = if (draggingSeek) 18.dp else 12.dp,
                animationSpec = MotionTokens.SnappyDpSpec,
                label = "seekThumbSize"
            )
            val haloSize by animateDpAsState(
                targetValue = if (draggingSeek) 30.dp else 0.dp,
                animationSpec = MotionTokens.SnappyDpSpec,
                label = "seekHaloSize"
            )

            Box(Modifier.fillMaxWidth()) {
                seekFraction?.let { frac ->
                    val targetMs = (frac * dur).toLong()
                    val deltaMs = targetMs - seekStartMs
                    val sign = if (deltaMs >= 0L) "+" else "-"
                    val halfTooltipPx = with(density) { 58.dp.roundToPx() }
                    val centerX = (seekBarWidthPx * frac).roundToInt()
                        .coerceIn(halfTooltipPx, (seekBarWidthPx - halfTooltipPx).coerceAtLeast(halfTooltipPx))
                    GlassSurface(
                        shape = RoundedCornerShape(8.dp),
                        style = GlassStyle.CONTROL_OVERLAY,
                        dark = true,
                        modifier = Modifier.offset {
                            IntOffset(
                                x = centerX - halfTooltipPx,
                                y = -with(density) { 30.dp.roundToPx() }
                            )
                        }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                formatMs(targetMs),
                                style = tnumStyle(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                            )
                            Text(
                                "$sign${formatMs(abs(deltaMs))}",
                                style = tnumStyle(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = DavTheme.AccentOrange
                                )
                            )
                        }
                    }
                }

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                        .onSizeChanged { seekBarWidthPx = it.width.coerceAtLeast(1) }
                        .pointerInput(player) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                down.consume()
                                val width = size.width.coerceAtLeast(1)
                                var currentFrac = (down.position.x / width).coerceIn(0f, 1f)
                                seekStartMs = player.currentPosition.coerceAtLeast(0L)
                                var lastStep = (currentFrac * 20f).toInt()
                                seekFraction = currentFrac
                                haptics.confirm()
                                interactTick++
                                var committed = false
                                try {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                        if (change.changedToUpIgnoreConsumed()) {
                                            currentFrac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            change.consume()
                                            committed = true
                                            break
                                        }
                                        if (!change.pressed) break
                                        currentFrac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        val step = (currentFrac * 20f).toInt()
                                        if (step != lastStep) {
                                            lastStep = step
                                            haptics.tick()
                                        }
                                        seekFraction = currentFrac
                                        change.consume()
                                    }
                                } finally {
                                    val d = latestDuration.takeIf { it > 0L } ?: player.duration
                                    if (committed && d > 0L) {
                                        val targetMs = (currentFrac * d).toLong().coerceIn(0L, d)
                                        player.seekTo(targetMs)
                                        position = targetMs
                                    }
                                    seekFraction = null
                                    interactTick++
                                }
                            }
                        }
                ) {
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .height(trackHeight)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.22f))
                    )
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(bufferFraction)
                            .height(trackHeight)
                            .clip(RoundedCornerShape(99.dp))
                            .background(Color.White.copy(alpha = 0.34f))
                    )
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(fraction)
                            .height(trackHeight)
                            .clip(RoundedCornerShape(99.dp))
                            .background(DavTheme.BrandGradient)
                    )
                    val thumbOffsetPx = (seekBarWidthPx * fraction).roundToInt()
                    Box(
                        Modifier
                            .align(Alignment.CenterStart)
                            .offset { IntOffset(thumbOffsetPx - with(density) { 15.dp.roundToPx() }, 0) }
                            .size(30.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (haloSize > 0.dp) {
                            Box(
                                Modifier
                                    .size(haloSize)
                                    .clip(CircleShape)
                                    .background(DavTheme.Coral.copy(alpha = 0.28f))
                            )
                        }
                        Box(
                            Modifier
                                .size(thumbSize)
                                .clip(CircleShape)
                                .background(DavTheme.Coral)
                                .border(1.5.dp, Color.White, CircleShape)
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${formatMs(seekFraction?.let { (it * dur).toLong() } ?: position)} / ${formatMs(duration)}",
                    style = tnumStyle(fontSize = 10.sp, color = Color.White.copy(alpha = 0.88f))
                )
                Spacer(Modifier.weight(1f))
                Box {
                    Box(
                        Modifier
                            .glassBorder(RoundedCornerShape(7.dp), dark = true, onDarkOverlay = true)
                            .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                                decodeMenuOpen = true
                            }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            decodeMode.label,
                            style = tnumStyle(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White.copy(alpha = 0.94f)
                            )
                        )
                    }
                    DropdownMenu(
                        expanded = decodeMenuOpen,
                        onDismissRequest = { decodeMenuOpen = false }
                    ) {
                        VideoDecodeMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(if (mode == decodeMode) "✓ ${mode.label}" else mode.label)
                                },
                                onClick = {
                                    decodeMenuOpen = false
                                    haptics.confirm()
                                    onSwitchDecodeMode(mode)
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .glassBorder(RoundedCornerShape(7.dp), dark = true, onDarkOverlay = true)
                        .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                            haptics.confirm()
                            onOpenPanel(PlayerPanelTab.SUBTITLE)
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        "字幕",
                        style = tnumStyle(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.94f)
                        )
                    )
                }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier
                        .glassBorder(RoundedCornerShape(7.dp), dark = true, onDarkOverlay = true)
                        .pressScaleClickable(pressedScale = MotionTokens.PressScaleCompact) {
                            haptics.confirm()
                            onOpenPanel(PlayerPanelTab.SPEED)
                        }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        if (speed == 1f) "1.0x" else "${speed}x",
                        style = tnumStyle(
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.94f)
                        )
                    )
                }
                Spacer(Modifier.width(2.dp))
                IconButton(
                    onClick = {
                        haptics.confirm()
                        onToggleFullscreen()
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (fullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        if (fullscreen) "退出全屏" else "全屏",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}
}

@Composable
private fun QuickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, label, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun DetailCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, davExtra().hairline, RoundedCornerShape(16.dp))
            .padding(13.dp),
        content = content
    )
}

private fun playbackStateName(state: Int): String = when (state) {
    Player.STATE_IDLE -> "IDLE"
    Player.STATE_BUFFERING -> "BUFFERING"
    Player.STATE_READY -> "READY"
    Player.STATE_ENDED -> "ENDED"
    else -> state.toString()
}

private fun looksLike10Bit(name: String): Boolean {
    val lower = name.lowercase()
    return "10bit" in lower || "10-bit" in lower || "10 bit" in lower || "hi10p" in lower
}

private fun prettyDavPath(href: String): String =
    href.split('/').joinToString("/") { segment ->
        runCatching { URLDecoder.decode(segment, "UTF-8") }.getOrDefault(segment)
    }

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            label,
            fontSize = 11.sp,
            color = davExtra().textMuted,
            modifier = Modifier.width(58.dp)
        )
        Text(
            value,
            style = tnumStyle(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
