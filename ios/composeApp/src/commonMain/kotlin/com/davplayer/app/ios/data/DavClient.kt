package com.davplayer.app.ios.data

import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** WebDAV 列表项（与 Android 端 DavEntry 对应） */
data class DavEntry(
    val name: String,
    val href: String,
    val isDir: Boolean,
    val size: Long,
    val lastModified: String = ""
)

/**
 * 极简 WebDAV 客户端，只做 PROPFIND Depth:1。
 * 后续稳定后把 Android 的 Dav.kt 与这份实现合并成共享模块。
 */
class DavClient(baseUrl: String, private val user: String, private val pass: String) {

    private val http = HttpClient()
    private val apiJson = Json { ignoreUnknownKeys = true; isLenient = true }

    private val origin: String = run {
        val scheme = if (baseUrl.startsWith("https", true)) "https" else "http"
        val rest = baseUrl.substringAfter("://", baseUrl)
        val host = if (rest.contains('/')) rest.substringBefore('/') else rest
        "$scheme://$host"
    }
    private val originUrl = Url("$origin/")

    /** 服务器根路径（已编码），如 /dav/ */
    val rootPath: String = run {
        val rest = baseUrl.trim().trimEnd('/').substringAfter("://", baseUrl)
        val slash = rest.indexOf('/')
        val path = if (slash < 0) "/" else rest.substring(slash)
        if (path.endsWith("/")) path else "$path/"
    }

    private val authHeader: String? =
        if (user.isBlank()) null else "Basic " + base64("$user:$pass")

    /** WebDAV 前缀（如 /dav）与同源 OpenList/AList API 根地址；WebDAV MOVE 500 时兜底用 */
    private val davPrefix: String? = rootPath.indexOf("/dav/").takeIf { it >= 0 }?.let {
        rootPath.substring(0, it + 4)
    }
    private val apiBase: String? = rootPath.indexOf("/dav/").takeIf { it >= 0 }?.let {
        origin + rootPath.substring(0, it)
    }
    private var openListToken: String? = null
    private var openListFallbackDisabled = false

    /**
     * 播放器需要独立的认证信息：VLCKit 通过 media option 传 Basic 认证，
     * 不能把密码拼进 URL（会出现在日志里，且转义容易出错）。
     */
    val authUser: String get() = user
    val authPass: String get() = pass

    fun url(path: String): String = requestUrl(path).toString()

    /**
     * 用 encodedPathSegments 构造 URL，避免 Ktor/NSURL 把服务器已经编码好的
     * %XX（尤其 %2F、%25、长路径）再次编码，造成目录请求变成另一个路径。
     */
    private fun requestUrl(path: String): Url {
        if (path.startsWith("http://", true) || path.startsWith("https://", true)) {
            return Url(path)
        }
        val clean = path.substringBefore('?')
        return URLBuilder().apply {
            protocol = originUrl.protocol
            host = originUrl.host
            port = originUrl.port
            encodedPathSegments = clean.trimStart('/').split('/')
        }.build()
    }

