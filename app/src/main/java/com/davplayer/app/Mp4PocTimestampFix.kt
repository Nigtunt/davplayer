package com.davplayer.app

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.extractor.text.SubtitleParser
import kotlin.math.roundToLong

/**
 * 部分封装不规范的 MP4（含 B 帧但缺少 ctts 表）会把容器时间戳给成单调递增的 DTS。
 * MediaCodec 按真实显示顺序（由 H.264 POC 决定）输出帧，但携带的是输入端容器 PTS，
 * 导致输出帧时间戳非单调 → ExoPlayer 持续主动丢帧（软解、硬解都会低帧率）。
 *
 * 本包装层在样本写入时解析 slice 的 PicOrderCnt（POC，零额外网络读取），在 sampleMetadata 时
 * 按「组内 IDR 时间锚点 + (POC/2) × 帧时长」还原真实显示时间戳：
 * - 每个 GOP 组内修正后时间戳集合与原容器时间槽集合一致，不改变总时长、seek map 与整体音画偏移；
 * - 对 POC 是严格递增线性函数，解码器按显示顺序输出时时间戳天然严格单调；
 * - 仅在检测到「POC 倒退但 timeUs 前进」的矛盾时开启，正常带 ctts 或无 B 帧的 MP4 原样透传。
 */

internal data class H264PocSpsInfo(
    val supported: Boolean,
    val frameNumBits: Int,
    val pocLsbBits: Int,
    val maxPicOrderCntLsb: Int
)

internal object H264SpsPocParser {
    private val HIGH_PROFILES = setOf(
        100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135
    )

    fun parse(spsBytes: ByteArray): H264PocSpsInfo? = runCatching {
        if (spsBytes.isEmpty()) return null
        var start = 0
        if (spsBytes.size >= 4 && spsBytes[0].toInt() == 0 && spsBytes[1].toInt() == 0 &&
            spsBytes[2].toInt() == 0 && spsBytes[3].toInt() == 1
        ) {
            start = 4
        } else if (spsBytes.size >= 3 && spsBytes[0].toInt() == 0 &&
            spsBytes[1].toInt() == 0 && spsBytes[2].toInt() == 1
        ) {
            start = 3
        }
        if (start < spsBytes.size && (spsBytes[start].toInt() and 0x1F) == 7) {
            start += 1 // strip NAL header byte 0x67
        }
        if (start >= spsBytes.size) return null

        val br = RbspBitReader(spsBytes, start, spsBytes.size)
        val profileIdc = br.u(8)
        br.u(8) // constraint flags + reserved
        br.u(8) // level_idc
        br.ue() // seq_parameter_set_id

        if (profileIdc in HIGH_PROFILES) {
            val chromaFormatIdc = br.ue()
            if (chromaFormatIdc == 3) br.u(1)
            br.ue() // bit_depth_luma_minus8
            br.ue() // bit_depth_chroma_minus8
            br.u(1) // qpprime_y_zero_transform_bypass_flag
            if (br.u(1) == 1) { // seq_scaling_matrix_present_flag
                val count = if (chromaFormatIdc != 3) 8 else 12
                for (i in 0 until count) {
                    if (br.u(1) == 1) {
                        skipScalingList(br, if (i < 6) 16 else 64)
                    }
                }
            }
        }

        val log2MaxFrameNumMinus4 = br.ue()
        val picOrderCntType = br.ue()
        var log2MaxPocLsbMinus4 = 0
        when (picOrderCntType) {
            0 -> log2MaxPocLsbMinus4 = br.ue()
            1 -> {
                br.u(1) // delta_pic_order_always_zero_flag
                br.se() // offset_for_non_ref_pic
                br.se() // offset_for_top_to_bottom_field
                val cycleCount = br.ue()
                if (cycleCount > 256) return null
                repeat(cycleCount) { br.se() }
            }
            2 -> Unit
            else -> return null
        }

        br.ue() // max_num_ref_frames
        br.u(1) // gaps_in_frame_num_value_allowed_flag
        br.ue() // pic_width_in_mbs_minus1
        br.ue() // pic_height_in_map_units_minus1
        val frameMbsOnlyFlag = br.u(1)

        if (log2MaxFrameNumMinus4 !in 0..16) return null
        if (picOrderCntType == 0 && log2MaxPocLsbMinus4 !in 0..12) return null

        val pocLsbBits = log2MaxPocLsbMinus4 + 4
        H264PocSpsInfo(
            supported = picOrderCntType == 0 && frameMbsOnlyFlag == 1,
            frameNumBits = log2MaxFrameNumMinus4 + 4,
            pocLsbBits = pocLsbBits,
            maxPicOrderCntLsb = if (picOrderCntType == 0) 1 shl pocLsbBits else 0
        )
    }.getOrNull()

