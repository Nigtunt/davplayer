package com.davplayer.app.ios.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.davplayer.app.ios.data.SourceStore
import com.davplayer.app.ios.data.VideoSyncManager
import com.davplayer.app.ios.data.resolveVideoSyncTarget
import com.davplayer.app.ios.theme.Brand
import com.davplayer.app.ios.theme.Danger
import com.davplayer.app.ios.theme.Muted
import com.davplayer.app.ios.theme.SurfaceBg
import kotlinx.coroutines.launch

/** 「我的」里的 WebDAV 视频进度同步配置 */
@Composable
fun VideoSyncSettingsCard() {
    var syncPath by remember { mutableStateOf(SourceStore.videoSyncPath) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val previewTarget = remember(syncPath, SourceStore.sources) {
        resolveVideoSyncTarget(syncPath, SourceStore.sources, SourceStore.sources.firstOrNull())
    }
    val syncing = VideoSyncManager.syncing
    val displayError = VideoSyncManager.lastError

    Column(
        Modifier
            .fillMaxWidth()
            .background(SurfaceBg, RoundedCornerShape(14.dp))
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("视频进度同步", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(8.dp))
            if (SourceStore.videoSyncPath.isNotBlank()) {
                Text("已开启", fontSize = 10.sp, color = Brand)
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "填写挂载路径（如 /local）自动复用第一个 WebDAV 源，也支持完整 URL",
            fontSize = 11.sp,
            color = Muted
        )
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = syncPath,
            onValueChange = { syncPath = it; statusMsg = null },
            label = { Text("同步目录（如 /local 或完整地址）") },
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

        val shownMsg = statusMsg ?: displayError?.takeIf { SourceStore.videoSyncPath.isNotBlank() }?.let { "✗ $it" }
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
            if (SourceStore.videoSyncPath.isNotBlank()) {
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
                        statusMsg = "✓ 已关闭同步"
                    }
                ) {
                    Text("关闭", fontSize = 12.sp)
                }
            }
        }
    }
}
