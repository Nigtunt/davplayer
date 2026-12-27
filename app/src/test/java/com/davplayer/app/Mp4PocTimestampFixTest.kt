package com.davplayer.app

import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.Mp4Extractor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.BeforeClass
import java.io.DataInputStream
import java.io.EOFException
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.round

class Mp4PocTimestampFixTest {

    companion object {
        @JvmStatic
        @BeforeClass
        fun initAndroidBuildStubs() {
            val unsafeCls = Class.forName("sun.misc.Unsafe")
            val theUnsafeField = unsafeCls.getDeclaredField("theUnsafe").apply { isAccessible = true }
            val unsafe = theUnsafeField.get(null)
            val baseMethod = unsafeCls.getMethod("staticFieldBase", java.lang.reflect.Field::class.java)
            val offsetMethod = unsafeCls.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java)
            val putObjectMethod = unsafeCls.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java)
            val putIntMethod = unsafeCls.getMethod("putInt", Any::class.java, Long::class.javaPrimitiveType, Int::class.javaPrimitiveType)

            val fpField = Class.forName("android.os.Build").getField("FINGERPRINT")
            putObjectMethod.invoke(
                unsafe,
                baseMethod.invoke(unsafe, fpField),
                (offsetMethod.invoke(unsafe, fpField) as Number).toLong(),
                "sdk_gphone64_arm64"
            )