    suspend fun list(path: String): List<DavEntry> = withContext(Dispatchers.Default) {
        val body = """<?xml version="1.0" encoding="utf-8" ?>""" +
                """<D:propfind xmlns:D="DAV:"><D:prop>""" +
                """<D:displayname/><D:resourcetype/><D:getcontentlength/>""" +
                """<D:getlastmodified/>""" +
                """</D:prop></D:propfind>"""

        val requestUrl = requestUrl(path)
        AppLog.info(
            "WebDAV",
            "PROPFIND intent=${requestUrl} len=${requestUrl.toString().length} path=$path"
        )
        val response = http.request {
            url.takeFrom(requestUrl)
            method = HttpMethod("PROPFIND")
            header("Depth", "1")
            header(HttpHeaders.ContentType, "application/xml; charset=utf-8")
            authHeader?.let { header(HttpHeaders.Authorization, it) }
            setBody(body)
        }
        val status = response.status.value
        val finalUrl = response.call.request.url.toString()
        val xml = response.bodyAsText()

        if (status !in 200..299) {
            AppLog.error("WebDAV", "PROPFIND $finalUrl -> HTTP $status (intent=$requestUrl)")
            throw IllegalStateException("WebDAV 请求失败：HTTP $status")
        }
        // 不是 multistatus 说明拿到的是登录页/网页/错误页，而不是目录列表，
        // 直接报出来，避免“无报错但空列表”这种无法排查的状态
        if (!xml.contains("multistatus", ignoreCase = true)) {
            AppLog.error("WebDAV", "非 WebDAV 响应 HTTP $status：$path")
            throw IllegalStateException("服务器返回的不是 WebDAV 目录（HTTP $status，${xml.length} 字节）")
        }
        println("[dav] PROPFIND ${url(path)} -> HTTP $status, ${xml.length} chars")
        val entries = parseMultiStatus(xml, path)
        AppLog.info("WebDAV", "PROPFIND $path -> ${entries.size} 项")
        println("[dav] parsed ${entries.size} entries")
        if (entries.isEmpty()) {
            println("[dav] body head: ${xml.take(600).replace('\n', ' ')}")
        } else {
            entries.take(5).forEach { println("[dav] entry: ${it.name} dir=${it.isDir} href=${it.href}") }
        }
        entries
    }

    suspend fun delete(path: String): Unit = withContext(Dispatchers.Default) {
        val response = http.request(url(path)) {
            method = HttpMethod("DELETE")
            authHeader?.let { header(HttpHeaders.Authorization, it) }
        }
        val status = response.status.value
        if (status !in 200..299) {
            AppLog.error("WebDAV", "DELETE $path -> HTTP $status")
            throw IllegalStateException("删除失败：HTTP $status")
        }
        AppLog.info("WebDAV", "DELETE $path -> HTTP $status")
    }

    suspend fun move(from: String, to: String): Unit = withContext(Dispatchers.Default) {
        // OpenList/AList 优先走网页端同款 /api/fs/move：不经过 WebDAV MOVE 的
        // 回滚备份逻辑（部分网盘驱动会 500，且大文件会额外做一次服务端复制）。
        // 非 OpenList 服务端首次尝试失败后自动禁用，继续走标准 WebDAV MOVE。
        if (moveViaOpenListApi(from, to)) return@withContext
        val destination = url(to)
        AppLog.info("WebDAV", "MOVE $from -> $to (Destination=$destination)")
        val response = http.request(url(from)) {
            method = HttpMethod("MOVE")
            header("Destination", destination)
            header("Overwrite", "T")
            authHeader?.let { header(HttpHeaders.Authorization, it) }
        }
        val status = response.status.value
        if (status in 200..299) {
            AppLog.info("WebDAV", "MOVE $from -> $to HTTP $status")
            return@withContext
        }
        val body = runCatching { response.bodyAsText() }.getOrNull().orEmpty().trim().take(200)
        AppLog.error("WebDAV", "MOVE $from -> $to HTTP $status $body")
        throw IllegalStateException(
            buildString {
                append("移动失败：HTTP $status")
                if (body.isNotEmpty()) append("（$body）")
            }
        )
    }

    /** WebDAV 路径（/dav/115/xxx）→ OpenList API 路径（/115/xxx，已解码） */
    private fun apiPathOf(href: String): String? {
        val prefix = davPrefix ?: return null
        val path = davPathOf(href)
        if (!path.startsWith("$prefix/")) return null
        return percentDecode(path.removePrefix(prefix)).trimEnd('/').ifEmpty { "/" }
    }

