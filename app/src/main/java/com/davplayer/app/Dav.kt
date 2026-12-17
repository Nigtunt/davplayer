package com.davplayer.app

import android.util.Xml
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DavEntry(
    val name: String,
    val href: String,
    val isDir: Boolean,
    val size: Long,
    val lastModified: Long = 0L
)

val VIDEO_EXTS = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "ts", "m2ts",
    "webm", "mpg", "mpeg", "rmvb", "rm", "3gp", "m4v", "vob"
)

/**
 * Media3/ExoPlayer 内置解封装器不支持的容器格式：
 * RealMedia（RM/RMVB）与 ASF/WMV 没有对应的 Extractor，只能交给外部播放器。
 */
val UNSUPPORTED_EXTS = setOf("rmvb", "rm", "wmv", "asf")

fun isVideoFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in VIDEO_EXTS

fun isUnsupportedVideo(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in UNSUPPORTED_EXTS

private val DAV_DATE_FORMATS = listOf(
    "EEE, dd MMM yyyy HH:mm:ss zzz",
    "EEE, dd MMM yyyy HH:mm:ss Z",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd HH:mm:ss"
)

fun parseDavTimestamp(raw: String): Long {
    if (raw.isBlank()) return 0L
    DAV_DATE_FORMATS.forEach { pattern ->
        val value = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                .parse(raw)?.time
        }.getOrNull()
        if (value != null) return value
    }
    return 0L
}

fun formatDavModified(ms: Long): String? {
    if (ms <= 0L) return null
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val sameDay = now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
        now.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "'今天' HH:mm" else "MM-dd HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(java.util.Date(ms))
}

/** 文件所在目录，保证以 / 结尾 */
fun davParentPath(href: String): String {
    val parent = href.trimEnd('/').substringBeforeLast('/', "")
    return when {
        parent.isBlank() -> "/"
        parent.endsWith("/") -> parent
        else -> "$parent/"
    }
}

/** 目标目录 + 原文件名（保留服务器返回的已编码文件名） */
fun davTargetPath(dir: String, entry: DavEntry): String {
    val leaf = entry.href.trimEnd('/').substringAfterLast('/').ifBlank {
        java.net.URLEncoder.encode(entry.name, "UTF-8").replace("+", "%20")
    }
    val base = dir.trimEnd('/') + "/" + leaf
    // 集合 MOVE 的 Destination 保留尾部斜杠，兼容更严格的 WebDAV 服务端
    return if (entry.isDir) "$base/" else base
}

/** 把可能是完整 URL（http://host/dav/x）的 href 归一化成服务器路径（/dav/x） */
fun davPathOf(href: String): String {
    val h = href.trim()
    return if (h.startsWith("http://", true) || h.startsWith("https://", true)) {
        runCatching { URI(h).rawPath ?: h }.getOrDefault(h)
    } else h
}

/** 由 WebDAV 源地址推导服务器根路径（已编码），如 /dav/ */
fun webDavRootPath(url: String): String {
    val base = url.trim().trimEnd('/')
    val raw = runCatching { URI(base).rawPath }.getOrNull() ?: "/"
    return if (raw.endsWith("/")) raw else "$raw/"
}

class WebDavClient(baseUrl: String, username: String, password: String) {

    private val base = baseUrl.trim().trimEnd('/')
    private val uri: URI = URI(base)
    private val origin: String = "${uri.scheme}://${uri.authority}"
    private val user = username.trim()
    private val pass = password

    /** 服务器上的 WebDAV 根路径（已编码），如 /dav/ */
    val rootPath: String = webDavRootPath(baseUrl)

    /** WebDAV 前缀（如 /dav）与同源 OpenList/AList API 根地址；WebDAV MOVE 500 时兜底用 */
    private val davPrefix: String? = rootPath.indexOf("/dav/").takeIf { it >= 0 }?.let {
        rootPath.substring(0, it + 4)
    }
    private val apiBase: String? = rootPath.indexOf("/dav/").takeIf { it >= 0 }?.let {
        origin + rootPath.substring(0, it)
    }
    private var openListToken: String? = null
    private var openListFallbackDisabled = false

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(HttpLogInterceptor())
        .build()

    fun authHeaders(): Map<String, String> =
        if (user.isBlank()) emptyMap()
        else mapOf("Authorization" to Credentials.basic(user, pass))

    fun fileUrl(href: String): String =
        if (href.startsWith("http")) href else origin + href

