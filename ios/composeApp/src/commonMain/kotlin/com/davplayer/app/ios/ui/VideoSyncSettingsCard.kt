package com.davplayer.app.ios.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.davplayer.app.ios.data.SourceStore
import com.davplayer.app.ios.data.VideoSyncManager
import com.davplayer.app.ios.data.formatSyncTime
import com.davplayer.app.ios.data.resolveVideoSyncTarget
import com.davplayer.app.ios.theme.Brand
import com.davplayer.app.ios.theme.Danger
import com.davplayer.app.ios.theme.Muted
import com.davplayer.app.ios.theme.SurfaceBg
import com.davplayer.app.ios.theme.SurfaceHigh
import kotlinx.coroutines.launch

/** 「我的」里的 WebDAV 视频进度同步配置 */
@Composable
fun VideoSyncSettingsCard() {
    var syncPath by remember { mutableStateOf(SourceStore.videoSyncPath) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val previewTarget = remember(syncPath, SourceStore.sources, SourceStore.activeSourceId) {
        resolveVideoSyncTarget(syncPath, SourceStore.sources, SourceStore.activeSource)
    }
    val enabled = SourceStore.videoSyncPath.isNotBlank()
    val syncing = VideoSyncManager.syncing
    val displayLastSync = if (VideoSyncManager.lastSyncedAt > 0L) VideoSyncManager.lastSyncedAt else SourceStore.videoSyncLastAt
    val displayCount = if (VideoSyncManager.lastSyncedCount >= 0) VideoSyncManager.lastSyncedCount else SourceStore.videoSyncLastCount
    val displaySummary = VideoSyncManager.lastSummary ?: SourceStore.videoSyncLastSummary.takeIf { it.isNotBlank() }
    val activeError = if (enabled) VideoSyncManager.lastError else null

    val (badgeText, badgeFg, badgeBg) = when {
        !enabled -> Triple("未开启", Muted, SurfaceHigh)
        syncing -> Triple("同步中…", Brand, Brand.copy(alpha = 0.14f))
        activeError != null -> Triple("同步失败", Danger, Danger.copy(alpha = 0.14f))
        displayLastSync > 0L -> Triple("已同步", Color(0xFF16A34A), Color(0xFF16A34A).copy(alpha = 0.14f))
        else -> Triple("待同步", Brand, Brand.copy(alpha = 0.14f))
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(SurfaceBg, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("视频进度同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(badgeBg)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(badgeText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = badgeFg)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "填写挂载路径（如 /dav/local）自动复用当前 WebDAV 源，也支持完整 URL",
            fontSize = 11.sp,
            color = Muted
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = syncPath,
            onValueChange = { syncPath = it; statusMsg = null },
            label = { Text("同步目录（如 /dav/local 或完整地址）") },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        )

        if (syncPath.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                previewTarget?.let { "目标文件：${it.fileUrl}" }
                    ?: "请先添加至少一个 WebDAV 源，或填写完整 http(s):// 地址",
                fontSize = 11.sp,
                color = if (previewTarget != null) Muted else Danger
            )
        }

        if (enabled) {
            Spacer(Modifier.height(6.dp))
            Text(
                if (displayLastSync > 0L) {
                    buildString {
                        append("上次同步：").append(formatSyncTime(displayLastSync))
                        if (displayCount >= 0) append(" · 云端 ").append(displayCount).append(" 条记录")
                        displaySummary?.let { append(" · ").append(it) }
                    }
                } else {
                    "尚未同步，点击「保存并同步」即可建立云端进度文件"
                },
                fontSize = 11.sp,
                color = Muted
            )
        }

        val shownMsg = statusMsg ?: activeError?.let { "✗ $it" }
        if (shownMsg != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                shownMsg,
                fontSize = 11.sp,
                color = if (shownMsg.startsWith("✓")) Brand else Danger
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                enabled = !syncing,
                shape = RoundedCornerShape(999.dp),
                onClick = {
                    val cleaned = syncPath.trim()
                    SourceStore.updateVideoSyncPath(cleaned)
                    if (cleaned.isEmpty()) {
                        SourceStore.clearVideoSyncStatus()
                        VideoSyncManager.clearStatus()
                        statusMsg = "✓ 已关闭同步"
                        return@Button
                    }
                    scope.launch {
                        statusMsg = null
                        val res = VideoSyncManager.syncNow(forceUploadIfMissing = true)
                        statusMsg = if (res.ok) res.message else "✗ ${res.message}"
                    }
                }
            ) {
                Text(if (syncing) "同步中…" else "保存并同步", fontSize = 12.sp)
            }
            if (enabled) {
                OutlinedButton(
                    enabled = !syncing,
                    shape = RoundedCornerShape(999.dp),
                    onClick = {
                        scope.launch {
                            statusMsg = null
                            val res = VideoSyncManager.syncNow(forceUploadIfMissing = true)
                            statusMsg = if (res.ok) res.message else "✗ ${res.message}"
                        }
                    }
                ) {
                    Text("立即同步", fontSize = 12.sp)
                }
                OutlinedButton(
                    enabled = !syncing,
                    shape = RoundedCornerShape(999.dp),
                    onClick = {
                        syncPath = ""
                        SourceStore.updateVideoSyncPath("")
                        SourceStore.clearVideoSyncStatus()
                        VideoSyncManager.clearStatus()
                        statusMsg = "✓ 已关闭同步"
                    }
                ) {
                    Text("关闭", fontSize = 12.sp)
                }
            }
        }
    }
}