    private fun skipScalingList(br: RbspBitReader, size: Int) {
        var lastScale = 8
        var nextScale = 8
        repeat(size) {
            if (nextScale != 0) {
                nextScale = (lastScale + br.se() + 256) % 256
            }
            lastScale = if (nextScale != 0) nextScale else lastScale
        }
    }
}

/** Exp-Golomb bit reader over a slice/SPS RBSP with emulation-prevention removal. */
internal class RbspBitReader(
    source: ByteArray,
    start: Int,
    end: Int,
    private val scratch: ByteArray? = null
) {
    private val rbsp: ByteArray
    private val bitLength: Int
    private var pos = 0

    init {
        val safeStart = start.coerceIn(0, source.size)
        val safeEnd = end.coerceIn(safeStart, source.size)
        val out = scratch ?: ByteArray((safeEnd - safeStart).coerceAtLeast(1))
        var w = 0
        var i = safeStart
        while (i < safeEnd && w < out.size) {
            if (i + 2 < safeEnd && source[i].toInt() == 0 && source[i + 1].toInt() == 0 &&
                source[i + 2].toInt() == 3
            ) {
                out[w++] = 0
                out[w++] = 0
                i += 3
            } else {
                out[w++] = source[i++]
            }
        }
        rbsp = out
        bitLength = w * 8
    }

    fun u(n: Int): Int {
        if (n <= 0) return 0
        if (n > 31 || pos + n > bitLength) {
            pos = bitLength
            return 0
        }
        var v = 0
        repeat(n) {
            val byte = rbsp[pos ushr 3].toInt()
            val bit = (byte ushr (7 - (pos and 7))) and 1
            v = (v shl 1) or bit
            pos++
        }
        return v
    }

    fun ue(): Int {
        var zeros = 0
        while (zeros < 31 && u(1) == 0) zeros++
        if (zeros == 0) return 0
        if (zeros >= 30) return 0
        return ((1 shl zeros) - 1) + u(zeros)
    }

    fun se(): Int {
        val k = ue()
        return if (k % 2 == 1) (k + 1) / 2 else -(k / 2)
    }
}

internal data class PocSlice(val poc: Int, val isIdr: Boolean)

internal class H264PocState(private val sps: H264PocSpsInfo) {
    private val rbspScratch = ByteArray(128)
    private var prevLsb = 0
    private var prevMsb = 0

    fun reset() {
        prevLsb = 0
        prevMsb = 0
    }

    fun readPoc(sample: ByteArray, length: Int): PocSlice? {
        val limit = minOf(length, sample.size)
        if (limit < 8) return null

        // Mp4Extractor 送给 TrackOutput 的样本使用 Annex-B 起始码（00 00 01 / 00 00 00 01）。
        if (startCodeLengthAt(sample, 0, limit) > 0) {
            var k = 0
            while (k + 3 <= limit) {
                val prefix = startCodeLengthAt(sample, k, limit)
                if (prefix == 0) {
                    k++
                    continue
                }
                val nalStart = k + prefix
                if (nalStart >= limit) break
                var next = limit
                var j = nalStart + 1
                while (j + 2 < limit) {
                    if (startCodeLengthAt(sample, j, limit) > 0) {
                        next = j
                        break
                    }
                    j++
                }
                val nalType = sample[nalStart].toInt() and 0x1F
                if ((nalType == 1 || nalType == 5) && next - nalStart >= 6) {
                    return parseSlice(sample, nalStart, next - nalStart)
                }
                k = next
            }
            return null
        }

        // 兼容直接传入 AVCC 长度前缀样本的场景（回退）。
        var k = 0
        while (k + 4 <= limit) {
            val nl = ((sample[k].toInt() and 0xFF) shl 24) or
                ((sample[k + 1].toInt() and 0xFF) shl 16) or
                ((sample[k + 2].toInt() and 0xFF) shl 8) or
                (sample[k + 3].toInt() and 0xFF)
            if (nl <= 0 || k + 4 + nl > limit) break
            val nalType = sample[k + 4].toInt() and 0x1F
            if ((nalType == 1 || nalType == 5) && nl >= 6) {
                return parseSlice(sample, k + 4, nl)
            }
            k += 4 + nl
        }
        return null
    }