    /** 带账号密码的地址：交给外部播放器时无法附加认证头，只能把凭据拼进 URL */
    fun fileUrlWithCredentials(href: String): String {
        val full = fileUrl(href)
        if (user.isBlank()) return full
        return runCatching {
            val u = URI(full)
            val info = "${encodeUserInfo(user)}:${encodeUserInfo(pass)}"
            URI(u.scheme, info, u.host, u.port, u.path, u.query, u.fragment).toString()
        }.getOrDefault(full)
    }

    private fun encodeUserInfo(s: String): String =
        java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    suspend fun list(path: String): List<DavEntry> = withContext(Dispatchers.IO) {
        val xml = """<?xml version="1.0" encoding="utf-8" ?>""" +
                """<D:propfind xmlns:D="DAV:"><D:prop>""" +
                """<D:displayname/><D:resourcetype/><D:getcontentlength/>""" +
                """<D:getlastmodified/>""" +
                """</D:prop></D:propfind>"""
        val reqBuilder = Request.Builder()
            .url(fileUrl(path))
            .method("PROPFIND", xml.toRequestBody("application/xml; charset=utf-8".toMediaType()))
            .header("Depth", "1")
        authHeaders().forEach { (k, v) -> reqBuilder.header(k, v) }

        http.newCall(reqBuilder.build()).execute().use { resp ->
            if (resp.code !in 200..299) {
                throw IOException("WebDAV 请求失败: HTTP ${resp.code} ${resp.message}")
            }
            val bodyStr = resp.body?.string() ?: return@use emptyList()
            parseMultiStatus(bodyStr, path)
        }
    }