            val sdkField = Class.forName("android.os.Build\$VERSION").getField("SDK_INT")
            putIntMethod.invoke(
                unsafe,
                baseMethod.invoke(unsafe, sdkField),
                (offsetMethod.invoke(unsafe, sdkField) as Number).toLong(),
                34
            )
        }
    }

    private data class Fixture(
        val sps: ByteArray,
        val pps: ByteArray,
        val samples: List<ByteArray>
    )

    private fun loadFixture(): Fixture {
        val stream = javaClass.getResourceAsStream("/avc_poc_samples.bin")
        assertNotNull(stream)
        stream!!.use { input ->
            val dis = DataInputStream(input)
            val spsLen = dis.readInt()
            val ppsLen = dis.readInt()
            val sps = ByteArray(spsLen).also { dis.readFully(it) }
            val pps = ByteArray(ppsLen).also { dis.readFully(it) }
            val count = dis.readInt()
            val samples = (0 until count).map {
                val len = dis.readInt()
                val avcc = ByteArray(len).also { arr -> dis.readFully(arr) }
                avccToAnnexB(avcc)
            }
            return Fixture(sps, pps, samples)
        }
    }

    private fun avccToAnnexB(sample: ByteArray): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        var k = 0
        while (k + 4 <= sample.size) {
            val nl = ((sample[k].toInt() and 0xFF) shl 24) or
                ((sample[k + 1].toInt() and 0xFF) shl 16) or
                ((sample[k + 2].toInt() and 0xFF) shl 8) or
                (sample[k + 3].toInt() and 0xFF)
            if (nl <= 0 || k + 4 + nl > sample.size) break
            out.write(0); out.write(0); out.write(0); out.write(1)
            out.write(sample, k + 4, nl)
            k += 4 + nl
        }
        return out.toByteArray()
    }

    private val expectedFirst16Pocs = intArrayOf(
        0, 8, 4, 2, 6, 16, 12, 10, 14, 24, 20, 18, 22, 32, 28, 26
    )

    @Test
    fun spsParserExtractsPocParameters() {
        val fx = loadFixture()
        val info = H264SpsPocParser.parse(fx.sps)
        assertNotNull(info)
        assertTrue(info!!.supported)
        assertEquals(6, info.pocLsbBits)
        assertEquals(4, info.frameNumBits)
        assertEquals(64, info.maxPicOrderCntLsb)
    }

    @Test
    fun slicePocParserMatchesExpectedSequence() {
        val fx = loadFixture()
        val info = H264SpsPocParser.parse(fx.sps)!!
        val state = H264PocState(info)
        val actual = IntArray(fx.samples.size) { state.readPoc(fx.samples[it], fx.samples[it].size)!!.poc }
        assertArrayEquals(expectedFirst16Pocs, actual)
    }

    @Test
    fun normalCttsTimestampsPassThroughUnchangedAndBytesIntact() {
        val fx = loadFixture()
        // 正常带 ctts：timeUs 与 POC 正相关，不应触发修正
        val containerTimes = LongArray(fx.samples.size) { i ->
            round(1_000_000.0 + (expectedFirst16Pocs[i] / 2.0) * 33_366.6667).toLong()
        }
        val (rec, wrapper) = feedThroughWrapper(fx, containerTimes)
        assertFalse(wrapper.isFixEnabledForTest)
        assertEquals(containerTimes.toList(), rec.times)
        assertEquals(sha256(fx.samples).toList(), rec.digestBytes().toList())
        assertEquals(0, rec.mismatchedSizeCount)
    }

    @Test
    fun brokenMissingCttsFixesSeekedGroupsMonotonicallyInVisualOrder() {
        val fx = loadFixture()
        val containerTimes = LongArray(fx.samples.size) { i ->
            val ticks = (i - 2) * 1001L // stts 1001 @ timescale 30000，edit media_time=2002
            round(ticks * 1_000_000.0 / 30000.0).toLong()
        }
        val (rec, wrapper) = feedThroughWrapper(fx, containerTimes)
        assertTrue("应自检测出无 ctts 时间戳矛盾", wrapper.isFixEnabledForTest)
        assertEquals(sha256(fx.samples).toList(), rec.digestBytes().toList())
        assertEquals(0, rec.mismatchedSizeCount)

        // seek 后从 IDR 开始，所有样本都应被修正且按 POC 显示顺序严格递增
        val startIdx = rec.times.size
        wrapper.onSeek()
        val seekTimes = LongArray(fx.samples.size) { containerTimes[it] + 12_345_678L }
        feedInto(wrapper, fx.samples, seekTimes)

        val seekOutTimes = rec.times.subList(startIdx, rec.times.size)
        val visualOrder = (fx.samples.indices).sortedBy { expectedFirst16Pocs[it] }
        val visualTimestamps = visualOrder.map { seekOutTimes[it] }
        for (i in 0 until visualTimestamps.size - 1) {
            assertTrue("seek 后视觉顺序时间戳必须严格递增：$visualTimestamps", visualTimestamps[i + 1] > visualTimestamps[i])
        }
    }

    @Test
    fun endToEndRealMp4ExtractorProducesMonotonicVisualTimestampsAndExactSizes() {
        val path = System.getenv("POC_TEST_MP4")
        assumeTrue(path != null)
        val file = java.io.File(path!!)
        assumeTrue(file.exists())

        // 与线上 BundledExtractorsAdapter 一致：通过生产 ExtractorsFactory 创建数组并按 sniff 选择
        val factory = Mp4PocFixExtractorsFactory()
        val arr = factory.createExtractors(android.net.FakeUriFactory.create("/test.mp4"), emptyMap())
        val input = RandomAccessFileInput(file)
        var extractor: Extractor? = null
        for (cand in arr) {
            input.resetPeekPosition()
            if (cand.sniff(input)) {
                extractor = cand
                break
            }
        }
        assertTrue("应选中包装的 MP4 extractor", extractor is Mp4PocFixExtractor)
        val ex = extractor!!
        (ex as Mp4PocFixExtractor).recordForTest = true
        val out = RealRecordingExtractorOutput()
        val rec = out.videoOutput
        ex.init(out)

        val exCast = ex as Mp4PocFixExtractor

        fun runSegment(label: String, seekUs: Long?, sampleLimit: Int) {
            if (seekUs != null) {
                val sm = out.seekMapRef ?: throw AssertionError("SeekMap missing")
                val sp = sm.getSeekPoints(seekUs).first
                ex.seek(sp.position, seekUs)
            }
            val startIdx = rec.times.size
            val holder = PositionHolder()
            var loops = 0
            while (rec.times.size < startIdx + sampleLimit && loops < 3_000_000) {
                loops++
                val r = ex.read(input, holder)
                if (r == Extractor.RESULT_SEEK) {
                    input.seekAbsolute(holder.position)
                } else if (r == Extractor.RESULT_END_OF_INPUT) {
                    break
                }
            }
            val fixer = exCast.fixersForTest.first()
            val endIdx = rec.times.size
            val emittedList = fixer.emittedForTest
            assertTrue("$label 应采集到足够样本，实际 ${endIdx - startIdx}", endIdx - startIdx >= sampleLimit * 0.9)

            val emitted = emittedList.subList(startIdx, endIdx)
            val flags = rec.flags.subList(startIdx, endIdx)
            val pocs = emitted.map { it.first }
            val times = emitted.map { it.second }

            val groups = mutableListOf<MutableList<Int>>()
            times.indices.forEach { idx ->
                if (flags[idx] and C.BUFFER_FLAG_KEY_FRAME != 0 || groups.isEmpty()) {
                    groups.add(mutableListOf())
                }
                groups.last().add(idx)
            }
            var completeGroups = 0
            for (gIdx in groups.indices) {
                val g = groups[gIdx]
                if (g.size < 10) continue
                assertTrue("$label 组 $gIdx 所有样本必须解析出有效 POC", g.all { pocs[it] >= 0 })
                assertEquals("$label 组 $gIdx POC 必须互不相同", g.size, g.map { pocs[it] }.toSet().size)

                val byPoc = g.sortedBy { pocs[it] }
                for (k in 0 until byPoc.size - 1) {
                    val a = times[byPoc[k]]
                    val b = times[byPoc[k + 1]]
                    assertTrue("$label 组 $gIdx 视觉顺序时间戳非递增：a=$a b=$b firstEmitted=${emitted.take(20)}", b > a)
                }
                completeGroups++
            }
            assertTrue("$label 完整 GOP 组数不足（$completeGroups）", completeGroups >= 3)
            assertTrue("$label 必须开启 POC 修正", fixer.isFixEnabledForTest)
        }

        try {
            runSegment("从头播放", seekUs = null, sampleLimit = 2000)
            runSegment("同一实例 seek 到 30 分钟", seekUs = 1_800_000_000L, sampleLimit = 1500)
            runSegment("同一实例 seek 到 66 分钟", seekUs = 3_960_000_000L, sampleLimit = 1200)
            assertEquals("所有样本字节数必须与 sampleMetadata size 一致", 0, rec.mismatchedSizeCount)
        } finally {
            ex.release()
        }
    }

    private fun sha256(samples: List<ByteArray>): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        samples.forEach { md.update(it) }
        return md.digest()
    }

    private class ChunkedDataReader(private val data: ByteArray, private val maxChunk: Int) : DataReader {
        private var offset = 0
        override fun read(buffer: ByteArray, off: Int, length: Int): Int {
            if (offset >= data.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, maxChunk, data.size - offset)
            System.arraycopy(data, offset, buffer, off, n)
            offset += n
            return n
        }
    }

    private fun feedInto(
        wrapper: TrackOutput,
        samples: List<ByteArray>,
        times: LongArray
    ) {
        samples.forEachIndexed { i, sample ->
            var pos = 0
            while (pos < sample.size) {
                val partLen = minOf(7000, sample.size - pos)
                val part = sample.copyOfRange(pos, pos + partLen)
                pos += partLen
                val reader = ChunkedDataReader(part, maxChunk = 23)
                var fed = 0
                while (fed < partLen) {
                    val r = wrapper.sampleData(reader, partLen - fed, false, TrackOutput.SAMPLE_DATA_PART_MAIN)
                    if (r <= 0 || r == C.RESULT_END_OF_INPUT) fail("unexpected end of data while feeding sample")
                    fed += r
                }
            }
            wrapper.sampleMetadata(times[i], if (i == 0) C.BUFFER_FLAG_KEY_FRAME else 0, sample.size, 0, null)
        }
    }

    private fun feedThroughWrapper(
        fx: Fixture,
        containerTimes: LongArray
    ): Pair<RecordingTrackOutput, VideoPocFixTrackOutput> {
        val rec = RecordingTrackOutput()
        val wrapper = VideoPocFixTrackOutput(rec)
        val format = Format.Builder()
            .setSampleMimeType("video/avc")
            .setInitializationData(listOf(fx.sps, fx.pps))
            .build()
        wrapper.format(format)
        feedInto(wrapper, fx.samples, containerTimes)
        return Pair(rec, wrapper)
    }

    /** 记录元数据与样本头缓存（用于算 POC），并用 SHA-256 验证全部字节流，内存占用有界。 */
    private class RecordingTrackOutput : TrackOutput {
        val times = mutableListOf<Long>()
        val sizes = mutableListOf<Int>()
        val flags = mutableListOf<Int>()
        val pocs = mutableListOf<Int>()
        var mismatchedSizeCount = 0
        private val md = MessageDigest.getInstance("SHA-256")
        private var sampleHead = ByteArray(65536)
        private var headLen = 0
        private var bytesInCurrentSample = 0
        private var pocState: H264PocState? = null
        val isPocStateNullForTest: Boolean get() = pocState == null
        var firstSampleHexForTest: String = ""
        var firstHeadLenForTest: Int = 0

        fun digestBytes(): ByteArray = md.digest()

        override fun format(format: Format) {
            val sps = format.initializationData.firstOrNull {
                it.isNotEmpty() && (it[0].toInt() and 0x1F) == 7
            }
            val parsed = sps?.let { H264SpsPocParser.parse(it) }
            pocState = parsed?.let { H264PocState(it) }
        }

        override fun sampleData(
            input: DataReader,
            length: Int,
            allowEndOfInput: Boolean,
            sampleDataPart: Int
        ): Int {
            val tmp = ByteArray(minOf(length, 16384))
            var total = 0
            while (total < length) {
                val r = input.read(tmp, 0, minOf(tmp.size, length - total))
                if (r <= 0) break
                append(tmp, 0, r)
                total += r
            }
            return total
        }

        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            append(data.data, data.position, length)
        }

        private fun append(src: ByteArray, offset: Int, count: Int) {
            md.update(src, offset, count)
            val toCopy = minOf(count, sampleHead.size - headLen)
            if (toCopy > 0) {
                System.arraycopy(src, offset, sampleHead, headLen, toCopy)
                headLen += toCopy
            }
            bytesInCurrentSample += count
        }

        override fun sampleMetadata(
            timeUs: Long,
            flags: Int,
            size: Int,
            offset: Int,
            cryptoData: TrackOutput.CryptoData?
        ) {
            if (size != bytesInCurrentSample) mismatchedSizeCount++
            times.add(timeUs)
            sizes.add(size)
            this.flags.add(flags)
            if (firstSampleHexForTest.isEmpty() && times.isEmpty()) {
                firstSampleHexForTest = (0 until minOf(24, headLen)).joinToString("") { "%02x".format(sampleHead[it]) }
                firstHeadLenForTest = headLen
            }
            pocs.add(pocState?.readPoc(sampleHead, headLen)?.poc ?: -1)
            bytesInCurrentSample = 0
            headLen = 0
        }
    }

    private class RealRecordingExtractorOutput : ExtractorOutput {
        val videoOutput = RecordingTrackOutput()
        var seekMapRef: SeekMap? = null
        private val nullTrack = object : TrackOutput {
            private var written = 0
            override fun format(format: Format) = Unit
            override fun sampleData(
                input: DataReader,
                length: Int,
                allowEndOfInput: Boolean,
                sampleDataPart: Int
            ): Int {
                val buf = ByteArray(minOf(length, 16384))
                var total = 0
                while (total < length) {
                    val r = input.read(buf, 0, minOf(buf.size, length - total))
                    if (r <= 0) break
                    total += r
                }
                written += total
                return total
            }
            override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
                written += length
            }
            override fun sampleMetadata(
                timeUs: Long,
                flags: Int,
                size: Int,
                offset: Int,
                cryptoData: TrackOutput.CryptoData?
            ) {
                written = 0
            }
        }

        override fun track(id: Int, type: Int): TrackOutput =
            if (type == C.TRACK_TYPE_VIDEO) videoOutput else nullTrack

        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) {
            seekMapRef = seekMap
        }
    }

    private class RandomAccessFileInput(private val file: java.io.File) : ExtractorInput {
        private val raf = RandomAccessFile(file, "r")
        private var pos = 0L
        private var peekPos = 0L

        fun seekAbsolute(target: Long) {
            pos = target
            peekPos = target
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= raf.length()) return C.RESULT_END_OF_INPUT
            raf.seek(pos)
            val r = raf.read(buffer, offset, length)
            if (r > 0) {
                pos += r
                peekPos = pos
            }
            return if (r < 0) C.RESULT_END_OF_INPUT else r
        }

        override fun readFully(buffer: ByteArray, offset: Int, length: Int, throwIfEndOfInput: Boolean): Boolean {
            val end = pos + length
            if (end > raf.length()) {
                if (throwIfEndOfInput) throw EOFException()
                val avail = (raf.length() - pos).toInt()
                raf.seek(pos)
                var done = 0
                while (done < avail) {
                    val r = raf.read(buffer, offset + done, avail - done)
                    if (r < 0) break
                    done += r
                }
                pos += done; peekPos = pos
                return false
            }
            raf.seek(pos)
            var done = 0
            while (done < length) {
                val r = raf.read(buffer, offset + done, length - done)
                if (r < 0) break
                done += r
            }
            pos += done; peekPos = pos
            return done == length
        }

        override fun readFully(buffer: ByteArray, offset: Int, length: Int) {
            readFully(buffer, offset, length, true)
        }

        override fun skip(length: Int): Int {
            val target = minOf(raf.length(), pos + length)
            val moved = (target - pos).toInt()
            pos = target
            peekPos = pos
            return moved
        }

        override fun skipFully(length: Int, throwIfEndOfInput: Boolean): Boolean {
            val end = pos + length
            if (end > raf.length()) {
                if (throwIfEndOfInput) throw EOFException()
                pos = raf.length(); peekPos = pos
                return false
            }
            pos = end; peekPos = pos
            return true
        }

        override fun skipFully(length: Int) {
            skipFully(length, true)
        }

        override fun peek(buffer: ByteArray, offset: Int, length: Int): Int {
            if (peekPos >= raf.length()) return C.RESULT_END_OF_INPUT
            raf.seek(peekPos)
            val r = raf.read(buffer, offset, length)
            if (r > 0) peekPos += r
            return if (r < 0) C.RESULT_END_OF_INPUT else r
        }

        override fun peekFully(buffer: ByteArray, offset: Int, length: Int, throwIfEndOfInput: Boolean): Boolean {
            val end = peekPos + length
            if (end > raf.length()) {
                if (throwIfEndOfInput) throw EOFException()
                peekPos = raf.length()
                return false
            }
            raf.seek(peekPos)
            var done = 0
            while (done < length) {
                val r = raf.read(buffer, offset + done, length - done)
                if (r < 0) break
                done += r
            }
            peekPos += done
            return done == length
        }

        override fun peekFully(buffer: ByteArray, offset: Int, length: Int) {
            peekFully(buffer, offset, length, true)
        }

        override fun advancePeekPosition(length: Int, throwIfEndOfInput: Boolean): Boolean {
            val end = peekPos + length
            if (end > raf.length()) {
                if (throwIfEndOfInput) throw EOFException()
                peekPos = raf.length()
                return false
            }
            peekPos = end
            return true
        }

        override fun advancePeekPosition(length: Int) {
            advancePeekPosition(length, true)
        }

        override fun resetPeekPosition() {
            peekPos = pos
        }

        override fun getPeekPosition(): Long = peekPos
        override fun getPosition(): Long = pos
        override fun getLength(): Long = raf.length()

        override fun <E : Throwable> setRetryPosition(position: Long, e: E): Nothing = throw e
    }
}
