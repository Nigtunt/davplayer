package com.davplayer.app.ios.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.put
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.contentType
import io.ktor.http.takeFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

const val VIDEO_SYNC_FILENAME = "video-history.json"
const val VIDEO_SYNC_VERSION = 1
const val VIDEO_SYNC_MAX_ITEMS = 200
const val VIDEO_SYNC_TOMBSTONE_TTL_MS = 30L * 24 * 3600_000L
private const val VIDEO_SYNC_THROTTLE_MS = 30_000L

data class SyncVideoRecord(
    val key: String,
    val href: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val deletedAt: Long = 0L
) {
    val isActive: Boolean get() = deletedAt == 0L || updatedAt > deletedAt
    val eventTime: Long get() = maxOf(updatedAt, deletedAt)
}

data class VideoSyncTarget(
    val fileUrl: String,
    val user: String,
    val pass: String
)

data class VideoSyncResult(
    val ok: Boolean,
    val message: String,
    val changed: Boolean = false,
    val syncedAt: Long = 0L
)

private const val SYNC_HEX = "0123456789ABCDEF"

private fun isHexDigit(c: Char): Boolean =
    c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

/** 仅按 UTF-8 %XX 解码，不把 '+' 转成空格 */
internal fun percentDecodeUtf8(s: String): String {
    if (!s.contains('%')) return s
    val bytes = ArrayList<Byte>(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%' && i + 2 < s.length && isHexDigit(s[i + 1]) && isHexDigit(s[i + 2])) {
            bytes.add(s.substring(i + 1, i + 3).toInt(16).toByte())
            i += 3
            continue
        }
        val chunkEnd = if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) {
            i + 2
        } else {
            i + 1
        }
        for (b in s.substring(i, chunkEnd).encodeToByteArray()) {
            bytes.add(b)
        }
        i = chunkEnd
    }
    return bytes.toByteArray().decodeToString()
}

/** 编码单个路径段，保留已有合法 %XX 转义且不二次编码 */
private fun encodeSegmentPreservingEscapes(segment: String): String {
    val sb = StringBuilder(segment.length * 2)
    val plain = StringBuilder()

    fun flushPlain() {
        if (plain.isEmpty()) return
        for (b in plain.toString().encodeToByteArray()) {
            val v = b.toInt() and 0xFF
            val c = v.toChar()
            val safe = v < 128 && (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' ||
                c == '-' || c == '_' || c == '.' || c == '~')
            if (safe) {
                sb.append(c)
            } else {
                sb.append('%').append(SYNC_HEX[v shr 4]).append(SYNC_HEX[v and 0x0F])
            }
        }
        plain.setLength(0)
    }

    var i = 0
    while (i < segment.length) {
        val c = segment[i]
        if (c == '%' && i + 2 < segment.length && isHexDigit(segment[i + 1]) && isHexDigit(segment[i + 2])) {
            flushPlain()
            sb.append('%').append(segment[i + 1].uppercaseChar()).append(segment[i + 2].uppercaseChar())
            i += 3
        } else {
            plain.append(c)
            i++
        }
    }
    flushPlain()
    return sb.toString()
}

fun encodePathSegments(path: String): String {
    val parts = path.split('/').filter { it.isNotEmpty() }
    if (parts.isEmpty()) return "/"
    return "/" + parts.joinToString("/") { encodeSegmentPreservingEscapes(it) }
}

/**
 * 跨端规范化视频路径 Key（与 Android 端保持完全一致）：
 * 去除 scheme/host/port、query 与 fragment，逐段 UTF-8 %XX 解码，保留 '+'，去除多余斜杠。
 */
fun canonicalVideoKey(rawPath: String): String {
    var s = rawPath.trim()
    if (s.isEmpty()) return ""
    if (s.startsWith("http://", ignoreCase = true) || s.startsWith("https://", ignoreCase = true)) {
        val rest = s.substringAfter("://")
        val slash = rest.indexOf('/')
        s = if (slash < 0) "" else rest.substring(slash)
    }
    s = s.substringBefore('#').substringBefore('?')
    val segments = s.split('/')
        .filter { it.isNotEmpty() }
        .map { percentDecodeUtf8(it) }
    if (segments.isEmpty()) return ""
    return "/" + segments.joinToString("/")
}

internal fun sourceOriginOf(rawUrl: String): String? {
    val s = rawUrl.trim()
    val sep = s.indexOf("://")
    if (sep <= 0) return null
    val scheme = s.substring(0, sep).lowercase()
    if (scheme != "http" && scheme != "https") return null
    val rest = s.substring(sep + 3)
    val authority = rest.substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isBlank()) return null
    return "$scheme://${authority.lowercase()}"
}