    private fun startCodeLengthAt(b: ByteArray, i: Int, limit: Int): Int {
        if (i + 3 > limit) return 0
        if (b[i].toInt() != 0 || b[i + 1].toInt() != 0) return 0
        if (b[i + 2].toInt() == 1) return 3
        if (i + 4 <= limit && b[i + 2].toInt() == 0 && b[i + 3].toInt() == 1) return 4
        return 0
    }

    private fun parseSlice(sample: ByteArray, nalHeaderOffset: Int, nalBytes: Int): PocSlice? {
        if (nalBytes < 6) return null
        val firstByte = sample[nalHeaderOffset].toInt()
        val nalType = firstByte and 0x1F
        val nalRefIdc = (firstByte ushr 5) and 3
        val isIdr = nalType == 5

        val rbspEnd = minOf(sample.size, nalHeaderOffset + nalBytes, nalHeaderOffset + 90)
        val br = RbspBitReader(sample, nalHeaderOffset + 1, rbspEnd, rbspScratch)
        br.ue() // first_mb_in_slice
        br.ue() // slice_type
        br.ue() // pic_parameter_set_id
        br.u(sps.frameNumBits)
        if (isIdr) br.ue() // idr_pic_id

        if (!sps.supported) return null
        val lsb = br.u(sps.pocLsbBits)
        val maxLsb = sps.maxPicOrderCntLsb

        if (isIdr) {
            prevMsb = 0
            prevLsb = 0
        }
        val msb = if (isIdr) {
            0
        } else when {
            lsb < prevLsb && (prevLsb - lsb) >= maxLsb / 2 -> prevMsb + maxLsb
            lsb > prevLsb && (lsb - prevLsb) > maxLsb / 2 -> prevMsb - maxLsb
            else -> prevMsb
        }
        val poc = msb + lsb
        if (isIdr || nalRefIdc != 0) {
            prevLsb = lsb
            prevMsb = msb
        }
        return PocSlice(poc, isIdr)
    }
}

