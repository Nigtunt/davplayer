import AVFoundation
import Combine
import CoreGraphics
import Foundation
import MobileVLCKit
import UIKit
import ComposeApp

/// 封装 VLCMediaPlayer，只暴露 SwiftUI 需要的状态与操作。
/// 注意：VLCKit 的调用尽量都放在主线程，delegate 回调统一回主线程。
final class VLCPlayerController: NSObject, ObservableObject, VLCMediaPlayerDelegate {

    // 方案 A：关闭 audio-time-stretch，避免长按切 2x 时 scaletempo 重配与 CoreAudio 断音
    let player = VLCMediaPlayer(options: ["--no-audio-time-stretch"])
    /// 传给 VLCKit 的渲染视图（SwiftUI 用 UIViewRepresentable 承载）
    let videoView = UIView()

    @Published private(set) var isPlaying = false
    @Published private(set) var isBuffering = true
    @Published private(set) var currentTime: Double = 0
    @Published private(set) var duration: Double = 0
    @Published private(set) var rate: Double = 1
    @Published private(set) var errorMessage: String?
    @Published private(set) var subtitleTitles: [String] = []
    @Published private(set) var subtitleIndexes: [Int32] = []
    @Published private(set) var currentSubtitleIndex: Int32 = -1

    /// 进度回调：position / duration（秒）/ 本地封面路径
    var onProgress: ((Double, Double, String?) -> Void)?

    private var sourceURL: URL?
    private var mediaURL: URL?
    private var httpUser = ""
    private var httpPass = ""
    private var desiredRate: Float = 1
    private var pendingSeekMs: Int64 = 0
    /// 已下发但尚未收到时间回调确认的 seek 目标（秒）；期间保持 currentTime 为该值并暂停周期上报
    private var issuedSeekTarget: Double?
    private var seekConfirmDeadline: TimeInterval = 0
    private var coverPath: String?
    private var coverGenerator: AVAssetImageGenerator?
    private var coverToken = 0
    private var playStartedAt: TimeInterval = 0
    private var coverInFlight = false
    private var avCoverRetryAfter: TimeInterval = 0
    private var lastReportAt: TimeInterval = 0
    private var resolveTask: URLSessionDataTask?

    override init() {
        super.init()
        videoView.backgroundColor = .black
        videoView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        player.delegate = self
        player.drawable = videoView
    }

    // MARK: - 生命周期

    func start(url: URL, user: String, pass: String, startMs: Int64 = 0) {
        sourceURL = url
        mediaURL = url
        httpUser = user
        httpPass = pass
        pendingSeekMs = startMs
        issuedSeekTarget = nil
        coverPath = nil
        playStartedAt = 0
        coverInFlight = false
        avCoverRetryAfter = 0
        coverToken += 1
        coverGenerator?.cancelAllCGImageGeneration()
        coverGenerator = nil
        lastReportAt = Date().timeIntervalSince1970
        activateAudioSession()

        // OpenList/AList 播放网盘文件时会 302 到网盘直链。
        // VLC 自己跟随时不一定会带对 UA/鉴权；这里先用 URLSession 跟到最终地址再交给 VLC。
        resolveTask?.cancel()
        resolveRedirect(url: url, user: user, pass: pass) { [weak self] finalURL in
            DispatchQueue.main.async {
                guard let self else { return }
                if let finalURL {
                    self.mediaURL = finalURL
                }
                self.playCurrent()
            }
        }
    }

    func retry() {
        playCurrent()
    }

    func stop() {
        resolveTask?.cancel()
        resolveTask = nil
        coverToken += 1
        coverGenerator?.cancelAllCGImageGeneration()
        coverGenerator = nil
        // 仅在真正开始播放、无待下发续播 seek 且时长有效时回写；currentTime 在 seek 确认前保持为目标值
        if playStartedAt > 0 && pendingSeekMs == 0 && duration > 0 {
            onProgress?(currentTime, duration, coverPath)
        }
        player.stop()
        player.drawable = nil
        UIApplication.shared.isIdleTimerDisabled = false
        try? AVAudioSession.sharedInstance().setActive(false, options: [.notifyOthersOnDeactivation])
    }