internal fun sourceRootPathOf(rawUrl: String): String {
    val s = rawUrl.trim().trimEnd('/')
    val sep = s.indexOf("://")
    val rest = if (sep >= 0) s.substring(sep + 3) else s
    val slash = rest.indexOf('/')
    val path = if (slash < 0) "/" else rest.substring(slash)
    return if (path.endsWith("/")) path else "$path/"
}

fun resolveVideoSyncTarget(
    syncPathInput: String,
    sources: List<DavSource>,
    activeSource: DavSource?
): VideoSyncTarget? {
    val trimmed = syncPathInput.trim()
    if (trimmed.isEmpty()) return null

    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        val clean = trimmed.trimEnd('/')
        val fileUrl = if (clean.lowercase().endsWith(".json")) clean else "$clean/$VIDEO_SYNC_FILENAME"
        val targetOrigin = sourceOriginOf(fileUrl)
        val matched = sources.firstOrNull { sourceOriginOf(it.url) == targetOrigin }
            ?: activeSource
            ?: sources.firstOrNull()
        return VideoSyncTarget(
            fileUrl = fileUrl,
            user = matched?.user.orEmpty(),
            pass = matched?.pass.orEmpty()
        )
    }

    val source = activeSource ?: sources.firstOrNull() ?: return null
    val origin = sourceOriginOf(source.url) ?: return null
    val rootPath = sourceRootPathOf(source.url)
    val davIdx = rootPath.indexOf("/dav/")
    val davPrefix = if (davIdx >= 0) rootPath.substring(0, davIdx + 4) else null

    val rel = "/" + trimmed.trim('/')
    val combinedPath = if (davPrefix != null) {
        if (rel == davPrefix || rel.startsWith("$davPrefix/")) rel else "$davPrefix$rel"
    } else {
        val basePath = rootPath.trimEnd('/')
        if (basePath.isNotEmpty() && (rel == basePath || rel.startsWith("$basePath/"))) rel
        else "$basePath$rel"
    }
    val encodedPath = encodePathSegments(combinedPath)
    val finalPath = if (encodedPath.lowercase().endsWith(".json")) encodedPath
    else "$encodedPath/$VIDEO_SYNC_FILENAME"

    return VideoSyncTarget(
        fileUrl = "$origin$finalPath",
        user = source.user,
        pass = source.pass
    )
}

private fun pickNewer(a: SyncVideoRecord, b: SyncVideoRecord): Pair<SyncVideoRecord, SyncVideoRecord> {
    return when {
        a.eventTime > b.eventTime -> a to b
        b.eventTime > a.eventTime -> b to a
        a.isActive && !b.isActive -> a to b
        b.isActive && !a.isActive -> b to a
        a.positionMs >= b.positionMs -> a to b
        else -> b to a
    }
}

private fun indexByKey(items: List<SyncVideoRecord>): Map<String, SyncVideoRecord> {
    val map = LinkedHashMap<String, SyncVideoRecord>()
    for (raw in items) {
        val key = raw.key.ifBlank { canonicalVideoKey(raw.href) }
        if (key.isEmpty()) continue
        val normalized = raw.copy(key = key)
        val existing = map[key]
        if (existing == null) {
            map[key] = normalized
        } else {
            val (winner, loser) = pickNewer(existing, normalized)
            map[key] = if (winner.isActive) {
                winner.copy(
                    deletedAt = 0L,
                    durationMs = if (winner.durationMs > 0L) winner.durationMs else loser.durationMs,
                    href = winner.href.ifBlank { loser.href },
                    title = winner.title.ifBlank { loser.title }
                )
            } else {
                winner
            }
        }
    }
    return map
}

