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
import java.io.EOFException
import kotlin.math.roundToLong

/**
 * 部分封装不规范的 MP4（含 B 帧但缺少 ctts 表）会把容器时间戳给成单调递增的 DTS。
 * MediaCodec 按真实显示顺序（由 H.264 POC 决定）输出帧，但携带的是输入端容器 PTS，
 * 导致输出帧时间戳非单调 → ExoPlayer 持续主动丢帧（软解、硬解都会低帧率）。
 *
 * 本包装层采用三态非对称自检测状态机（UNDECIDED → PASSTHROUGH_VALID / FIX_MISSING_CTTS）：
 * 1. 判正常（一票否决锁存）：未 seek 的连续样本中一旦出现容器 PTS 倒退（timeUs < lastIncomingTimeUs），
 *    立即锁存 PASSTHROUGH_VALID，释放缓冲并永久零拷贝直通。
 * 2. 判坏（开启修正）：同一 GOP 内相邻非 IDR 样本出现「POC 倒退但 timeUs 前进」时开启修正，
 *    不再使用会误伤多 GOP / 非 30fps / 纯 IPPP 视频的旧规则 B。
 * 3. 冷启动零漏改：仅在 UNDECIDED 且发生 POC 前跳时暂存最多 1 个样本；一旦判定、EOF、format 变化或
 *    seek 时立即释放/丢弃，稳态零额外延迟。
 * 4. 帧时长估测：使用最近有效 stts 解码步长的中位数替代 EMA，开启修正瞬间回溯重算首组锚点，
 *    并动态适配 pocStep（默认 2，见奇数 POC 自动切为 1）。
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

    fun startCodeLengthAt(b: ByteArray, offset: Int, limit: Int = b.size): Int {
        if (offset + 3 > limit) return 0
        if (b[offset].toInt() != 0 || b[offset + 1].toInt() != 0) return 0
        if (b[offset + 2].toInt() == 1) return 3
        if (offset + 4 <= limit && b[offset + 2].toInt() == 0 && b[offset + 3].toInt() == 1) return 4
        return 0
    }

    fun isSpsNal(bytes: ByteArray): Boolean {
        val start = startCodeLengthAt(bytes, 0, bytes.size)
        return start < bytes.size && (bytes[start].toInt() and 0x1F) == 7
    }

    fun parse(spsBytes: ByteArray): H264PocSpsInfo? = runCatching {
        if (spsBytes.isEmpty()) return null
        var start = startCodeLengthAt(spsBytes, 0, spsBytes.size)
        if (start >= spsBytes.size || (spsBytes[start].toInt() and 0x1F) != 7) return null
        start += 1 // strip NAL header byte (0x67 / nal_unit_type == 7)
        if (start >= spsBytes.size) return null

        val br = RbspBitReader(spsBytes, start, spsBytes.size)
        val profileIdc = br.u(8)
        br.u(8) // constraint flags + reserved
        br.u(8) // level_idc
        br.ue() // seq_parameter_set_id

        var separateColourPlane = false
        if (profileIdc in HIGH_PROFILES) {
            val chromaFormatIdc = br.ue()
            if (chromaFormatIdc == 3) {
                separateColourPlane = br.u(1) == 1
            }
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

        if (br.overflow) return null
        if (log2MaxFrameNumMinus4 !in 0..12) return null
        if (picOrderCntType == 0 && log2MaxPocLsbMinus4 !in 0..12) return null

        val pocLsbBits = log2MaxPocLsbMinus4 + 4
        H264PocSpsInfo(
            supported = picOrderCntType == 0 && frameMbsOnlyFlag == 1 && !separateColourPlane,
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
    var overflow: Boolean = false
        private set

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
                if (w + 1 >= out.size) break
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
            overflow = true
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
        while (!overflow && zeros < 31 && u(1) == 0) zeros++
        if (overflow || zeros >= 30) {
            overflow = true
            return 0
        }
        if (zeros == 0) return 0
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
        if (limit < 6) return null

        // Mp4Extractor 送给 TrackOutput 的样本使用 Annex-B 起始码（00 00 01 / 00 00 00 01）。
        if (H264SpsPocParser.startCodeLengthAt(sample, 0, limit) > 0) {
            var k = 0
            while (k + 3 <= limit) {
                val prefix = H264SpsPocParser.startCodeLengthAt(sample, k, limit)
                if (prefix == 0) {
                    k++
                    continue
                }
                val nalStart = k + prefix
                if (nalStart >= limit) break
                val nalType = sample[nalStart].toInt() and 0x1F
                if (nalType == 1 || nalType == 5) {
                    // 仅需检查 slice header 前 ~96 字节，避免对数 MB 的关键帧做全量扫描。
                    val scanEnd = minOf(limit, nalStart + SLICE_HEADER_SCAN_BYTES)
                    var next = scanEnd
                    var j = nalStart + 1
                    while (j + 2 < scanEnd) {
                        if (H264SpsPocParser.startCodeLengthAt(sample, j, scanEnd) > 0) {
                            next = j
                            break
                        }
                        j++
                    }
                    val nalLen = next - nalStart
                    if (nalLen >= MIN_SLICE_NAL_BYTES) {
                        return parseSlice(sample, nalStart, nalLen)
                    }
                    k = next
                    continue
                }
                var next = limit
                var j = nalStart + 1
                while (j + 2 < limit) {
                    if (H264SpsPocParser.startCodeLengthAt(sample, j, limit) > 0) {
                        next = j
                        break
                    }
                    j++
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
            if ((nalType == 1 || nalType == 5) && nl >= MIN_SLICE_NAL_BYTES) {
                return parseSlice(sample, k + 4, nl)
            }
            k += 4 + nl
        }
        return null
    }

    private fun parseSlice(sample: ByteArray, nalHeaderOffset: Int, nalBytes: Int): PocSlice? {
        if (nalBytes < MIN_SLICE_NAL_BYTES || !sps.supported) return null
        val firstByte = sample[nalHeaderOffset].toInt()
        val nalType = firstByte and 0x1F
        val nalRefIdc = (firstByte ushr 5) and 3
        val isIdr = nalType == 5

        val rbspEnd = minOf(sample.size, nalHeaderOffset + nalBytes, nalHeaderOffset + SLICE_HEADER_SCAN_BYTES)
        val br = RbspBitReader(sample, nalHeaderOffset + 1, rbspEnd, rbspScratch)
        br.ue() // first_mb_in_slice
        br.ue() // slice_type
        br.ue() // pic_parameter_set_id
        br.u(sps.frameNumBits)
        if (isIdr) br.ue() // idr_pic_id

        val lsb = br.u(sps.pocLsbBits)
        if (br.overflow) return null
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

    companion object {
        private const val MIN_SLICE_NAL_BYTES = 3
        private const val SLICE_HEADER_SCAN_BYTES = 96
    }
}

internal class VideoPocFixTrackOutput(
    private val delegate: TrackOutput,
    private val log: (String) -> Unit = { AppLog.log("CODEC", it) }
) : TrackOutput {

    private enum class Mode {
        UNDECIDED,
        PASSTHROUGH_VALID,
        FIX_MISSING_CTTS
    }

    private class PendingSample(
        val bytes: ByteArray,
        val byteLen: Int,
        val poc: Int,
        val timeUs: Long,
        val flags: Int,
        val size: Int,
        val offset: Int,
        val cryptoData: TrackOutput.CryptoData?
    )

    private var sps: H264PocSpsInfo? = null
    private var pocState: H264PocState? = null
    private var mode = Mode.UNDECIDED

    internal val isFixEnabledForTest: Boolean get() = mode == Mode.FIX_MISSING_CTTS
    internal val isValidCttsLatchedForTest: Boolean get() = mode == Mode.PASSTHROUGH_VALID
    internal var recordForTest = false
    internal val emittedForTest = ArrayList<Pair<Int, Long>>()

    private var formatFrameDurUs: Double? = null
    private val sttsDeltas = LongArray(DELTA_WINDOW_SIZE)
    private var sttsDeltaCount = 0
    private var sttsDeltaCursor = 0

    private var pocStep = 2
    private var groupFrameDurUs = DEFAULT_FRAME_DUR_US
    private var groupAnchorTimeUs: Long? = null
    private var groupAnchorSampleTimeUs: Long? = null
    private var groupAnchorSamplePoc = 0

    private var lastIncomingTimeUs: Long? = null
    private var prevNonIdrPoc: Int? = null
    private var prevNonIdrTimeUs: Long? = null
    private var prevPocInGop: Int? = null
    private var undecidedSamplesSeen = 0

    // 冷启动检测期单样本暂存（仅在 UNDECIDED 且尚未完成判定前使用）
    private var pendingSample: PendingSample? = null
    private var stagingCurrentSample = false
    private var stagingBuf: ByteArray? = null
    private var stagingLen = 0

    // 稳态流式读取样本头（仅在需要解析 POC 时分配，上限 64KB）
    private var headerPeekBuf: ByteArray? = null
    private var headerPeekLen = 0
    private var chunkBuf: ByteArray? = null
    private val chunkParsable = ParsableByteArray()

    fun onSeek() {
        discardPendingAndStaging()
        headerPeekLen = 0
        lastIncomingTimeUs = null
        prevNonIdrPoc = null
        prevNonIdrTimeUs = null
        prevPocInGop = null
        groupAnchorTimeUs = null
        groupAnchorSampleTimeUs = null
        groupAnchorSamplePoc = 0
        pocState?.reset()
    }

    fun onEndOfInput() {
        flushPending(useCorrectedTime = mode == Mode.FIX_MISSING_CTTS)
        discardStaging()
    }

    override fun durationUs(durationUs: Long) {
        delegate.durationUs(durationUs)
    }

    override fun format(format: Format) {
        flushPending(useCorrectedTime = mode == Mode.FIX_MISSING_CTTS)
        discardStaging()
        headerPeekLen = 0
        lastIncomingTimeUs = null
        prevNonIdrPoc = null
        prevNonIdrTimeUs = null
        prevPocInGop = null
        groupAnchorTimeUs = null
        groupAnchorSampleTimeUs = null
        groupAnchorSamplePoc = 0
        undecidedSamplesSeen = 0
        pocStep = 2
        sttsDeltaCount = 0
        sttsDeltaCursor = 0
        mode = Mode.UNDECIDED
        formatFrameDurUs = if (format.frameRate > 1f && format.frameRate <= 240f) {
            1_000_000.0 / format.frameRate.toDouble()
        } else {
            null
        }
        groupFrameDurUs = formatFrameDurUs ?: DEFAULT_FRAME_DUR_US

        if (format.sampleMimeType == "video/avc") {
            val spsBytes = findSpsInInitData(format.initializationData)
            val parsed = spsBytes?.let { H264SpsPocParser.parse(it) }
            if (parsed != null && parsed.supported) {
                sps = parsed
                pocState = H264PocState(parsed)
            } else {
                sps = null
                pocState = null
                releaseBuffers()
            }
        } else {
            sps = null
            pocState = null
            releaseBuffers()
        }
        delegate.format(format)
    }

    private fun findSpsInInitData(initData: List<ByteArray>): ByteArray? =
        initData.firstOrNull { H264SpsPocParser.isSpsNal(it) } ?: initData.firstOrNull()

    private fun shouldStageCurrentSample(): Boolean =
        pocState != null &&
            mode == Mode.UNDECIDED &&
            (stagingCurrentSample || pendingSample != null || undecidedSamplesSeen < MAX_UNDECIDED_STAGING_SAMPLES)

    override fun sampleData(
        input: DataReader,
        length: Int,
        allowEndOfInput: Boolean,
        sampleDataPart: Int
    ): Int {
        if (pocState == null || mode == Mode.PASSTHROUGH_VALID || length <= 0) {
            return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }
        if (sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            fallbackStagedToDirect()
            return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }

        val chunk = ensureChunkBuf(length)
        if (shouldStageCurrentSample()) {
            if (stagingLen + length > MAX_STAGING_BYTES) {
                fallbackStagedToDirect()
            } else {
                var read = 0
                while (read < length) {
                    val r = input.read(chunk, read, length - read)
                    if (r <= 0) break
                    read += r
                }
                if (read == 0) {
                    if (allowEndOfInput) return C.RESULT_END_OF_INPUT
                    throw EOFException()
                }
                stagingCurrentSample = true
                appendStaging(chunk, 0, read)
                return read
            }
        }

        // 稳态直通读取：仅在前 HEADER_PEEK_LIMIT 字节内拷贝用于解析 POC，超过后零拷贝直通。
        if (headerPeekLen >= HEADER_PEEK_LIMIT) {
            return delegate.sampleData(input, length, allowEndOfInput, sampleDataPart)
        }

        var read = 0
        while (read < length) {
            val r = input.read(chunk, read, length - read)
            if (r <= 0) break
            read += r
        }
        if (read == 0) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw EOFException()
        }
        appendHeaderPeek(chunk, 0, read)
        chunkParsable.reset(chunk)
        chunkParsable.setLimit(read)
        chunkParsable.setPosition(0)
        delegate.sampleData(chunkParsable, read, sampleDataPart)
        return read
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (pocState == null || mode == Mode.PASSTHROUGH_VALID || length <= 0) {
            delegate.sampleData(data, length, sampleDataPart)
            return
        }
        if (sampleDataPart != TrackOutput.SAMPLE_DATA_PART_MAIN) {
            fallbackStagedToDirect()
            delegate.sampleData(data, length, sampleDataPart)
            return
        }

        val start = data.position
        val avail = maxOf(0, data.limit() - start)
        val toRead = minOf(length, avail)

        if (shouldStageCurrentSample()) {
            if (stagingLen + toRead > MAX_STAGING_BYTES) {
                fallbackStagedToDirect()
            } else {
                stagingCurrentSample = true
                appendStaging(data.data, start, toRead)
                data.skipBytes(length)
                return
            }
        }

        if (headerPeekLen < HEADER_PEEK_LIMIT && toRead > 0) {
            appendHeaderPeek(data.data, start, toRead)
        }
        delegate.sampleData(data, length, sampleDataPart)
    }

    override fun sampleMetadata(
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        val state = pocState
        if (state == null || mode == Mode.PASSTHROUGH_VALID) {
            if (recordForTest) emittedForTest.add(-2 to timeUs)
            delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
            return
        }

        val wasStaged = stagingCurrentSample
        val stagedBytes = stagingBuf
        val stagedSize = stagingLen
        val slice = if (wasStaged && stagedBytes != null && stagedSize > 0) {
            runCatching { state.readPoc(stagedBytes, stagedSize) }.getOrNull()
        } else if (!wasStaged && headerPeekLen > 0) {
            val peek = headerPeekBuf
            if (peek != null) runCatching { state.readPoc(peek, headerPeekLen) }.getOrNull() else null
        } else {
            null
        }
        headerPeekLen = 0

        // 加密样本不暂存，直接刷新待发样本并透传当前样本。
        if (cryptoData != null) {
            flushPending(useCorrectedTime = mode == Mode.FIX_MISSING_CTTS)
            if (wasStaged) forwardStagingBytes()
            discardStaging()
            emitSample(slice?.poc ?: -2, timeUs, flags, size, offset, cryptoData)
            return
        }

        if (slice == null) {
            flushPending(useCorrectedTime = mode == Mode.FIX_MISSING_CTTS)
            if (wasStaged) forwardStagingBytes()
            discardStaging()
            emitSample(-2, timeUs, flags, size, offset, null)
            return
        }

        val prevIn = lastIncomingTimeUs
        // 一票否决：未 seek 的连续样本中一旦容器 PTS 倒退，说明存在有效 ctts。
        if (mode == Mode.UNDECIDED && prevIn != null && timeUs < prevIn) {
            mode = Mode.PASSTHROUGH_VALID
            flushPending(useCorrectedTime = false)
            if (wasStaged) forwardStagingBytes()
            releaseBuffers()
            emitSample(slice.poc, timeUs, flags, size, offset, null)
            return
        }

        // 记录有效 stts 步长到环形窗口（用于中位数帧时长估计）。
        if (prevIn != null) {
            val d = timeUs - prevIn
            if (d in 1_000L..500_000L) {
                recordSttsDelta(d)
            }
        }
        lastIncomingTimeUs = timeUs

        // 动态适配 pocStep（默认 2，遇奇数 POC 自动切换为 1）。
        if (slice.poc != 0 && (slice.poc and 1) != 0 && pocStep != 1) {
            pocStep = 1
            recomputeGroupAnchor()
        }

        val isGroupStart = slice.isIdr || (flags and C.BUFFER_FLAG_KEY_FRAME) != 0
        if (isGroupStart || groupAnchorTimeUs == null) {
            groupFrameDurUs = currentFrameDurUs()
            groupAnchorSampleTimeUs = timeUs
            groupAnchorSamplePoc = slice.poc
            recomputeGroupAnchor()
            if (isGroupStart) {
                prevNonIdrPoc = null
                prevNonIdrTimeUs = null
                prevPocInGop = null
            }
        }

        if (mode == Mode.UNDECIDED) {
            val p = prevNonIdrPoc
            val pt = prevNonIdrTimeUs
            val inversion = !isGroupStart && p != null && pt != null &&
                slice.poc < p && timeUs > pt
            if (inversion) {
                mode = Mode.FIX_MISSING_CTTS
                // 触发瞬间用已收集的 stts 中位数立即回溯重算首组帧时长与锚点。
                groupFrameDurUs = currentFrameDurUs()
                recomputeGroupAnchor()
                log(
                    "MP4 B 帧缺少单调显示 PTS（疑似无 ctts），启用 POC 时间戳修正 " +
                        "(frameDurUs=${groupFrameDurUs.roundToLong()}, pocStep=$pocStep)"
                )
                flushPending(useCorrectedTime = true)
                if (wasStaged) forwardStagingBytes()
                discardStaging()
                updateGopTracking(isGroupStart, slice.poc, timeUs)
                emitSample(slice.poc, correctedTimeUs(slice.poc), flags, size, offset, null)
                return
            }

            undecidedSamplesSeen++
            val pocJump = !isGroupStart && prevPocInGop != null && (slice.poc - prevPocInGop!!) > pocStep
            updateGopTracking(isGroupStart, slice.poc, timeUs)

            // 最多暂存 1 个发生 POC 跳跃的样本，确保坏文件冷启动零漏改，同时纯 IPPP 全程零延迟。
            flushPending(useCorrectedTime = false)
            if (wasStaged && stagedBytes != null && pocJump) {
                pendingSample = PendingSample(
                    bytes = stagedBytes.copyOf(stagedSize),
                    byteLen = stagedSize,
                    poc = slice.poc,
                    timeUs = timeUs,
                    flags = flags,
                    size = size,
                    offset = offset,
                    cryptoData = null
                )
                discardStaging()
                return
            }

            if (wasStaged) forwardStagingBytes()
            discardStaging()
            if (undecidedSamplesSeen >= MAX_UNDECIDED_STAGING_SAMPLES && pendingSample == null) {
                stagingBuf = null
            }
            emitSample(slice.poc, timeUs, flags, size, offset, null)
            return
        }

        // FIX_MISSING_CTTS 稳态路径
        updateGopTracking(isGroupStart, slice.poc, timeUs)
        if (wasStaged) forwardStagingBytes()
        discardStaging()
        emitSample(slice.poc, correctedTimeUs(slice.poc), flags, size, offset, null)
    }

    private fun updateGopTracking(isGroupStart: Boolean, poc: Int, timeUs: Long) {
        if (!isGroupStart) {
            prevNonIdrPoc = poc
            prevNonIdrTimeUs = timeUs
        }
        prevPocInGop = poc
    }

    private fun recordSttsDelta(deltaUs: Long) {
        sttsDeltas[sttsDeltaCursor] = deltaUs
        sttsDeltaCursor = (sttsDeltaCursor + 1) % DELTA_WINDOW_SIZE
        if (sttsDeltaCount < DELTA_WINDOW_SIZE) sttsDeltaCount++
    }

    private fun currentFrameDurUs(): Double {
        if (sttsDeltaCount <= 0) return formatFrameDurUs ?: DEFAULT_FRAME_DUR_US
        val copy = sttsDeltas.copyOf(sttsDeltaCount)
        copy.sort()
        val mid = sttsDeltaCount / 2
        return if (sttsDeltaCount % 2 == 1) {
            copy[mid].toDouble()
        } else {
            (copy[mid - 1] + copy[mid]) / 2.0
        }
    }

    private fun rankOf(poc: Int): Double = poc.toDouble() / pocStep

    private fun recomputeGroupAnchor() {
        val anchorSampleTime = groupAnchorSampleTimeUs ?: return
        groupAnchorTimeUs = anchorSampleTime - (rankOf(groupAnchorSamplePoc) * groupFrameDurUs).roundToLong()
    }

    private fun correctedTimeUs(poc: Int): Long {
        val anchor = groupAnchorTimeUs ?: return lastIncomingTimeUs ?: 0L
        return anchor + (rankOf(poc) * groupFrameDurUs).roundToLong()
    }

    private fun emitSample(
        poc: Int,
        timeUs: Long,
        flags: Int,
        size: Int,
        offset: Int,
        cryptoData: TrackOutput.CryptoData?
    ) {
        if (recordForTest) emittedForTest.add(poc to timeUs)
        delegate.sampleMetadata(timeUs, flags, size, offset, cryptoData)
    }

    private fun flushPending(useCorrectedTime: Boolean) {
        val p = pendingSample ?: return
        pendingSample = null
        if (p.byteLen > 0) {
            chunkParsable.reset(p.bytes)
            chunkParsable.setLimit(p.byteLen)
            chunkParsable.setPosition(0)
            delegate.sampleData(chunkParsable, p.byteLen, TrackOutput.SAMPLE_DATA_PART_MAIN)
        }
        val outTime = if (useCorrectedTime && groupAnchorTimeUs != null) {
            correctedTimeUs(p.poc)
        } else {
            p.timeUs
        }
        emitSample(p.poc, outTime, p.flags, p.size, p.offset, p.cryptoData)
    }

    private fun fallbackStagedToDirect() {
        flushPending(useCorrectedTime = mode == Mode.FIX_MISSING_CTTS)
        if (stagingCurrentSample) {
            val buf = stagingBuf
            val len = stagingLen
            if (buf != null && len > 0) {
                appendHeaderPeek(buf, 0, len)
                chunkParsable.reset(buf)
                chunkParsable.setLimit(len)
                chunkParsable.setPosition(0)
                delegate.sampleData(chunkParsable, len, TrackOutput.SAMPLE_DATA_PART_MAIN)
            }
            discardStaging()
        }
    }

    private fun forwardStagingBytes() {
        val buf = stagingBuf ?: return
        val len = stagingLen
        if (len <= 0) return
        chunkParsable.reset(buf)
        chunkParsable.setLimit(len)
        chunkParsable.setPosition(0)
        delegate.sampleData(chunkParsable, len, TrackOutput.SAMPLE_DATA_PART_MAIN)
    }

    private fun ensureChunkBuf(minSize: Int): ByteArray {
        val cur = chunkBuf
        if (cur != null && cur.size >= minSize) return cur
        val next = ByteArray(maxOf(minSize * 2, 65536))
        chunkBuf = next
        return next
    }

    private fun appendStaging(src: ByteArray, offset: Int, count: Int) {
        if (count <= 0) return
        var buf = stagingBuf
        val needed = stagingLen + count
        if (buf == null || buf.size < needed) {
            val newSize = maxOf(needed, (buf?.size ?: 131072) * 2).coerceAtMost(MAX_STAGING_BYTES)
            buf = if (buf == null) ByteArray(newSize) else buf.copyOf(newSize)
            stagingBuf = buf
        }
        System.arraycopy(src, offset, buf, stagingLen, count)
        stagingLen += count
    }

    private fun appendHeaderPeek(src: ByteArray, offset: Int, count: Int) {
        if (count <= 0 || headerPeekLen >= HEADER_PEEK_LIMIT) return
        val canCopy = minOf(count, HEADER_PEEK_LIMIT - headerPeekLen)
        var buf = headerPeekBuf
        if (buf == null || buf.size < headerPeekLen + canCopy) {
            val newSize = maxOf(headerPeekLen + canCopy, (buf?.size ?: 16384) * 2).coerceAtMost(HEADER_PEEK_LIMIT)
            buf = if (buf == null) ByteArray(newSize) else buf.copyOf(newSize)
            headerPeekBuf = buf
        }
        System.arraycopy(src, offset, buf, headerPeekLen, canCopy)
        headerPeekLen += canCopy
    }

    private fun discardStaging() {
        stagingCurrentSample = false
        stagingLen = 0
        if (mode != Mode.UNDECIDED || (undecidedSamplesSeen >= MAX_UNDECIDED_STAGING_SAMPLES && pendingSample == null)) {
            stagingBuf = null
        }
    }

    private fun discardPendingAndStaging() {
        pendingSample = null
        stagingCurrentSample = false
        stagingLen = 0
    }

    private fun releaseBuffers() {
        pendingSample = null
        stagingCurrentSample = false
        stagingLen = 0
        stagingBuf = null
        headerPeekLen = 0
        headerPeekBuf = null
        chunkBuf = null
    }

    companion object {
        private const val HEADER_PEEK_LIMIT = 64 * 1024
        private const val MAX_STAGING_BYTES = 8 * 1024 * 1024
        private const val MAX_UNDECIDED_STAGING_SAMPLES = 16
        private const val DELTA_WINDOW_SIZE = 15
        private const val DEFAULT_FRAME_DUR_US = 33_366.67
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

    override fun read(input: ExtractorInput, positionHolder: PositionHolder): Int {
        val result = delegate.read(input, positionHolder)
        if (result == Extractor.RESULT_END_OF_INPUT) {
            fixers.forEach { it.onEndOfInput() }
        }
        return result
    }

    override fun seek(position: Long, timeUs: Long) {
        fixers.forEach { it.onSeek() }
        delegate.seek(position, timeUs)
    }

    override fun release() {
        fixers.forEach { it.onSeek() }
        delegate.release()
    }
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
