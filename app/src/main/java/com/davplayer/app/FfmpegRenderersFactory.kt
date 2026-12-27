package com.davplayer.app

import android.content.Context
import android.os.Handler
import androidx.media3.common.util.UnstableApi
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegVideoRenderer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.video.VideoRendererEventListener
import java.util.ArrayList

/**
 * SW 模式下的 FFmpeg 视频软解渲染器：
 * - [preferFfmpeg] = true：排在系统 MediaCodec 之前，用于 Hi10P/10bit AVC 等；
 * - [includeFfmpegFallback] = true：排在 MediaCodec 之后，仅在系统软件解码器
 *   不支持当前格式（如未带文件名标记的 10bit）时兜底。
 */
@UnstableApi
class FfmpegRenderersFactory(
    context: Context,
    private val preferFfmpeg: Boolean,
    private val includeFfmpegFallback: Boolean = false
) : DefaultRenderersFactory(context) {

    private fun createFfmpegRenderer(
        allowedVideoJoiningTimeMs: Long,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener
    ): Renderer = FfmpegVideoRenderer(
        allowedVideoJoiningTimeMs,
        eventHandler,
        eventListener,
        DefaultRenderersFactory.MAX_DROPPED_VIDEO_FRAME_COUNT_TO_NOTIFY
    )

    override fun buildVideoRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        eventHandler: Handler,
        eventListener: VideoRendererEventListener,
        allowedVideoJoiningTimeMs: Long,
        out: ArrayList<Renderer>
    ) {
        val available = FfmpegLibrary.isAvailable()
        AppLog.log(
            "CODEC",
            "ffmpeg available=$available version=${FfmpegLibrary.getVersion()} " +
                "supportsAvc=${FfmpegLibrary.supportsFormat("video/avc")} " +
                "prefer=$preferFfmpeg fallback=$includeFfmpegFallback"
        )
        if (preferFfmpeg && available) {
            out.add(createFfmpegRenderer(allowedVideoJoiningTimeMs, eventHandler, eventListener))
        }
        super.buildVideoRenderers(
            context,
            extensionRendererMode,
            mediaCodecSelector,
            enableDecoderFallback,
            eventHandler,
            eventListener,
            allowedVideoJoiningTimeMs,
            out
        )
        if (!preferFfmpeg && includeFfmpegFallback && available) {
            out.add(createFfmpegRenderer(allowedVideoJoiningTimeMs, eventHandler, eventListener))
        }
    }
}
