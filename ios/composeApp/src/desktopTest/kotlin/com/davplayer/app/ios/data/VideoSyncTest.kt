package com.davplayer.app.ios.data

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
