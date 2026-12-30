package com.davplayer.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

private const val PRIVACY_PIN_ITERATIONS = 4096
private const val LEGACY_PRIVACY_SALT = "davplayer-legacy-pin-v1"
// 旧版默认暗码的加盐摘要，兼容未配置过自定义暗码的老用户；不保存明文。
private const val LEGACY_PRIVACY_PIN_HASH =
    "7bbbb5eeffc6a1c7769089b9657a0e70efc300be4b3bd3d0ab8e99299f3ab130"
// 兼容更早版本内置暗码的摘要，避免老用户升级后被锁在门外。
private const val OLD_LEGACY_PRIVACY_PIN_HASH =
    "d929db26592328c6c9a581f6149b27dadc3dd5649b802049b8e1b89213dbb907"

data class DavSource(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val url: String,
    val user: String,
    val pass: String
)

class Settings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    // ---------- 多 WebDAV 源 ----------

    fun getSources(): List<DavSource> {
        val json = sp.getString("sources", null)
        if (json != null) {
            return runCatching {
                val arr = JSONArray(json)
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    DavSource(
                        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                        name = o.optString("name"),
                        url = o.optString("url"),
                        user = o.optString("user"),
                        pass = o.optString("pass")
                    )
                }
            }.getOrDefault(emptyList())
        }
        // 迁移旧的单源配置
        val legacyUrl = sp.getString("serverUrl", "") ?: ""
        if (legacyUrl.isBlank()) return emptyList()
        val migrated = listOf(
            DavSource(
                id = "default",
                name = "默认源",
                url = legacyUrl,
                user = sp.getString("username", "") ?: "",
                pass = sp.getString("password", "") ?: ""
            )
        )
        saveSources(migrated)
        return migrated
    }

    fun saveSources(list: List<DavSource>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("url", s.url)
                put("user", s.user)
                put("pass", s.pass)
            })
        }
        sp.edit().putString("sources", arr.toString()).apply()
    }

    var activeSourceId: String?
        get() = sp.getString("activeSourceId", null)
        set(v) = sp.edit().putString("activeSourceId", v).apply()

    fun activeSource(): DavSource? {
        val list = getSources()
        return list.firstOrNull { it.id == activeSourceId } ?: list.firstOrNull()
    }

    /** 长按屏幕时的倍速 */
    var longPressSpeed: Float
        get() = sp.getFloat("longPressSpeed", 2.0f)
        set(v) = sp.edit().putFloat("longPressSpeed", v).apply()

    /** 解码方式："hw" 硬件优先（默认）| "sw" 软件优先（修复部分视频硬解卡顿） */
    var decodeMode: String
        get() = sp.getString("decodeMode", "hw") ?: "hw"
        set(v) = sp.edit().putString("decodeMode", v).apply()

    /** 上次浏览的目录 */
    var lastPath: String?
        get() = sp.getString("lastPath", null)
        set(v) = sp.edit().putString("lastPath", v).apply()

    /** 上次移动文件的目标目录（按源隔离） */
    fun lastMovePath(sourceId: String): String? =
        sp.getString("lastMovePath.$sourceId", null)?.takeIf { it.isNotBlank() }

    fun setLastMovePath(sourceId: String, path: String) {
        sp.edit().putString("lastMovePath.$sourceId", path).apply()
    }

    /** 浏览页文件夹视图：列表 / 图标 */
    var browseGridView: Boolean
        get() = sp.getBoolean("browseGridView", false)
        set(v) = sp.edit().putBoolean("browseGridView", v).apply()

    /** name | size | modified */
    var browseSortMode: String
        get() = sp.getString("browseSortMode", "name") ?: "name"
        set(v) = sp.edit().putString("browseSortMode", v).apply()

    /** 隐私模式：开启后启动显示计算器，输入暗码才进入应用；默认关闭 */
    var privacyMode: Boolean
        get() = sp.getBoolean("privacyMode", false)
        set(v) = sp.edit().putBoolean("privacyMode", v).apply()

    // ---------- 隐私暗码：只保存加盐哈希，不落明文 ----------

    fun hasPrivacyPin(): Boolean =
        !sp.getString("privacyPinHash", null).isNullOrBlank()

    /** 设置/修改暗码；返回是否成功。PIN 只保存加盐 SHA-256 摘要。 */
    fun setPrivacyPin(pin: String): Boolean {
        if (!pin.matches(Regex("^[1-9]\\d{5,11}$"))) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        val hash = derivePrivacyPin(pin, salt, PRIVACY_PIN_ITERATIONS)
        sp.edit()
            .putString("privacyPinSalt", salt)
            .putString("privacyPinHash", hash)
            .putInt("privacyPinIterations", PRIVACY_PIN_ITERATIONS)
            .apply()
        return true
    }

    fun verifyPrivacyPin(pin: String): Boolean {
        if (!pin.matches(Regex("^[1-9]\\d{5,11}$"))) return false
        val storedHash = sp.getString("privacyPinHash", null)
        if (!storedHash.isNullOrBlank()) {
            val salt = sp.getString("privacyPinSalt", null) ?: return false
            val iterations = sp.getInt("privacyPinIterations", PRIVACY_PIN_ITERATIONS)
                .coerceAtLeast(1)
            return constantTimeEquals(
                storedHash,
                derivePrivacyPin(pin, salt, iterations)
            )
        }
        // 旧版本没有保存过自定义暗码的用户，继续兼容旧默认暗码。
        // 这里只比较摘要，不在代码/设置界面写明文。
        val derived = derivePrivacyPin(pin, LEGACY_PRIVACY_SALT, PRIVACY_PIN_ITERATIONS)
        return constantTimeEquals(LEGACY_PRIVACY_PIN_HASH, derived) ||
            constantTimeEquals(OLD_LEGACY_PRIVACY_PIN_HASH, derived)
    }

    private fun derivePrivacyPin(pin: String, salt: String, iterations: Int): String {
        var digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        repeat(iterations - 1) {
            digest = MessageDigest.getInstance("SHA-256").digest(digest)
        }
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    // ---------- Komga 服务器 ----------

    var komgaUrl: String
        get() = sp.getString("komgaUrl", "") ?: ""
        set(v) = sp.edit().putString("komgaUrl", v).apply()

    var komgaUser: String
        get() = sp.getString("komgaUser", "") ?: ""
        set(v) = sp.edit().putString("komgaUser", v).apply()

    var komgaPass: String
        get() = sp.getString("komgaPass", "") ?: ""
        set(v) = sp.edit().putString("komgaPass", v).apply()

    /** "system" | "light" | "dark"；默认跟随系统 */
    var themeMode: String
        get() = sp.getString("themeMode", "system") ?: "system"
        set(v) = sp.edit().putString("themeMode", v).apply()

    // ---------- 视频进度 WebDAV 同步 ----------

    /** 相对当前 WebDAV 源的挂载路径（如 /local）或完整 WebDAV URL */
    var videoSyncPath: String
        get() = sp.getString("videoSyncPath", "") ?: ""
        set(v) = sp.edit().putString("videoSyncPath", v).apply()

    var videoSyncLastAt: Long
        get() = sp.getLong("videoSyncLastAt", 0L)
        set(v) = sp.edit().putLong("videoSyncLastAt", v).apply()

    var videoSyncLastCount: Int
        get() = sp.getInt("videoSyncLastCount", -1)
        set(v) = sp.edit().putInt("videoSyncLastCount", v).apply()

    var videoSyncLastSummary: String
        get() = sp.getString("videoSyncLastSummary", "") ?: ""
        set(v) = sp.edit().putString("videoSyncLastSummary", v).apply()

    // ---------- 字幕样式偏好 ----------

    var subtitleSizePreset: String
        get() = sp.getString("subtitleSizePreset", "normal") ?: "normal"
        set(v) = sp.edit().putString("subtitleSizePreset", v).apply()

    var subtitleBackdrop: String
        get() = sp.getString("subtitleBackdrop", "outline") ?: "outline"
        set(v) = sp.edit().putString("subtitleBackdrop", v).apply()

    var subtitleColor: String
        get() = sp.getString("subtitleColor", "white") ?: "white"
        set(v) = sp.edit().putString("subtitleColor", v).apply()

    var subtitlePosition: String
        get() = sp.getString("subtitlePosition", "mid") ?: "mid"
        set(v) = sp.edit().putString("subtitlePosition", v).apply()
}