fun mergeVideoRecords(
    local: List<SyncVideoRecord>,
    remote: List<SyncVideoRecord>,
    nowMs: Long = nowMillis()
): List<SyncVideoRecord> {
    val localMap = indexByKey(local)
    val remoteMap = indexByKey(remote)
    val allKeys = localMap.keys + remoteMap.keys

    val active = ArrayList<SyncVideoRecord>()
    val tombstones = ArrayList<SyncVideoRecord>()

    for (key in allKeys) {
        val l = localMap[key]
        val r = remoteMap[key]
        val merged = when {
            l == null -> r!!
            r == null -> l
            else -> {
                val (winner, loser) = pickNewer(l, r)
                if (winner.isActive) {
                    winner.copy(
                        deletedAt = 0L,
                        durationMs = if (winner.durationMs > 0L) winner.durationMs else loser.durationMs,
                        href = winner.href.ifBlank { loser.href },
                        title = winner.title.ifBlank { loser.title }
                    )
                } else {
                    winner
                }
            }
        }
        if (merged.isActive) {
            active.add(merged.copy(deletedAt = 0L))
        } else if (nowMs - merged.deletedAt <= VIDEO_SYNC_TOMBSTONE_TTL_MS) {
            tombstones.add(merged)
        }
    }

    val keptActive = active.sortedByDescending { it.updatedAt }.take(VIDEO_SYNC_MAX_ITEMS)
    val keptTombstones = tombstones.sortedByDescending { it.deletedAt }.take(VIDEO_SYNC_MAX_ITEMS)
    return keptActive + keptTombstones
}

fun recordsContentEquals(a: List<SyncVideoRecord>, b: List<SyncVideoRecord>): Boolean {
    val mapA = indexByKey(a)
    val mapB = indexByKey(b)
    if (mapA.size != mapB.size) return false
    for ((key, ra) in mapA) {
        val rb = mapB[key] ?: return false
        if (ra.positionMs != rb.positionMs ||
            ra.durationMs != rb.durationMs ||
            ra.updatedAt != rb.updatedAt ||
            ra.deletedAt != rb.deletedAt
        ) {
            return false
        }
    }
    return true
}

private val syncJson = Json { ignoreUnknownKeys = true; isLenient = true }