internal class VideoPocFixTrackOutput(
    private val delegate: TrackOutput,
    private val log: (String) -> Unit = { AppLog.log("CODEC", it) }
) : TrackOutput {

    private var sps: H264PocSpsInfo? = null
    private var pocState: H264PocState? = null

    // 一旦检测到缺失 ctts 的特征，对该 track 保持修正（跨 seek 保持）
    private var needsFix = false
    internal val isFixEnabledForTest: Boolean get() = needsFix
    internal var recordForTest = false
    internal val emittedForTest = ArrayList<Pair<Int, Long>>()
    private var frameDurUs: Double? = null
    private var groupFrameDurUs = 33_366.67
    private var groupAnchorTimeUs: Long? = null
    private var lastIncomingTimeUs: Long? = null
    private var prevPoc: Int? = null
    private var prevPocTimeUs: Long? = null

    private var sampleAccum = ByteArray(262144)
    private var sampleAccumLen = 0
    private var chunkBuf = ByteArray(262144)
    private val chunkParsable = ParsableByteArray()

    fun onSeek() {
        prevPoc = null
        prevPocTimeUs = null
        lastIncomingTimeUs = null
        groupAnchorTimeUs = null
        sampleAccumLen = 0
        pocState?.reset()
    }

    override fun durationUs(durationUs: Long) {
        delegate.durationUs(durationUs)
    }

    override fun format(format: Format) {
        sampleAccumLen = 0
        prevPoc = null
        prevPocTimeUs = null
        lastIncomingTimeUs = null
        groupAnchorTimeUs = null
        if (format.sampleMimeType == "video/avc") {
            val spsBytes = format.initializationData.firstOrNull {
                it.isNotEmpty() && (it[0].toInt() and 0x1F) == 7
            } ?: format.initializationData.firstOrNull()
            val parsed = spsBytes?.let { H264SpsPocParser.parse(it) }
            if (parsed != null && parsed.supported) {
                sps = parsed
                pocState = H264PocState(parsed)
            } else {
                sps = null
                pocState = null
            }
        } else {
            sps = null
            pocState = null
        }
        delegate.format(format)
    }

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int
    ): Int {
        if (length <= 0 || sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }
        if (chunkBuf.size < length) chunkBuf = ByteArray(maxOf(length * 2, 65536))

        var read = 0
        while (read < length) {
            val r = input.read(chunkBuf, read, length - read)
            if (r <= 0) break
            read += r
        }
        if (read == 0) return C.RESULT_END_OF_INPUT

        chunkParsable.reset(chunkBuf)
        chunkParsable.setLimit(read)
        chunkParsable.setPosition(0)
        delegate.sampleData(chunkParsable, read, sampleDataPart)

        appendAccum(chunkBuf, 0, read)
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (sampleDataPart == TrackOutput.SAMPLE_DATA_PART_MAIN && length > 0) {
            val start = data.position
            val avail = maxOf(0, data.limit() - start)
            appendAccum(data.data, start, minOf(length, avail))
        }
        delegate.sampleData(data, length, sampleDataPart)
    }

    private fun appendAccum(src: ByteArray, offset: Int, count: Int) {
        if (count <= 0 || sampleAccumLen >= MAX_ACCUM_BYTES) return
        val canCopy = minOf(count, MAX_ACCUM_BYTES - sampleAccumLen)
        if (sampleAccum.size < sampleAccumLen + canCopy) {
            sampleAccum = sampleAccum.copyOf(
                maxOf(sampleAccumLen + canCopy, sampleAccum.size * 2)
            )
        }
        System.arraycopy(src, offset, sampleAccum, sampleAccumLen, canCopy)
        sampleAccumLen += canCopy
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        val state = pocState
        val slice = if (state != null && sampleAccumLen > 0) {
            runCatching { state.readPoc(sampleAccum, sampleAccumLen) }.getOrNull()
        } else {
            null
        }
        sampleAccumLen = 0

        if (slice != null) {
            val prevIn = lastIncomingTimeUs
            if (prevIn != null) {
                val d = timeUs - prevIn
                if (d in 1_000L..500_000L) {
                    val cur = frameDurUs
                    frameDurUs = if (cur == null) d.toDouble() else cur * 0.8 + d * 0.2
                }
            }
            lastIncomingTimeUs = timeUs

            // 始终维护当前 GOP 组的线性映射锚点（IDR 锚点让首帧修正值与容器 timeUs 完全一致）。
            if (slice.isIdr || groupAnchorTimeUs == null) {
                val gfd = frameDurUs ?: 33_366.67
                groupFrameDurUs = gfd
                groupAnchorTimeUs = timeUs - ((slice.poc / 2.0) * gfd).roundToLong()
            }

            if (!needsFix) {
                val p = prevPoc
                val pt = prevPocTimeUs
                // 规则 A：解码顺序中 timeUs 前进但 POC 倒退（容器误用 DTS 作 PTS，ctts 缺失的典型特征）。
                val ruleA = p != null && pt != null && slice.poc < p && timeUs > pt
                // 规则 B：紧跟 IDR 后的非 IDR 帧，其实际容器 timeUs 与 POC 显示顺序线性期望值相差超过 1 帧时长。
                // 这样第 1 个非 IDR 帧即可检出，避免自检测完成前漏改的首帧在冷启动产生个别乱序。
                val rank = slice.poc / 2
                val expected = groupAnchorTimeUs!! + (rank * groupFrameDurUs).roundToLong()
                val ruleB = !slice.isIdr && rank >= 2 &&
                    kotlin.math.abs(timeUs - expected) > groupFrameDurUs.toLong()
                if (ruleA || ruleB) {
                    needsFix = true
                    log("MP4 B 帧缺少单调显示 PTS（疑似无 ctts），启用 POC 时间戳修正")
                }
            }
            prevPoc = slice.poc
            prevPocTimeUs = timeUs

            if (needsFix) {
                val rank = slice.poc / 2
                val corrected = groupAnchorTimeUs!! + (rank * groupFrameDurUs).roundToLong()
                if (recordForTest) emittedForTest.add(slice.poc to corrected)
                delegate.sampleMetadata(corrected, flags, size, offset, cryptoData)
                return
            }
        }

        if (recordForTest) emittedForTest.add((slice?.poc ?: -2) to timeUs)
        delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }

    companion object {
        private const val MAX_ACCUM_BYTES = 4 * 1024 * 1024
    }
}