    /** WebDAV MOVE 返回 500 时尝试 OpenList/AList 网页端同款接口 */
    private suspend fun moveViaOpenListApi(from: String, to: String): Boolean {
        val api = apiBase ?: return false
        if (openListFallbackDisabled || user.isBlank()) return false
        val src = apiPathOf(from) ?: return false
        val dst = apiPathOf(to) ?: return false
        if (src == dst) return false
        val name = src.substringAfterLast('/')
        if (name.isBlank()) return false
        val srcDir = src.substringBeforeLast('/', "").ifBlank { "/" }
        val dstDir = dst.substringBeforeLast('/', "").ifBlank { "/" }
        return try {
            val token = openListToken ?: run {
                val resp = http.post("$api/api/auth/login") {
                    contentType(ContentType.Application.Json)
                    setBody(
                        buildJsonObject {
                            put("username", user)
                            put("password", pass)
                        }.toString()
                    )
                }
                val status = resp.status.value
                val text = resp.bodyAsText()
                val obj = runCatching { apiJson.parseToJsonElement(text).jsonObject }.getOrNull()
                val t = obj?.get("data")?.let { runCatching { it.jsonObject }.getOrNull() }
                    ?.get("token")?.jsonPrimitive?.contentOrNull.orEmpty()
                if (status !in 200..299 || t.isBlank()) {
                    openListFallbackDisabled = true
                    val code = obj?.get("code")?.let { runCatching { it.jsonPrimitive.intOrNull }.getOrNull() }
                    AppLog.error("WebDAV", "OpenList API 登录失败 HTTP $status code=$code")
                    return false
                }
                openListToken = t
                t
            }
            val resp = http.post("$api/api/fs/move") {
                header(HttpHeaders.Authorization, token)
                contentType(ContentType.Application.Json)
                setBody(
                    buildJsonObject {
                        put("src_dir", srcDir)
                        put("dst_dir", dstDir)
                        put("names", buildJsonArray { add(JsonPrimitive(name)) })
                        put("overwrite", true)
                    }.toString()
                )
            }
            val status = resp.status.value
            val text = resp.bodyAsText().trim()
            val obj = runCatching { apiJson.parseToJsonElement(text).jsonObject }.getOrNull()
            val code = obj?.get("code")?.let {
                runCatching { it.jsonPrimitive.intOrNull }.getOrNull()
            } ?: status
            if (status in 200..299 && code == 200) {
                AppLog.info("WebDAV", "MOVE 经 OpenList API 成功 $srcDir/$name -> $dstDir")
                true
            } else {
                val message = obj?.get("message")?.let {
                    runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()
                }.orEmpty()
                AppLog.error("WebDAV", "OpenList API 移动失败 HTTP $status code=$code $message")
                false
            }
        } catch (e: Exception) {
            AppLog.error("WebDAV", "OpenList API 移动异常：${e.message ?: "unknown"}")
            false
        }
    }
}

/**
 * 解析 WebDAV 的 207 Multi-Status。
 * 抽成顶层函数是为了能直接做单元测试（desktopTest），避免再出现
 * “安卓能跑、iOS 空列表”这种平台分叉。
 */
internal fun parseMultiStatus(xml: String, requestedPath: String): List<DavEntry> {
    val responseRegex = Regex(
        "<(?:[\\w.-]+:)?response[^>]*>(.*?)</(?:[\\w.-]+:)?response>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    val collectionRegex = Regex("<(?:[\\w.-]+:)?collection\\s*/?>", RegexOption.IGNORE_CASE)

    return responseRegex.findAll(xml).mapNotNull { match ->
        val block = match.groupValues[1]
        val rawHref = tagText(block, "href")?.trim().orEmpty()
        if (rawHref.isEmpty()) return@mapNotNull null

        val href = davPathOf(rawHref)
        if (href.trimEnd('/') == requestedPath.trimEnd('/')) return@mapNotNull null

        val display = tagText(block, "displayname")?.trim().orEmpty()
        val name = display.ifBlank {
            percentDecode(href.trimEnd('/').substringAfterLast('/'))
        }
        DavEntry(
            name = name,
            href = href,
            // 部分 WebDAV 服务端（如 AList/OpenList 的某些存储）不返回 <collection/>，
            // 但目录 href 一定以 "/" 结尾，用这个兜底
            isDir = collectionRegex.containsMatchIn(block) || href.endsWith("/"),
            size = tagText(block, "getcontentlength")?.trim()?.toLongOrNull() ?: 0L,
            lastModified = tagText(block, "getlastmodified")?.trim().orEmpty()
        )
    }
        .sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        .toList()
}

private fun tagText(xml: String, tag: String): String? {
    val regex = Regex(
        "<(?:[\\w.-]+:)?$tag[^>]*>(.*?)</(?:[\\w.-]+:)?$tag>",
        setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)
    )
    return regex.find(xml)?.groupValues?.get(1)
}