    // MARK: - 播放控制

    func togglePlay() {
        if player.isPlaying {
            player.pause()
        } else {
            player.play()
            if desiredRate != 1 && abs(player.rate - desiredRate) > 0.01 {
                player.rate = desiredRate
            }
        }
    }

    func seek(to seconds: Double) {
        guard duration > 0 else { return }
        issueSeek(min(max(seconds, 0), duration))
    }

    func setRate(_ value: Double) {
        rate = value
        let target = Float(value)
        desiredRate = target
        if abs(player.rate - target) > 0.001 {
            player.rate = target
        }
    }

    func selectSubtitle(index: Int32) {
        player.currentVideoSubTitleIndex = index
        currentSubtitleIndex = index
    }

    // MARK: - 私有

    private func playCurrent() {
        guard let url = mediaURL else { return }

        errorMessage = nil
        isBuffering = true
        isPlaying = false
        currentTime = 0
        duration = 0
        subtitleTitles = []
        subtitleIndexes = []
        currentSubtitleIndex = -1
        playStartedAt = 0
        issuedSeekTarget = nil
        coverInFlight = false
        avCoverRetryAfter = 0
        lastReportAt = Date().timeIntervalSince1970
        coverToken += 1
        coverGenerator?.cancelAllCGImageGeneration()
        coverGenerator = nil

        let media = VLCMedia(url: url)
        // WebDAV 走网络，给一点缓冲；Basic 认证用 media option，避免密码出现在 URL 里
        var options: [AnyHashable: Any] = [
            "network-caching": 3500,
            // 和 Android 端一样带浏览器 UA，部分网盘直链会校验 UA
            "http-user-agent": "Mozilla/5.0 (iPad; CPU OS 17_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
            "http-referrer": url.absoluteString
        ]
        if !httpUser.isEmpty {
            options["http-user"] = httpUser
            options["http-pwd"] = httpPass
        }
        media.addOptions(options)

        player.media = media
        player.play()
    }

    /// 跟随 302，拿到 OpenList 后面的网盘直链
    private func resolveRedirect(
        url: URL,
        user: String,
        pass: String,
        completion: @escaping (URL?) -> Void
    ) {
        var request = URLRequest(url: url, timeoutInterval: 10)
        request.httpMethod = "HEAD"
        request.setValue(
            "Mozilla/5.0 (iPad; CPU OS 17_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
            forHTTPHeaderField: "User-Agent"
        )
        if !user.isEmpty {
            let token = Data("\(user):\(pass)".utf8).base64EncodedString()
            request.setValue("Basic \(token)", forHTTPHeaderField: "Authorization")
        }

        let task = URLSession.shared.dataTask(with: request) { _, response, error in
            let final = (response as? HTTPURLResponse)?.url
            if let error {
                PlayerBridge.shared.log(message: "重定向解析失败：\(error.localizedDescription)")
            } else {
                PlayerBridge.shared.log(
                    message: "重定向：\(url.host ?? "?") -> \(final?.host ?? "same")"
                )
            }
            completion(final)
        }
        resolveTask = task
        task.resume()
    }