internal class Mp4PocFixExtractor(private val delegate: Extractor) : Extractor {
    private val fixers = ArrayList<VideoPocFixTrackOutput>()
    internal var recordForTest = false
    internal val fixersForTest: List<VideoPocFixTrackOutput> get() = fixers

    override fun sniff(input: ExtractorInput): Boolean = delegate.sniff(input)

    override fun init(extractorOutput: ExtractorOutput) {
        fixers.clear()
        delegate.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput {
                val real = extractorOutput.track(id, type)
                if (type == C.TRACK_TYPE_VIDEO) {
                    val f = VideoPocFixTrackOutput(real)
                    f.recordForTest = recordForTest
                    fixers.add(f)
                    return f
                }
                return real
            }

            override fun endTracks() = extractorOutput.endTracks()

            override fun seekMap(seekMap: SeekMap) = extractorOutput.seekMap(seekMap)
        })
    }

    override fun read(input: ExtractorInput, positionHolder: PositionHolder): Int =
        delegate.read(input, positionHolder)

    override fun seek(position: Long, timeUs: Long) {
        fixers.forEach { it.onSeek() }
        delegate.seek(position, timeUs)
    }

    override fun release() = delegate.release()
}

@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
internal class Mp4PocFixExtractorsFactory : ExtractorsFactory {
    // 持有一个 DefaultExtractorsFactory 实例并透传配置 setter，保留其默认 extractor 顺序与 flags。
    private val base = androidx.media3.extractor.DefaultExtractorsFactory()

    override fun createExtractors(): Array<Extractor> = wrap(base.createExtractors())

    override fun createExtractors(
        uri: Uri,
        responseHeaders: Map<String, List<String>>
    ): Array<Extractor> = wrap(base.createExtractors(uri, responseHeaders))

    override fun experimentalSetTextTrackTranscodingEnabled(enabled: Boolean): ExtractorsFactory {
        base.experimentalSetTextTrackTranscodingEnabled(enabled)
        return this
    }

    override fun setSubtitleParserFactory(subtitleParserFactory: SubtitleParser.Factory): ExtractorsFactory {
        base.setSubtitleParserFactory(subtitleParserFactory)
        return this
    }

    override fun experimentalSetCodecsToParseWithinGopSampleDependencies(
        codecsToParseWithinGopSampleDependencies: Int
    ): ExtractorsFactory {
        base.experimentalSetCodecsToParseWithinGopSampleDependencies(
            codecsToParseWithinGopSampleDependencies
        )
        return this
    }

    override fun setParseHagcMetadata(parseHagcMetadata: Boolean): ExtractorsFactory {
        base.setParseHagcMetadata(parseHagcMetadata)
        return this
    }

    private fun wrap(extractors: Array<Extractor>): Array<Extractor> =
        extractors.map { if (it is Mp4Extractor) Mp4PocFixExtractor(it) else it }.toTypedArray()
}