/** 视频扩展名（与 Android 端保持一致） */
val VIDEO_EXTS = setOf(
    "mp4", "mkv", "avi", "mov", "wmv", "flv", "ts", "m2ts",
    "webm", "mpg", "mpeg", "rmvb", "rm", "3gp", "m4v", "vob"
)

fun isVideoFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in VIDEO_EXTS

val SUBTITLE_EXTS = setOf("srt", "ass", "ssa", "vtt")

fun isSubtitleFile(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in SUBTITLE_EXTS

fun formatDavModified(raw: String): String? {
    if (raw.isBlank()) return null
    val m = Regex("""(\d{2})\s+(\w{3})\s+(\d{4})\s+(\d{2}):(\d{2})""").find(raw) ?: return null
    val month = when (m.groupValues[2].lowercase()) {
        "jan" -> "01"; "feb" -> "02"; "mar" -> "03"; "apr" -> "04"
        "may" -> "05"; "jun" -> "06"; "jul" -> "07"; "aug" -> "08"
        "sep" -> "09"; "oct" -> "10"; "nov" -> "11"; "dec" -> "12"
        else -> return null
    }
    // iOS 浏览列表只展示月-日，时间不占宽度
    return "$month-${m.groupValues[1]}"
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
        percentEncode(entry.name)
    }
    val base = dir.trimEnd('/') + "/" + leaf
    // 集合 MOVE 的 Destination 保留尾部斜杠，兼容更严格的 WebDAV 服务端
    return if (entry.isDir) "$base/" else base
}

/** 把 http://host/dav/x 归一化成 /dav/x */
fun davPathOf(raw: String): String {
    val h = raw.trim()
    if (!h.startsWith("http://", true) && !h.startsWith("https://", true)) return h
    val rest = h.substringAfter("://")
    val slash = rest.indexOf('/')
    return if (slash < 0) "/" else rest.substring(slash)
}

/** 百分号解码（Kotlin/Native 没有 java.net.URLDecoder） */
fun percentDecode(s: String): String {
    if (!s.contains('%')) return s
    val bytes = ArrayList<Byte>(s.length)
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '%' && i + 2 < s.length) {
            val hex = s.substring(i + 1, i + 3).toIntOrNull(16)
            if (hex != null) {
                bytes.add(hex.toByte())
                i += 3
                continue
            }
        }
        for (b in c.toString().encodeToByteArray()) bytes.add(b)
        i++
    }
    return bytes.toByteArray().decodeToString()
}

/** 极简 Base64（Basic 认证用） */
fun base64(input: String): String {
    val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val bytes = input.encodeToByteArray()
    val sb = StringBuilder((bytes.size + 2) / 3 * 4)
    var i = 0
    while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xFF
        val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
        val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
        sb.append(table[b0 shr 2])
        sb.append(table[((b0 and 0x03) shl 4) or (b1 shr 4)])
        sb.append(if (i + 1 < bytes.size) table[((b1 and 0x0F) shl 2) or (b2 shr 6)] else '=')
        sb.append(if (i + 2 < bytes.size) table[b2 and 0x3F] else '=')
        i += 3
    }
    return sb.toString()
}