    private fun parseMultiStatus(xml: String, requestedPath: String): List<DavEntry> {
        val parser = Xml.newPullParser()
        parser.setInput(StringReader(xml))
        val result = mutableListOf<DavEntry>()
        var href = StringBuilder()
        var name = StringBuilder()
        var size = StringBuilder()
        var modified = StringBuilder()
        var isDir = false
        var tag = ""
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    tag = parser.name.substringAfter(':')
                    when (tag) {
                        "response" -> {
                            href = StringBuilder(); name = StringBuilder()
                            size = StringBuilder(); modified = StringBuilder(); isDir = false
                        }
                        "collection" -> isDir = true
                    }
                }
                XmlPullParser.TEXT -> when (tag) {
                    "href" -> href.append(parser.text)
                    "displayname" -> name.append(parser.text)
                    "getcontentlength" -> size.append(parser.text)
                    "getlastmodified" -> modified.append(parser.text)
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name.substringAfter(':') == "response") {
                        // 有些服务端返回完整 URL，统一成服务器路径，方便与目录栈/路径链比较
                        val h = davPathOf(href.toString().trim())
                        if (h.isNotEmpty() && !samePath(h, requestedPath)) {
                            val display = name.toString().trim().ifBlank {
                                runCatching {
                                    URLDecoder.decode(h.trimEnd('/').substringAfterLast('/'), "UTF-8")
                                }.getOrDefault(h)
                            }
                            result.add(
                                DavEntry(
                                    name = display,
                                    href = h,
                                    // 部分服务端（AList 某些存储）不返回 <collection/>，
                                    // 目录 href 一定以 "/" 结尾，用这个兜底
                                    isDir = isDir || h.endsWith("/"),
                                    size = size.toString().trim().toLongOrNull() ?: 0L,
                                    lastModified = parseDavTimestamp(modified.toString().trim())
                                )
                            )
                        }
                    }
                    tag = ""
                }
            }
            event = parser.next()
        }
        return result.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    suspend fun delete(path: String) = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(fileUrl(path)).delete()
        authHeaders().forEach { (k, v) -> builder.header(k, v) }
        http.newCall(builder.build()).execute().use { resp ->
            if (resp.code !in 200..299) {
                throw IOException("删除失败: HTTP ${resp.code} ${resp.message}")
            }
        }
    }

    suspend fun move(from: String, to: String) = withContext(Dispatchers.IO) {
        // OpenList/AList 优先走网页端同款 /api/fs/move：不经过 WebDAV MOVE 的
        // 回滚备份逻辑（部分网盘驱动会 500，且大文件会额外做一次服务端复制）。
        // 非 OpenList 服务端首次尝试失败后自动禁用，继续走标准 WebDAV MOVE。
        if (moveViaOpenListApi(from, to)) return@withContext
        val destination = fileUrl(to)
        val builder = Request.Builder()
            .url(fileUrl(from))
            .method("MOVE", null)
            .header("Destination", destination)
            .header("Overwrite", "T")
        authHeaders().forEach { (k, v) -> builder.header(k, v) }
        var errCode = 0
        var errMessage = ""
        var errBody = ""
        http.newCall(builder.build()).execute().use { resp ->
            if (resp.code !in 200..299) {
                errCode = resp.code
                errMessage = resp.message
                errBody = runCatching { resp.body?.string() }.getOrNull().orEmpty().trim().take(200)
            }
        }
        if (errCode == 0) {
            AppLog.log("HTTP", "MOVE $from -> $to → 2xx")
            return@withContext
        }
        AppLog.log("HTTP", "MOVE $from -> $to (Destination=$destination) → $errCode $errBody")
        throw IOException(
            buildString {
                append("移动失败: HTTP $errCode $errMessage")
                if (errBody.isNotEmpty()) append("（$errBody）")
            }
        )
    }

    private fun decodePercent(raw: String): String =
        runCatching { URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8") }.getOrDefault(raw)

    /** WebDAV 路径（/dav/115/xxx）→ OpenList API 路径（/115/xxx，已解码） */
    private fun apiPathOf(href: String): String? {
        val prefix = davPrefix ?: return null
        val path = davPathOf(href)
        if (!path.startsWith("$prefix/")) return null
        return decodePercent(path.removePrefix(prefix)).trimEnd('/').ifEmpty { "/" }
    }

    /** WebDAV MOVE 返回 500 时尝试 OpenList/AList 网页端同款接口 */
    private fun moveViaOpenListApi(from: String, to: String): Boolean {
        val api = apiBase ?: return false
        if (openListFallbackDisabled || user.isBlank()) return false
        val src = apiPathOf(from) ?: return false
        val dst = apiPathOf(to) ?: return false
        if (src == dst) return false
        val name = src.substringAfterLast('/')
        if (name.isBlank()) return false
        val srcDir = src.substringBeforeLast('/', "").ifBlank { "/" }
        val dstDir = dst.substringBeforeLast('/', "").ifBlank { "/" }
        try {
            val token = openListToken ?: run {
                val body = org.json.JSONObject()
                    .put("username", user)
                    .put("password", pass)
                    .toString()
                    .toRequestBody("application/json; charset=utf-8".toMediaType())
                http.newCall(
                    Request.Builder().url("$api/api/auth/login").post(body).build()
                ).execute().use { resp ->
                    val text = runCatching { resp.body?.string() }.getOrNull().orEmpty()
                    val json = runCatching { org.json.JSONObject(text) }.getOrNull()
                    val t = json?.optJSONObject("data")?.optString("token").orEmpty()
                    if (resp.code !in 200..299 || t.isBlank()) {
                        openListFallbackDisabled = true
                        AppLog.log("HTTP", "OpenList API 登录失败 HTTP ${resp.code} code=${json?.optInt("code")}")
                        return false
                    }
                    openListToken = t
                    t
                }
            }
            val body = org.json.JSONObject()
                .put("src_dir", srcDir)
                .put("dst_dir", dstDir)
                .put("names", org.json.JSONArray().put(name))
                .put("overwrite", true)
                .toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            http.newCall(
                Request.Builder().url("$api/api/fs/move")
                    .header("Authorization", token)
                    .post(body)
                    .build()
            ).execute().use { resp ->
                val text = runCatching { resp.body?.string() }.getOrNull().orEmpty().trim()
                val json = runCatching { org.json.JSONObject(text) }.getOrNull()
                val code = json?.optInt("code", resp.code) ?: resp.code
                if (resp.code in 200..299 && code == 200) {
                    AppLog.log("HTTP", "MOVE 经 OpenList API 成功 $srcDir/$name -> $dstDir")
                    return true
                }
                AppLog.log(
                    "HTTP",
                    "OpenList API 移动失败 HTTP ${resp.code} code=$code ${json?.optString("message").orEmpty()}"
                )
                return false
            }
        } catch (e: Exception) {
            AppLog.log("HTTP", "OpenList API 移动异常: ${e.javaClass.simpleName}: ${e.message}")
            return false
        }
    }

    private fun samePath(a: String, b: String): Boolean = a.trimEnd('/') == b.trimEnd('/')
}