    /// 外挂字幕（WebDAV 上的 srt/ass/ssa/vtt）
    func loadSubtitle(_ url: String) {
        guard let parsed = URL(string: url) else { return }
        player.addPlaybackSlave(parsed, type: .subtitle, enforce: true)
        // 字幕 slave 解析是异步的，稍后刷新轨道列表供选择器显示
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.8) { [weak self] in
            self?.refreshTracks()
        }
    }

    private func activateAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback, options: [])
        try? session.setActive(true)
    }

    private func refreshTracks() {
        let names = player.videoSubTitlesNames as? [String] ?? []
        let indexes = (player.videoSubTitlesIndexes as? [NSNumber] ?? []).map { $0.int32Value }
        subtitleTitles = names
        subtitleIndexes = indexes
        currentSubtitleIndex = player.currentVideoSubTitleIndex
    }

    private func syncState() {
        switch player.state {
        case .opening, .buffering:
            isBuffering = true
        case .playing:
            isBuffering = false
            isPlaying = true
            errorMessage = nil
            UIApplication.shared.isIdleTimerDisabled = true
            if desiredRate != 1 && abs(player.rate - desiredRate) > 0.01 {
                player.rate = desiredRate
            }
            if pendingSeekMs > 0 {
                let target = Double(pendingSeekMs) / 1000.0
                pendingSeekMs = 0
                issueSeek(target)
            }
        case .paused:
            isBuffering = false
            isPlaying = false
        case .stopped, .ended:
            isBuffering = false
            isPlaying = false
            UIApplication.shared.isIdleTimerDisabled = false
        case .error:
            isBuffering = false
            isPlaying = false
            errorMessage = "无法播放：格式不支持或网络异常"
            UIApplication.shared.isIdleTimerDisabled = false
        @unknown default:
            break
        }
        refreshTracks()
    }

    private func issueSeek(_ target: Double) {
        issuedSeekTarget = target
        seekConfirmDeadline = Date().timeIntervalSince1970 + 8
        currentTime = target
        player.time = VLCTime(int: Int32(target * 1000))
    }

    private func syncTime() {
        // 某些流上 state 回调只停在 buffering，但时间已经在走；以 isPlaying 为准修正 UI 状态
        if player.isPlaying {
            if isBuffering { isBuffering = false }
            if !isPlaying { isPlaying = true }
        }

        if let length = player.media?.length.intValue, length > 0 {
            duration = Double(length) / 1000
        }

        let now = Date().timeIntervalSince1970

        // 有些流不会走到 state=.playing 的 delegate，补一次时间回调里的续播 seek
        if pendingSeekMs > 0 && player.isPlaying {
            let target = Double(pendingSeekMs) / 1000.0
            pendingSeekMs = 0
            issueSeek(target)
            PlayerBridge.shared.log(message: "续播：seek \(Int(target))s")
        }

        // player.time 是缓存值，setTime 后不立即更新；seek 被接近目标的时间回调确认前保持目标进度
        if let target = issuedSeekTarget {
            let reported = max(0, Double(player.time.intValue) / 1000)
            let confirmed = abs(reported - target) <= 3.0 && (target == 0 || reported > 0)
            if confirmed || now >= seekConfirmDeadline {
                issuedSeekTarget = nil
                currentTime = reported
            } else {
                currentTime = target
            }
        } else {
            currentTime = max(0, Double(player.time.intValue) / 1000)
        }
        if player.isPlaying && playStartedAt == 0 {
            playStartedAt = now
        }
        if player.isPlaying {
            refreshCoverIfNeeded(now: now)
        }
        if player.isPlaying && issuedSeekTarget == nil && now - lastReportAt >= 5 {
            lastReportAt = now
            onProgress?(currentTime, duration, coverPath)
        }
    }

    /// 首次在真正开始播放 2.5 秒后生成封面（避免续播时 seek 未生效、倍速期间抢主线程）；
    /// 成功后不再重复生成，失败则按 avCoverRetryAfter 退避 30 秒后重试。
    private func refreshCoverIfNeeded(now: TimeInterval) {
        guard !coverInFlight, coverPath == nil else { return }
        guard playStartedAt > 0, now - playStartedAt >= 2.5 else { return }
        guard abs(desiredRate - 1.0) < 0.01 else { return }
        guard now >= avCoverRetryAfter else { return }
        refreshCover(now: now)
    }

    /// 生成封面：优先直接截当前渲染画面（和安卓端一致，对 MKV/RMVB 等容器也有效），
    /// 截不到（例如 OpenGL 图层无法快照）再用 AVFoundation 按当前播放位置抽帧。
    /// 不用 VLCKit 的 saveVideoSnapshot：部分流上会抛 Objective-C 异常导致进程崩溃。
    private func refreshCover(now: TimeInterval) {
        guard let mediaURL, let sourceURL else { return }
        let path = Self.coverFilePath(for: sourceURL)
        let position = coverPosition()
        // 先预设失败退避时间；任一分支成功时清零并写入 coverPath，AV 失败时也会刷新该时间
        avCoverRetryAfter = now + 30

        if let rawFrame = captureRenderedFrame() {
            coverInFlight = true
            let token = coverToken
            DispatchQueue.global(qos: .utility).async { [weak self] in
                let saved = Self.processAndSaveCover(rawFrame, to: path)
                DispatchQueue.main.async {
                    guard let self, self.coverToken == token else { return }
                    self.coverInFlight = false
                    if saved {
                        self.avCoverRetryAfter = 0
                        self.coverPath = path
                        self.onProgress?(self.currentTime, self.duration, path)
                        PlayerBridge.shared.log(message: "封面已更新（渲染画面）@\(Int(position))s")
                    } else {
                        self.coverInFlight = true
                        self.generateCoverViaAVFoundation(
                            mediaURL: mediaURL,
                            sourceURL: sourceURL,
                            path: path,
                            position: position
                        )
                    }
                }
            }
            return
        }

        // 渲染画面截不到时用 AVFoundation 兜底
        coverInFlight = true
        generateCoverViaAVFoundation(
            mediaURL: mediaURL,
            sourceURL: sourceURL,
            path: path,
            position: position
        )
    }

    private func coverPosition() -> Double {
        guard currentTime.isFinite, currentTime > 0 else { return 0 }
        if duration > 0 {
            return min(currentTime, max(0, duration - 0.2))
        }
        return currentTime
    }

    private func generateCoverViaAVFoundation(
        mediaURL: URL,
        sourceURL: URL,
        path: String,
        position: Double
    ) {
        var headers: [String: String] = [
            "User-Agent": "Mozilla/5.0 (iPad; CPU OS 17_7 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
            "Referer": mediaURL.absoluteString
        ]
        // 只对同域地址带 Basic 认证，避免网盘直链因多余 Authorization 头被拒
        if !httpUser.isEmpty && mediaURL.host == sourceURL.host {
            let token = Data("\(httpUser):\(httpPass)".utf8).base64EncodedString()
            headers["Authorization"] = "Basic \(token)"
        }

        let asset = AVURLAsset(url: mediaURL, options: ["AVURLAssetHTTPHeaderFieldsKey": headers])
        let generator = AVAssetImageGenerator(asset: asset)
        generator.appliesPreferredTrackTransform = true
        generator.maximumSize = CGSize(width: 320, height: 180)
        generator.requestedTimeToleranceBefore = CMTime(seconds: 0.5, preferredTimescale: 600)
        generator.requestedTimeToleranceAfter = CMTime(seconds: 0.5, preferredTimescale: 600)
        coverGenerator = generator
        let token = coverToken

        let time = CMTime(seconds: position, preferredTimescale: 600)
        generator.generateCGImagesAsynchronously(forTimes: [NSValue(time: time)]) { [weak self] _, image, _, result, error in
            guard let self else { return }
            guard result == .succeeded, let image else {
                let reason = error?.localizedDescription ?? "unknown"
                DispatchQueue.main.async {
                    guard self.coverToken == token else { return }
                    self.coverGenerator = nil
                    self.coverInFlight = false
                    self.avCoverRetryAfter = Date().timeIntervalSince1970 + 30
                    PlayerBridge.shared.log(message: "封面生成失败：\(reason)")
                }
                return
            }
            let jpeg = UIImage(cgImage: image).jpegData(compressionQuality: 0.85)
            let saved: Bool
            if let jpeg, (try? jpeg.write(to: URL(fileURLWithPath: path), options: .atomic)) != nil {
                saved = true
            } else {
                saved = false
            }
            DispatchQueue.main.async {
                guard self.coverToken == token else { return }
                self.coverGenerator = nil
                self.coverInFlight = false
                if saved {
                    self.avCoverRetryAfter = 0
                    self.coverPath = path
                    self.onProgress?(self.currentTime, self.duration, path)
                    PlayerBridge.shared.log(message: "封面已更新（AVFoundation）@\(Int(position))s")
                } else {
                    self.avCoverRetryAfter = Date().timeIntervalSince1970 + 30
                    PlayerBridge.shared.log(message: "封面写入失败")
                }
            }
        }
    }

    /// 截取 VLC 渲染视图（afterScreenUpdates: false 避免强制主线程等 GPU 同步提交）
    private func captureRenderedFrame() -> UIImage? {
        let bounds = videoView.bounds
        guard bounds.width > 1, bounds.height > 1 else { return nil }
        let capture = UIGraphicsImageRenderer(bounds: bounds).image { context in
            if !videoView.drawHierarchy(in: bounds, afterScreenUpdates: false) {
                videoView.layer.render(in: context.cgContext)
            }
        }
        guard capture.cgImage != nil else { return nil }
        return capture
    }

    private static func processAndSaveCover(_ capture: UIImage, to path: String) -> Bool {
        guard !isMostlyBlack(capture) else { return false }
        let maxWidth: CGFloat = 320
        let scale = min(1, maxWidth / capture.size.width)
        let target = CGSize(
            width: max(1, (capture.size.width * scale).rounded()),
            height: max(1, (capture.size.height * scale).rounded())
        )
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        let resized = UIGraphicsImageRenderer(size: target, format: format).image { _ in
            capture.draw(in: CGRect(origin: .zero, size: target))
        }
        guard let data = resized.jpegData(compressionQuality: 0.85) else { return false }
        return (try? data.write(to: URL(fileURLWithPath: path), options: .atomic)) != nil
    }

    /// 纯黑画面通常是图层没被截到，避免把黑图当封面保存
    private static func isMostlyBlack(_ image: UIImage) -> Bool {
        guard let cgImage = image.cgImage else { return true }
        let width = 8
        let height = 8
        var pixels = [UInt8](repeating: 0, count: width * height * 4)
        return pixels.withUnsafeMutableBytes { raw -> Bool in
            guard let base = raw.baseAddress else { return false }
            guard let context = CGContext(
                data: base,
                width: width,
                height: height,
                bitsPerComponent: 8,
                bytesPerRow: width * 4,
                space: CGColorSpaceCreateDeviceRGB(),
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
            ) else {
                return false
            }
            context.draw(cgImage, in: CGRect(x: 0, y: 0, width: width, height: height))
            let bytes = base.assumingMemoryBound(to: UInt8.self)
            var total = 0
            for index in stride(from: 0, to: width * height * 4, by: 4) {
                total += Int(bytes[index + 0]) + Int(bytes[index + 1]) + Int(bytes[index + 2])
            }
            let average = total / (width * height * 3)
            return average < 3
        }
    }

    /// 按原始播放地址生成稳定的封面缓存路径（重定向后的临时直链不能作为 key）
    private static func coverFilePath(for url: URL) -> String {
        let fm = FileManager.default
        let base = fm.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? fm.urls(for: .cachesDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("covers", isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        var hash: UInt64 = 14695981039346656037
        for byte in url.absoluteString.utf8 {
            hash ^= UInt64(byte)
            hash = hash &* 1099511628211
        }
        // v2：旧版本截到的封面可能是错误时间点/旧画面，换后缀强制重新生成
        return dir.appendingPathComponent(String(hash, radix: 16) + "-v2.jpg").path
    }

    // MARK: - VLCMediaPlayerDelegate

    func mediaPlayerStateChanged(_ aNotification: Notification) {
        DispatchQueue.main.async { [weak self] in
            self?.syncState()
        }
    }

    func mediaPlayerTimeChanged(_ aNotification: Notification) {
        DispatchQueue.main.async { [weak self] in
            self?.syncTime()
        }
    }
}