data class HistoryItem(
    val href: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val deletedAt: Long = 0L
) {
    val isActive: Boolean get() = deletedAt == 0L || updatedAt > deletedAt
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

class HistoryStore(private val ctx: Context) {

    companion object {
        /** 多个 HistoryStore 实例（Activity、后台同步）共享同一把锁，避免并发读改写 history.json */
        private val LOCK = Any()
    }

    private val file: File get() = File(ctx.filesDir, "history.json")
    private val coverDir: File get() = File(ctx.filesDir, "covers").apply { mkdirs() }

    fun coverFile(href: String): File = File(coverDir, md5(href) + ".jpg")

    private fun md5(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray())
            .joinToString("") { "%02x".format(it) }

    fun listAllIncludingDeleted(): List<HistoryItem> = synchronized(LOCK) {
        if (!file.exists()) {
            emptyList()
        } else {
            runCatching {
                val arr = JSONArray(file.readText())
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    HistoryItem(
                        href = o.getString("href"),
                        title = o.optString("title"),
                        positionMs = o.optLong("positionMs"),
                        durationMs = o.optLong("durationMs"),
                        updatedAt = o.optLong("updatedAt"),
                        deletedAt = o.optLong("deletedAt", 0L)
                    )
                }
            }.getOrDefault(emptyList())
        }
    }

    fun list(): List<HistoryItem> = synchronized(LOCK) {
        listAllIncludingDeleted()
            .filter { it.isActive }
            .sortedByDescending { it.updatedAt }
    }

    fun get(href: String): HistoryItem? = synchronized(LOCK) {
        val targetKey = canonicalVideoKey(href)
        val active = list()
        val byKey = if (targetKey.isNotEmpty()) {
            active.firstOrNull { canonicalVideoKey(it.href) == targetKey }
        } else {
            null
        }
        byKey ?: active.firstOrNull { it.href == href }
    }

    private fun writeAll(items: List<HistoryItem>) {
        val now = System.currentTimeMillis()
        val active = items
            .filter { it.isActive }
            .sortedByDescending { it.updatedAt }
            .take(VIDEO_SYNC_MAX_ITEMS)
        val tombstones = items
            .filter { !it.isActive && now - it.deletedAt <= VIDEO_SYNC_TOMBSTONE_TTL_MS }
            .sortedByDescending { it.deletedAt }
            .take(VIDEO_SYNC_MAX_ITEMS)
        val arr = JSONArray()
        (active + tombstones).forEach { h ->
            arr.put(JSONObject().apply {
                put("href", h.href)
                put("title", h.title)
                put("positionMs", h.positionMs)
                put("durationMs", h.durationMs)
                put("updatedAt", h.updatedAt)
                if (h.deletedAt > 0L) put("deletedAt", h.deletedAt)
            })
        }
        val text = arr.toString()
        val tmp = File(ctx.filesDir, "history.json.tmp")
        runCatching {
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.writeText(text)
                tmp.delete()
            }
        }.onFailure {
            file.writeText(text)
            tmp.delete()
        }
    }

    fun upsert(item: HistoryItem) = synchronized(LOCK) {
        val key = canonicalVideoKey(item.href)
        val all = listAllIncludingDeleted()
        val existing = all.firstOrNull {
            it.href == item.href || (key.isNotEmpty() && canonicalVideoKey(it.href) == key)
        }
        val others = all.filterNot {
            it.href == item.href || (key.isNotEmpty() && canonicalVideoKey(it.href) == key)
        }
        val merged = item.copy(
            durationMs = if (item.durationMs > 0L) item.durationMs else existing?.durationMs ?: 0L,
            // 进度位置没变时保留原 updatedAt，避免打开视频/停留在起点也刷新时间，
            // 进而在 LWW 合并里覆盖另一台设备的较新进度
            updatedAt = if (existing != null && existing.isActive && existing.positionMs == item.positionMs) {
                existing.updatedAt
            } else {
                item.updatedAt
            },
            deletedAt = 0L
        )
        writeAll(others + merged)
    }

    fun remove(href: String) {
        synchronized(LOCK) {
            val key = canonicalVideoKey(href)
            val all = listAllIncludingDeleted()
            val existing = all.firstOrNull {
                it.href == href || (key.isNotEmpty() && canonicalVideoKey(it.href) == key)
            }
            val others = all.filterNot {
                it.href == href || (key.isNotEmpty() && canonicalVideoKey(it.href) == key)
            }
            val now = System.currentTimeMillis()
            val tombstone = HistoryItem(
                href = existing?.href ?: href,
                title = existing?.title.orEmpty(),
                positionMs = 0L,
                durationMs = existing?.durationMs ?: 0L,
                updatedAt = existing?.updatedAt ?: now,
                deletedAt = maxOf(now, (existing?.updatedAt ?: 0L) + 1L)
            )
            writeAll(others + tombstone)
            coverFile(href).delete()
        }
    }

    /** 批量删除播放历史（一次读写，保留同步墓碑） */
    fun removeAll(hrefs: Collection<String>) {
        if (hrefs.isEmpty()) return
        synchronized(LOCK) {
            val rawSet = hrefs.toSet()
            val keySet = hrefs.mapNotNull { canonicalVideoKey(it).takeIf(String::isNotEmpty) }.toSet()
            val all = listAllIncludingDeleted()
            val now = System.currentTimeMillis()
            val kept = mutableListOf<HistoryItem>()
            val tombstones = mutableListOf<HistoryItem>()
            val matchedKeys = mutableSetOf<String>()

            all.forEach { item ->
                val itemKey = canonicalVideoKey(item.href)
                val hit = item.href in rawSet || (itemKey.isNotEmpty() && itemKey in keySet)
                if (hit) {
                    if (itemKey.isNotEmpty()) matchedKeys.add(itemKey)
                    tombstones.add(
                        HistoryItem(
                            href = item.href,
                            title = item.title,
                            positionMs = 0L,
                            durationMs = item.durationMs,
                            updatedAt = item.updatedAt,
                            deletedAt = maxOf(now, item.updatedAt + 1L)
                        )
                    )
                } else {
                    kept.add(item)
                }
            }
            hrefs.forEach { href ->
                val key = canonicalVideoKey(href)
                if (key.isEmpty() || key !in matchedKeys) {
                    tombstones.add(
                        HistoryItem(
                            href = href,
                            title = "",
                            positionMs = 0L,
                            durationMs = 0L,
                            updatedAt = now,
                            deletedAt = now + 1L
                        )
                    )
                }
            }
            writeAll(kept + tombstones)
            hrefs.forEach { coverFile(it).delete() }
        }
    }

    fun applyMerged(records: List<SyncVideoRecord>) = synchronized(LOCK) {
        val existingByKey = listAllIncludingDeleted()
            .associateBy { canonicalVideoKey(it.href) }
        val converted = records.map { r ->
            val key = r.key.ifBlank { canonicalVideoKey(r.href) }
            val localHref = existingByKey[key]?.href
            val resolvedHref = localHref ?: r.href.ifBlank { encodePathSegments(key) }
            HistoryItem(
                href = resolvedHref,
                title = r.title,
                positionMs = r.positionMs,
                durationMs = r.durationMs,
                updatedAt = r.updatedAt,
                deletedAt = if (r.isActive) 0L else r.deletedAt
            )
        }
        writeAll(converted)
    }
}

fun formatMs(ms: Long): String {
    if (ms < 0) return "--:--"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toFloat())
    bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toFloat())
    bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toFloat())
    else -> "$bytes B"
}
