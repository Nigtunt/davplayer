package com.davplayer.app.ios.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.random.Random

/** 一个 WebDAV 源（与 Android 端多源配置对应） */
data class DavSource(
    val id: String,
    val name: String,
    val url: String,
    val user: String,
    val pass: String
)

/** 播放进度：续播与“继续观看”用 */
data class PlayProgress(
    val sourceId: String,
    val path: String,
    val name: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    /** 本地缩略图路径（Swift 截帧后写入）；为空时用占位预览 */
    val coverPath: String? = null,
    val deletedAt: Long = 0L
) {
    val isActive: Boolean get() = deletedAt == 0L || updatedAt > deletedAt

    /** 0f..1f，未知时长时返回 0 */
    val fraction: Float
        get() = if (durationMs > 0L) {
            (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

/**
 * 多源与播放历史的本地存储。
 * 用简单的制表符分隔 + 百分号转义，避免为一个字段引入序列化插件。
 */
object SourceStore {
    private const val KEY_SOURCES = "sources.v1"
    private const val KEY_ACTIVE_SOURCE_ID = "activeSourceId"
    private const val KEY_HISTORY = "history.v1"
    private const val KEY_VIDEO_SYNC_PATH = "videoSyncPath"
    private const val KEY_VIDEO_SYNC_LAST_AT = "videoSyncLastAt"
    private const val KEY_VIDEO_SYNC_LAST_COUNT = "videoSyncLastCount"
    private const val KEY_VIDEO_SYNC_LAST_SUMMARY = "videoSyncLastSummary"
    private const val MAX_HISTORY = 200

    var sources: List<DavSource> by mutableStateOf(loadSources())
        private set

    /** 当前选中的 WebDAV 源 id，持久化保存；为空或已失效时回退到第一个源 */
    var activeSourceId: String? by mutableStateOf(
        readSetting(KEY_ACTIVE_SOURCE_ID)?.takeIf { id ->
            id.isNotBlank() && sources.any { it.id == id }
        }
    )
        private set

    /** 当前使用的 WebDAV 源；未选择时回退到第一个源 */
    val activeSource: DavSource?
        get() = sourceById(activeSourceId ?: "") ?: sources.firstOrNull()

    private var allHistory: List<PlayProgress> = loadHistory()

    var history: List<PlayProgress> by mutableStateOf(filterActive(allHistory))
        private set

    /** 相对当前 WebDAV 源的挂载路径（如 /local）或完整 WebDAV URL */
    var videoSyncPath: String by mutableStateOf(readSetting(KEY_VIDEO_SYNC_PATH).orEmpty())
        private set

    var videoSyncLastAt: Long by mutableStateOf(readSetting(KEY_VIDEO_SYNC_LAST_AT)?.toLongOrNull() ?: 0L)
        private set

    var videoSyncLastCount: Int by mutableStateOf(readSetting(KEY_VIDEO_SYNC_LAST_COUNT)?.toIntOrNull() ?: -1)
        private set

    var videoSyncLastSummary: String by mutableStateOf(readSetting(KEY_VIDEO_SYNC_LAST_SUMMARY).orEmpty())
        private set

    fun updateVideoSyncPath(path: String) {
        val cleaned = path.trim()
        videoSyncPath = cleaned
        writeSetting(KEY_VIDEO_SYNC_PATH, cleaned)
    }

    fun updateVideoSyncLastAt(ts: Long) {
        videoSyncLastAt = ts
        writeSetting(KEY_VIDEO_SYNC_LAST_AT, ts.toString())
    }

    fun updateVideoSyncResult(syncedAt: Long, activeCount: Int, summary: String) {
        videoSyncLastAt = syncedAt
        videoSyncLastCount = activeCount
        videoSyncLastSummary = summary
        writeSetting(KEY_VIDEO_SYNC_LAST_AT, syncedAt.toString())
        writeSetting(KEY_VIDEO_SYNC_LAST_COUNT, activeCount.toString())
        writeSetting(KEY_VIDEO_SYNC_LAST_SUMMARY, summary)
    }

    fun clearVideoSyncStatus() {
        videoSyncLastAt = 0L
        videoSyncLastCount = -1
        videoSyncLastSummary = ""
        writeSetting(KEY_VIDEO_SYNC_LAST_AT, "0")
        writeSetting(KEY_VIDEO_SYNC_LAST_COUNT, "-1")
        writeSetting(KEY_VIDEO_SYNC_LAST_SUMMARY, "")
    }

    private fun filterActive(items: List<PlayProgress>): List<PlayProgress> =
        items.filter { it.isActive }.sortedByDescending { it.updatedAt }

    private fun persistHistory(items: List<PlayProgress>) {
        val now = nowMillis()
        val active = items
            .filter { it.isActive }
            .sortedByDescending { it.updatedAt }
            .take(MAX_HISTORY)
        val tombstones = items
            .filter { !it.isActive && now - it.deletedAt <= VIDEO_SYNC_TOMBSTONE_TTL_MS }
            .sortedByDescending { it.deletedAt }
            .take(MAX_HISTORY)
        allHistory = active + tombstones
        history = active
        writeSetting(KEY_HISTORY, allHistory.joinToString("\n") { encodeProgress(it) })
    }

    /** system | light | dark */
    var themeMode: String by mutableStateOf(
        readSetting("themeMode")?.takeIf { it in setOf("system", "light", "dark") } ?: "system"
    )
        private set

    fun updateThemeMode(mode: String) {
        if (mode !in setOf("system", "light", "dark")) return
        themeMode = mode
        writeSetting("themeMode", mode)
    }

    fun newId(): String = Random.nextLong().toString()

    fun sourceById(id: String): DavSource? = sources.firstOrNull { it.id == id }

    fun setActiveSource(id: String) {
        if (sources.none { it.id == id }) return
        activeSourceId = id
        writeSetting(KEY_ACTIVE_SOURCE_ID, id)
    }

    fun addOrUpdate(source: DavSource) {
        val next = if (sources.any { it.id == source.id }) {
            sources.map { if (it.id == source.id) source else it }
        } else {
            sources + source
        }
        sources = next
        writeSetting(KEY_SOURCES, next.joinToString("\n") { encodeSource(it) })
        if (activeSourceId == null || next.none { it.id == activeSourceId }) {
            val nextActive = next.firstOrNull { it.id == source.id }?.id ?: next.firstOrNull()?.id
            activeSourceId = nextActive
            writeSetting(KEY_ACTIVE_SOURCE_ID, nextActive.orEmpty())
        }
    }

    fun remove(sourceId: String) {
        sources = sources.filterNot { it.id == sourceId }
        writeSetting(KEY_SOURCES, sources.joinToString("\n") { encodeSource(it) })
        if (activeSourceId == null || sources.none { it.id == activeSourceId }) {
            val nextActive = sources.firstOrNull()?.id
            activeSourceId = nextActive
            writeSetting(KEY_ACTIVE_SOURCE_ID, nextActive.orEmpty())
        }
        persistHistory(allHistory.filterNot { it.sourceId == sourceId })
    }

    fun record(
        sourceId: String,
        path: String,
        name: String,
        positionMs: Long,
        durationMs: Long,
        coverPath: String? = null
    ) {
        val key = canonicalVideoKey(path)
        val previous = allHistory.firstOrNull {
            (it.sourceId == sourceId && it.path == path) ||
                (key.isNotEmpty() && canonicalVideoKey(it.path) == key)
        }
        val pos = positionMs.coerceAtLeast(0L)
        val dur = durationMs.coerceAtLeast(0L).let { if (it > 0L) it else previous?.durationMs ?: 0L }
        val samePosition = previous != null && previous.isActive && previous.positionMs == pos
        val item = PlayProgress(
            sourceId = sourceId,
            path = path,
            name = name,
            positionMs = pos,
            durationMs = dur,
            // 进度位置没变时保留原 updatedAt，避免打开视频/停在起点也刷新时间，
            // 进而在 LWW 合并里覆盖另一台设备的较新进度
            updatedAt = if (samePosition && previous != null) previous.updatedAt else nowMillis(),
            coverPath = coverPath ?: previous?.coverPath,
            deletedAt = 0L
        )
        val others = allHistory.filterNot {
            (it.sourceId == sourceId && it.path == path) ||
                (key.isNotEmpty() && canonicalVideoKey(it.path) == key)
        }
        persistHistory(listOf(item) + others)
    }

    fun removeHistory(path: String) {
        val key = canonicalVideoKey(path)
        val existing = allHistory.firstOrNull {
            it.path == path || (key.isNotEmpty() && canonicalVideoKey(it.path) == key)
        }
        val others = allHistory.filterNot {
            it.path == path || (key.isNotEmpty() && canonicalVideoKey(it.path) == key)
        }
        val now = nowMillis()
        val tombstone = PlayProgress(
            sourceId = existing?.sourceId.orEmpty(),
            path = existing?.path ?: path,
            name = existing?.name.orEmpty(),
            positionMs = 0L,
            durationMs = existing?.durationMs ?: 0L,
            updatedAt = existing?.updatedAt ?: now,
            coverPath = null,
            deletedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L)
        )
        persistHistory(others + tombstone)
    }

    fun progressFor(sourceId: String, path: String): PlayProgress? {
        val key = canonicalVideoKey(path)
        if (key.isNotEmpty()) {
            history.firstOrNull { it.sourceId == sourceId && canonicalVideoKey(it.path) == key }
                ?.let { return it }
            history.firstOrNull { canonicalVideoKey(it.path) == key }
                ?.let { return it }
        }
        return history.firstOrNull { it.sourceId == sourceId && it.path == path }
    }

    fun allRecordsForSync(): List<SyncVideoRecord> = allHistory.mapNotNull { p ->
        val key = canonicalVideoKey(p.path)
        if (key.isEmpty()) return@mapNotNull null
        SyncVideoRecord(
            key = key,
            href = p.path,
            title = p.name,
            positionMs = p.positionMs,
            durationMs = p.durationMs,
            updatedAt = p.updatedAt,
            deletedAt = p.deletedAt
        )
    }

    fun applySyncedRecords(records: List<SyncVideoRecord>) {
        val existingByKey = allHistory.associateBy { canonicalVideoKey(it.path) }
        val converted = records.map { r ->
            val key = r.key.ifBlank { canonicalVideoKey(r.href) }
            val existing = existingByKey[key]
            val resolvedPath = existing?.path ?: r.href.ifBlank { encodePathSegments(key) }
            val resolvedSourceId = existing?.sourceId?.takeIf { it.isNotBlank() && sourceById(it) != null }
                ?: matchBestSourceId(key)
            PlayProgress(
                sourceId = resolvedSourceId,
                path = resolvedPath,
                name = r.title,
                positionMs = r.positionMs,
                durationMs = r.durationMs,
                updatedAt = r.updatedAt,
                coverPath = existing?.coverPath,
                deletedAt = if (r.isActive) 0L else r.deletedAt
            )
        }
        persistHistory(converted)
    }

    fun sourceMatchesPath(source: DavSource, path: String): Boolean =
        com.davplayer.app.ios.data.sourceMatchesPath(source, path)

    fun resolveSourceForProgress(progress: PlayProgress): DavSource? =
        resolveSourceForProgress(progress, sources, activeSourceId)

    private fun matchBestSourceId(canonicalKey: String): String =
        matchBestSource(canonicalKey, sources, activeSourceId)?.id
            ?: activeSource?.id
            ?: sources.firstOrNull()?.id.orEmpty()

    /** 上次浏览目录（按源隔离） */
    fun lastPath(sourceId: String): String? =
        readSetting("lastPath.$sourceId")?.takeIf { it.isNotBlank() }

    fun setLastPath(sourceId: String, path: String) {
        writeSetting("lastPath.$sourceId", path)
    }

    /** 上次移动文件的目标目录（按源隔离） */
    fun lastMovePath(sourceId: String): String? =
        readSetting("lastMovePath.$sourceId")?.takeIf { it.isNotBlank() }

    fun setLastMovePath(sourceId: String, path: String) {
        writeSetting("lastMovePath.$sourceId", path)
    }

    fun recent(limit: Int = 8): List<PlayProgress> = history.take(limit)

    // ---- 存储格式 ----

    private fun encodeSource(s: DavSource): String =
        listOf(s.id, s.name, s.url, s.user, s.pass).joinToString("\t") { percentEncode(it) }

    private fun encodeProgress(p: PlayProgress): String = listOf(
        p.sourceId,
        p.path,
        p.name,
        p.positionMs.toString(),
        p.durationMs.toString(),
        p.updatedAt.toString(),
        p.coverPath.orEmpty(),
        p.deletedAt.toString()
    ).joinToString("\t") { percentEncode(it) }

    private fun loadSources(): List<DavSource> {
        val raw = readSetting(KEY_SOURCES).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val f = line.split('\t').map { percentDecode(it) }
            if (f.size < 5 || f[0].isBlank()) return@mapNotNull null
            DavSource(id = f[0], name = f[1], url = f[2], user = f[3], pass = f[4])
        }.toList()
    }

    private fun loadHistory(): List<PlayProgress> {
        val raw = readSetting(KEY_HISTORY).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { line ->
            val f = line.split('\t').map { percentDecode(it) }
            if (f.size < 6) return@mapNotNull null
            PlayProgress(
                sourceId = f[0],
                path = f[1],
                name = f[2],
                positionMs = f[3].toLongOrNull() ?: 0L,
                durationMs = f[4].toLongOrNull() ?: 0L,
                updatedAt = f[5].toLongOrNull() ?: 0L,
                // 旧版封面可能截在错误时间点，只保留新版生成的封面
                coverPath = f.getOrNull(6)?.takeIf { it.isNotBlank() && it.endsWith("-v2.jpg") },
                deletedAt = f.getOrNull(7)?.toLongOrNull() ?: 0L
            )
        }.sortedByDescending { it.updatedAt }.toList()
    }
}

/** 源根路径的规范化 key：根路径 "/" 的 canonicalVideoKey 为空串，这里单独保留为 "/" */
private fun sourceRootKey(sourceUrl: String): String {
    val key = canonicalVideoKey(sourceRootPathOf(sourceUrl))
    return if (key.isEmpty()) "/" else key
}

internal fun sourceMatchesPath(source: DavSource, path: String): Boolean {
    val rootKey = sourceRootKey(source.url)
    val targetKey = canonicalVideoKey(path)
    return rootKey.isNotEmpty() && targetKey.isNotEmpty() &&
        (rootKey == "/" || targetKey == rootKey || targetKey.startsWith("$rootKey/"))
}

internal fun matchBestSource(
    canonicalKey: String,
    sources: List<DavSource>,
    activeSourceId: String?
): DavSource? {
    val matched = sources
        .map { s -> s to sourceRootKey(s.url) }
        .filter { (_, rootKey) ->
            rootKey.isNotEmpty() && (canonicalKey == rootKey || canonicalKey.startsWith("$rootKey/") || rootKey == "/")
        }
    val maxLen = matched.maxOfOrNull { it.second.length } ?: return null
    val best = matched.filter { it.second.length == maxLen }
    return best.firstOrNull { it.first.id == activeSourceId }?.first ?: best.first().first
}

internal fun resolveSourceForProgress(
    progress: PlayProgress,
    sources: List<DavSource>,
    activeSourceId: String?
): DavSource? {
    val active = sources.firstOrNull { it.id == activeSourceId } ?: sources.firstOrNull()
    if (active != null && sourceMatchesPath(active, progress.path)) return active
    sources.firstOrNull { it.id == progress.sourceId }
        ?.takeIf { sourceMatchesPath(it, progress.path) }
        ?.let { return it }
    return matchBestSource(canonicalVideoKey(progress.path), sources, activeSourceId)
        ?: active
        ?: sources.firstOrNull()
}

/** 百分号编码：只保留 URL 安全字符，避免制表符/换行破坏存储格式 */
fun percentEncode(s: String): String {
    val bytes = s.encodeToByteArray()
    val sb = StringBuilder(bytes.size * 3)
    for (b in bytes) {
        val v = b.toInt() and 0xFF
        val c = v.toChar()
        val safe = v < 128 && (c.isLetterOrDigit() || c == '-' || c == '_' || c == '.' || c == '~')
        if (safe) {
            sb.append(c)
        } else {
            sb.append('%')
            sb.append(HEX[v shr 4])
            sb.append(HEX[v and 0x0F])
        }
    }
    return sb.toString()
}

private const val HEX = "0123456789ABCDEF"
