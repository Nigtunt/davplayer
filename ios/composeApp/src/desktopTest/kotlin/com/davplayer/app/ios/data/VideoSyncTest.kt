package com.davplayer.app.ios.data

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoSyncTest {

    @Test
    fun canonicalKeyNormalizesUrlsEncodingPlusAndSlashes() {
        assertEquals(
            "/dav/115/剧集/a+b ep01.mkv",
            canonicalVideoKey("http://192.168.1.10:5244/dav/115/%e5%89%a7%e9%9b%86/a+b%20ep01.mkv?sign=abc#t=1")
        )
        assertEquals(
            "/dav/115/剧集/a+b ep01.mkv",
            canonicalVideoKey("https://example.com//dav//115/%E5%89%A7%E9%9B%86/a+b%20ep01.mkv/")
        )
        assertEquals("", canonicalVideoKey("http://host/"))
        assertEquals("", canonicalVideoKey("   "))
    }

    @Test
    fun resolveSyncTargetSupportsRelativeAndFullUrls() {
        val sources = listOf(
            DavSource("1", "115", "http://192.168.1.10:5244/dav/115", "alice", "secret"),
            DavSource("2", "NAS", "https://nas.example.com/webdav", "bob", "pw")
        )
        val active = sources[0]

        assertNull(resolveVideoSyncTarget("  ", sources, active))

        val r1 = resolveVideoSyncTarget("/local", sources, active)
        assertNotNull(r1)
        assertEquals("http://192.168.1.10:5244/dav/local/video-history.json", r1.fileUrl)
        assertEquals("alice", r1.user)
        assertEquals("secret", r1.pass)

        val r2 = resolveVideoSyncTarget("local", sources, active)
        assertEquals("http://192.168.1.10:5244/dav/local/video-history.json", r2?.fileUrl)

        val r3 = resolveVideoSyncTarget("/dav/davplayer-sync", sources, active)
        assertEquals("http://192.168.1.10:5244/dav/davplayer-sync/video-history.json", r3?.fileUrl)

        val r4 = resolveVideoSyncTarget("/sync", sources, sources[1])
        assertEquals("https://nas.example.com/webdav/sync/video-history.json", r4?.fileUrl)
        assertEquals("bob", r4?.user)

        val r5 = resolveVideoSyncTarget("https://nas.example.com/custom/dir", sources, active)
        assertEquals("https://nas.example.com/custom/dir/video-history.json", r5?.fileUrl)
        assertEquals("bob", r5?.user)

        val r6 = resolveVideoSyncTarget("https://nas.example.com/custom/my.json", sources, active)
        assertEquals("https://nas.example.com/custom/my.json", r6?.fileUrl)

        // 未匹配任何源的 origin 不携带其他源凭据
        val r7 = resolveVideoSyncTarget("https://other.example.com/sync", sources, active)
        assertEquals("https://other.example.com/sync/video-history.json", r7?.fileUrl)
        assertEquals("", r7?.user)
        assertEquals("", r7?.pass)
    }

    @Test
    fun mergeHandlesLwwTombstonesRevivalTtlAndCap() {
        val now = 100L * 24 * 3600_000L
        val local = listOf(
            SyncVideoRecord("/dav/a.mkv", "/dav/a.mkv", "a", positionMs = 10_000, durationMs = 100_000, updatedAt = now - 5_000),
            SyncVideoRecord("/dav/b.mkv", "/dav/b.mkv", "b", positionMs = 0, durationMs = 50_000, updatedAt = now - 10_000, deletedAt = now - 2_000),
            SyncVideoRecord("/dav/c.mkv", "/dav/c.mkv", "c", positionMs = 20_000, durationMs = 80_000, updatedAt = now - 1_000),
            SyncVideoRecord("/dav/old-del.mkv", "/dav/old-del.mkv", "old", positionMs = 0, durationMs = 0, updatedAt = now - VIDEO_SYNC_TOMBSTONE_TTL_MS - 5_000, deletedAt = now - VIDEO_SYNC_TOMBSTONE_TTL_MS - 1_000)
        )
        val remote = listOf(
            SyncVideoRecord("/dav/a.mkv", "/dav/a.mkv", "a", positionMs = 55_000, durationMs = 0, updatedAt = now - 1_000),
            SyncVideoRecord("/dav/b.mkv", "/dav/b.mkv", "b", positionMs = 15_000, durationMs = 50_000, updatedAt = now - 5_000),
            SyncVideoRecord("/dav/c.mkv", "/dav/c.mkv", "c", positionMs = 5_000, durationMs = 80_000, updatedAt = now - 4_000, deletedAt = now - 3_000)
        )

        val merged = mergeVideoRecords(local, remote, now)
        val byKey = merged.associateBy { it.key }

        // a: remote is newer -> keeps remote position and inherits local duration
        val a = byKey.getValue("/dav/a.mkv")
        assertEquals(55_000, a.positionMs)
        assertEquals(100_000, a.durationMs)
        assertTrue(a.isActive)

        // b: local tombstone is newer than remote active -> stays deleted
        val b = byKey.getValue("/dav/b.mkv")
        assertTrue(!b.isActive)

        // c: local active is newer than remote tombstone -> revived
        val c = byKey.getValue("/dav/c.mkv")
        assertTrue(c.isActive)
        assertEquals(20_000, c.positionMs)

        // expired tombstone GC'd
        assertNull(byKey["/dav/old-del.mkv"])

        // 200-item active cap
        val many = (1..250).map { i ->
            SyncVideoRecord("/dav/v$i.mkv", "/dav/v$i.mkv", "v$i", i.toLong(), 1000, updatedAt = now - (300 - i))
        }
        val capped = mergeVideoRecords(many, emptyList(), now)
        assertEquals(VIDEO_SYNC_MAX_ITEMS, capped.count { it.isActive })
    }

    @Test
    fun jsonRoundTripPreservesFields() {
        val original = listOf(
            SyncVideoRecord("/dav/剧集/ep01.mkv", "/dav/%E5%89%A7%E9%9B%86/ep01.mkv", "ep01.mkv", 12345, 99999, 1735032000000, 0),
            SyncVideoRecord("/dav/old.mkv", "/dav/old.mkv", "old.mkv", 0, 50000, 1735031000000, 1735032500000)
        )
        val encoded = encodeSyncPayload(original, updatedAt = 1735032600000)
        val parsed = parseSyncPayload(encoded)
        assertTrue(recordsContentEquals(original, parsed))
        assertEquals("/dav/剧集/ep01.mkv", parsed[0].key)
        assertEquals(1735032500000, parsed[1].deletedAt)
    }

    @Test
    fun isStrongEtagFiltersWeakAndBlankValues() {
        assertTrue(isStrongEtag("\"abc123\""))
        assertTrue(isStrongEtag("v1"))
        assertFalse(isStrongEtag("W/\"abc123\""))
        assertFalse(isStrongEtag("w/\"abc123\""))
        assertFalse(isStrongEtag("  "))
        assertFalse(isStrongEtag(null))
    }

    @Test
    fun executeSyncRetriesOn412AndMergesConcurrentRecord() = runBlocking {
        val now = 1_735_032_000_000L
        val local = mutableListOf(
            SyncVideoRecord("/dav/local.mkv", "/dav/local.mkv", "local", 10_000, 100_000, now - 1_000)
        )
        var remote = listOf(
            SyncVideoRecord("/dav/init.mkv", "/dav/init.mkv", "init", 5_000, 50_000, now - 5_000)
        )
        var remoteEtag = "\"e1\""
        val sentIfMatches = mutableListOf<String?>()
        var putCount = 0

        val outcome = executeSyncWithRetry(
            forceUploadIfMissing = false,
            nowProvider = { now },
            fetchRemote = { RemoteSyncSnapshot(remote, missing = false, etag = remoteEtag) },
            readLocal = { local.toList() },
            writeLocal = {
                local.clear()
                local.addAll(it)
            },
            putRemote = { payload, ifMatch ->
                putCount++
                sentIfMatches.add(ifMatch)
                if (putCount == 1) {
                    // Simulate another device writing between GET and PUT
                    remote = remote + SyncVideoRecord("/dav/other.mkv", "/dav/other.mkv", "other", 20_000, 80_000, now - 500)
                    remoteEtag = "\"e2\""
                    SyncPutStatus.PRECONDITION_FAILED
                } else {
                    remote = parseSyncPayload(payload)
                    remoteEtag = "\"e3\""
                    SyncPutStatus.OK
                }
            }
        )

        assertTrue(outcome.retriedConflict)
        assertTrue(outcome.uploaded)
        assertEquals<List<String?>>(listOf("\"e1\"", "\"e2\""), sentIfMatches)
        val keys = outcome.merged.map { it.key }.toSet()
        assertEquals(setOf("/dav/init.mkv", "/dav/local.mkv", "/dav/other.mkv"), keys)
    }

    @Test
    fun executeSyncSkipsWeakEtagAndFallsBackWhenUnsupportedOrStuck412() = runBlocking {
        val now = 1_735_032_000_000L
        val local = listOf(
            SyncVideoRecord("/dav/a.mkv", "/dav/a.mkv", "a", 10_000, 100_000, now - 1_000)
        )

        // 1. Weak ETag skips If-Match
        val weakIfMatches = mutableListOf<String?>()
        executeSyncWithRetry(
            forceUploadIfMissing = false,
            nowProvider = { now },
            fetchRemote = { RemoteSyncSnapshot(emptyList(), missing = false, etag = "W/\"weak\"") },
            readLocal = { local },
            writeLocal = {},
            putRemote = { _, ifMatch ->
                weakIfMatches.add(ifMatch)
                SyncPutStatus.OK
            }
        )
        assertEquals<List<String?>>(listOf(null), weakIfMatches)

        // 2. PRECONDITION_UNSUPPORTED falls back to unconditional PUT
        val unsupportedIfMatches = mutableListOf<String?>()
        executeSyncWithRetry(
            forceUploadIfMissing = false,
            nowProvider = { now },
            fetchRemote = { RemoteSyncSnapshot(emptyList(), missing = false, etag = "\"strong1\"") },
            readLocal = { local },
            writeLocal = {},
            putRemote = { _, ifMatch ->
                unsupportedIfMatches.add(ifMatch)
                if (ifMatch != null) SyncPutStatus.PRECONDITION_UNSUPPORTED else SyncPutStatus.OK
            }
        )
        assertEquals<List<String?>>(listOf("\"strong1\"", null), unsupportedIfMatches)

        // 3. Repeated 412 with identical ETag falls back to unconditional PUT
        val stuckIfMatches = mutableListOf<String?>()
        executeSyncWithRetry(
            forceUploadIfMissing = false,
            nowProvider = { now },
            fetchRemote = { RemoteSyncSnapshot(emptyList(), missing = false, etag = "\"same\"") },
            readLocal = { local },
            writeLocal = {},
            putRemote = { _, ifMatch ->
                stuckIfMatches.add(ifMatch)
                if (ifMatch != null) SyncPutStatus.PRECONDITION_FAILED else SyncPutStatus.OK
            }
        )
        assertEquals<List<String?>>(listOf("\"same\"", "\"same\"", null), stuckIfMatches)
    }

    @Test
    fun resolveSourcePrefersActiveSourceWhenRootPathsMatch() {
        val lan = DavSource("lan", "内网", "http://192.168.1.10:5244/dav/", "u", "p")
        val wan = DavSource("wan", "远程", "https://dav.example.com/dav/", "u", "p")
        val other = DavSource("other", "其他", "https://other.example.com/media/", "u", "p")
        val sources = listOf(lan, wan, other)

        val progressFromLan = PlayProgress(
            sourceId = "lan",
            path = "/dav/movie/ep01.mkv",
            name = "ep01.mkv",
            positionMs = 12_000,
            durationMs = 60_000,
            updatedAt = 1_000L
        )
        // 当前选中远程源且根路径同样是 /dav/：应保持在远程源，而不是跳回第一个内网源
        assertEquals("wan", resolveSourceForProgress(progressFromLan, sources, activeSourceId = "wan")?.id)
        assertEquals("wan", matchBestSource("/dav/movie/ep01.mkv", sources, activeSourceId = "wan")?.id)

        // 当前选中内网源：保持在内网源
        assertEquals("lan", resolveSourceForProgress(progressFromLan, sources, activeSourceId = "lan")?.id)

        // 当前选中 /media/ 源但历史路径是 /dav/...：回退到记录原 sourceId / 最长匹配源
        assertEquals("lan", resolveSourceForProgress(progressFromLan, sources, activeSourceId = "other")?.id)

        val syncedOther = progressFromLan.copy(sourceId = "deleted", path = "/media/show/ep02.mkv")
        assertEquals("other", resolveSourceForProgress(syncedOther, sources, activeSourceId = "wan")?.id)
        assertEquals("other", matchBestSource("/media/show/ep02.mkv", sources, activeSourceId = "wan")?.id)
    }

    @Test
    fun resolveSourceValidatesRecordedRootAndMatchesRootPathSource() {
        val lan = DavSource("lan", "内网", "http://192.168.1.10:5244/dav/", "u", "p")
        val wan = DavSource("wan", "远程", "https://dav.example.com/dav/", "u", "p")
        val other = DavSource("other", "其他", "https://other.example.com/media/", "u", "p")
        val root = DavSource("root", "根目录", "https://root.example.com/", "u", "p")

        val progress = PlayProgress(
            sourceId = "lan",
            path = "/dav/movie/ep01.mkv",
            name = "ep01.mkv",
            positionMs = 12_000,
            durationMs = 60_000,
            updatedAt = 1_000L
        )

        // 原 sourceId 存在但 URL 根路径已改（不再匹配历史路径）时，不直接回退到旧源，而是按路径最长匹配
        val movedLan = lan.copy(url = "http://192.168.1.10:5244/dav2/")
        assertEquals(
            "wan",
            resolveSourceForProgress(progress, listOf(movedLan, wan, other), activeSourceId = "other")?.id
        )
        // 原 sourceId 根路径仍匹配时仍正常回退
        assertEquals(
            "lan",
            resolveSourceForProgress(progress, listOf(lan, wan, other), activeSourceId = "other")?.id
        )

        // 根路径 "/" 的源可匹配任意非空视频路径，但不抢占更具体的长根路径匹配
        assertTrue(sourceMatchesPath(root, "/movies/a.mkv"))
        assertEquals("root", matchBestSource("/movies/a.mkv", listOf(root, other), activeSourceId = null)?.id)
        assertEquals("lan", matchBestSource("/dav/movie/ep01.mkv", listOf(root, lan), activeSourceId = null)?.id)
        assertEquals(
            "root",
            resolveSourceForProgress(
                progress.copy(sourceId = "deleted", path = "/movies/a.mkv"),
                listOf(lan, root, other),
                activeSourceId = "other"
            )?.id
        )
    }
}