fun parseSyncPayload(json: String): List<SyncVideoRecord> {
    if (json.isBlank()) return emptyList()
    val root = syncJson.parseToJsonElement(json).jsonObject
    val arr = root["items"]?.jsonArray ?: return emptyList()
    val out = ArrayList<SyncVideoRecord>(arr.size)
    for (el in arr) {
        val o = runCatching { el.jsonObject }.getOrNull() ?: continue
        val href = o["href"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val key = o["key"]?.jsonPrimitive?.contentOrNull?.ifBlank { canonicalVideoKey(href) }
            ?: canonicalVideoKey(href)
        if (key.isEmpty()) continue
        out.add(
            SyncVideoRecord(
                key = key,
                href = href,
                title = o["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                positionMs = (o["positionMs"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L),
                durationMs = (o["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L),
                updatedAt = (o["updatedAt"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L),
                deletedAt = (o["deletedAt"]?.jsonPrimitive?.longOrNull ?: 0L).coerceAtLeast(0L)
            )
        )
    }
    return out
}

fun encodeSyncPayload(items: List<SyncVideoRecord>, updatedAt: Long = nowMillis()): String {
    val root = buildJsonObject {
        put("version", VIDEO_SYNC_VERSION)
        put("updatedAt", updatedAt)
        put("items", buildJsonArray {
            for (item in items) {
                add(buildJsonObject {
                    put("key", item.key)
                    put("href", item.href)
                    put("title", item.title)
                    put("positionMs", item.positionMs)
                    put("durationMs", item.durationMs)
                    put("updatedAt", item.updatedAt)
                    put("deletedAt", item.deletedAt)
                })
            }
        })
    }
    return syncJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), root)
}

object VideoSyncManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    private val http = HttpClient {
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 30_000
            socketTimeoutMillis = 30_000
        }
    }

    private var lastAutoSyncMs = 0L
    private var pendingImmediate = false

    var syncing by mutableStateOf(false)
        private set

    var lastSyncedAt by mutableStateOf(0L)
        private set

    var lastError by mutableStateOf<String?>(null)
        private set

    private fun buildRequestUrl(rawUrl: String): Url {
        val origin = sourceOriginOf(rawUrl) ?: return Url(rawUrl)
        val originUrl = Url("$origin/")
        val pathPart = rawUrl.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
        return URLBuilder().apply {
            protocol = originUrl.protocol
            host = originUrl.host
            port = originUrl.port
            encodedPathSegments = pathPart.split('/').filter { it.isNotEmpty() }
        }.build()
    }

    fun syncInBackground(immediate: Boolean = false) {
        if (SourceStore.videoSyncPath.isBlank()) return
        val now = nowMillis()
        if (!immediate && now - lastAutoSyncMs < VIDEO_SYNC_THROTTLE_MS) return

        if (mutex.isLocked) {
            if (immediate) pendingImmediate = true
            return
        }

        scope.launch {
            syncNow(forceUploadIfMissing = false)
            while (pendingImmediate) {
                pendingImmediate = false
                if (SourceStore.videoSyncPath.isBlank()) break
                syncNow(forceUploadIfMissing = false)
            }
        }
    }

    suspend fun syncNow(forceUploadIfMissing: Boolean = false): VideoSyncResult {
        if (!mutex.tryLock()) {
            return VideoSyncResult(false, "正在同步中，请稍候")
        }
        try {
            withContext(Dispatchers.Main) { syncing = true }
            val target = resolveVideoSyncTarget(
                SourceStore.videoSyncPath,
                SourceStore.sources,
                SourceStore.sources.firstOrNull()
            ) ?: return finishError("未配置视频同步目录或 WebDAV 源")

            val (remote, remoteMissing) = fetchRemote(target)
            val local = SourceStore.allRecordsForSync()
            val now = nowMillis()
            val merged = mergeVideoRecords(local, remote, now)

            val localChanged = !recordsContentEquals(local, merged)
            if (localChanged) {
                withContext(Dispatchers.Main) {
                    SourceStore.applySyncedRecords(merged)
                }
            }

            val needUpload = !recordsContentEquals(remote, merged) ||
                (remoteMissing && (merged.isNotEmpty() || forceUploadIfMissing))
            if (needUpload) {
                val payload = encodeSyncPayload(merged, now)
                putRemote(target, payload)
            }

            lastAutoSyncMs = now
            withContext(Dispatchers.Main) {
                SourceStore.updateVideoSyncLastAt(now)
                lastSyncedAt = now
                lastError = null
            }
            val activeCount = merged.count { it.isActive }
            val msg = when {
                localChanged && needUpload -> "✓ 已双向合并（$activeCount 条记录）"
                localChanged -> "✓ 已拉取远端进度（$activeCount 条记录）"
                needUpload -> "✓ 已上传进度（$activeCount 条记录）"
                else -> "✓ 已是最新（$activeCount 条记录）"
            }
            AppLog.info("Sync", "视频进度同步完成: $msg")
            return VideoSyncResult(ok = true, message = msg, changed = localChanged, syncedAt = now)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = e.message ?: "同步失败"
            AppLog.warn("Sync", "视频进度同步失败: $msg")
            return finishError(msg)
        } finally {
            withContext(Dispatchers.Main) { syncing = false }
            mutex.unlock()
        }
    }

    private suspend fun finishError(msg: String): VideoSyncResult {
        withContext(Dispatchers.Main) { lastError = msg }
        return VideoSyncResult(ok = false, message = msg)
    }

    private suspend fun fetchRemote(target: VideoSyncTarget): Pair<List<SyncVideoRecord>, Boolean> =
        withContext(Dispatchers.Default) {
            val response = http.request {
                url.takeFrom(buildRequestUrl(target.fileUrl))
                method = HttpMethod.Get
                if (target.user.isNotBlank()) {
                    header(HttpHeaders.Authorization, "Basic " + base64("${target.user}:${target.pass}"))
                }
            }
            val code = response.status.value
            when {
                code == 404 -> emptyList<SyncVideoRecord>() to true
                code == 401 || code == 403 ->
                    throw IllegalStateException("同步读取失败 (HTTP $code)：请检查 WebDAV 账号和权限")
                code !in 200..299 ->
                    throw IllegalStateException("同步读取失败：HTTP $code")
                else -> {
                    val body = response.bodyAsText()
                    if (body.isBlank()) emptyList<SyncVideoRecord>() to false
                    else parseSyncPayload(body) to false
                }
            }
        }

    private suspend fun putRemote(target: VideoSyncTarget, jsonBody: String) =
        withContext(Dispatchers.Default) {
            val response = http.put {
                url.takeFrom(buildRequestUrl(target.fileUrl))
                if (target.user.isNotBlank()) {
                    header(HttpHeaders.Authorization, "Basic " + base64("${target.user}:${target.pass}"))
                }
                contentType(ContentType.Application.Json)
                setBody(jsonBody)
            }
            val code = response.status.value
            when {
                code == 401 || code == 403 ->
                    throw IllegalStateException("同步写入失败 (HTTP $code)：请在 OpenList 检查账号的 WebDAV 管理权限")
                code == 404 || code == 409 ->
                    throw IllegalStateException("同步写入失败 (HTTP $code)：请确认同步目录已在 OpenList 中挂载且存在")
                code !in 200..299 ->
                    throw IllegalStateException("同步写入失败：HTTP $code")
            }
        }
}
