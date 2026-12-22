import Foundation
@preconcurrency import AVFoundation
import CoreImage
import CoreGraphics
import CoreText
import ImageIO
import Metal
import VideoToolbox
import UniformTypeIdentifiers

let usage = """
Usage: compose_showcase [--scene 'PATH|START|DURATION|LABEL' ...] [--crossfade 0.35]
       [--audio TRACK.wav|mp3|m4a] [--fps 60] [--bitrate 5400000]
       [--output MASTER.mp4] [--gif PREVIEW.gif | --no-gif]
Defaults to the four V6 rooms. For a single unlabelled take use
       --input RAW.mp4 [--start 4.80] [--duration 33.20]
Relative paths are resolved from the working directory.
"""
struct Failure: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

struct Scene {
    let path: String
    let start, duration: Double
    let label: String

    static func parse(_ value: String) throws -> Scene {
        let fields = value.split(separator: "|", maxSplits: 3, omittingEmptySubsequences: false)
        guard fields.count == 4, !fields[0].isEmpty,
              let start = Double(fields[1]), let duration = Double(fields[2]),
              start.isFinite, start >= 0, duration.isFinite, duration > 0 else {
            throw Failure("Expected --scene 'PATH|START|DURATION|LABEL', got \(value)")
        }
        return Scene(path: String(fields[0]), start: start, duration: duration, label: String(fields[3]))
    }

    static func defaults() throws -> [Scene] {
        let dir = ProcessInfo.processInfo.environment["SHOWCASE_RAW_DIR"]
            ?? FileManager.default.homeDirectoryForCurrentUser
                .appendingPathComponent(".gemini/antigravity/brain/4230734e-f90c-4b33-b7dd-2e1ba8033f0a").path
        return try [
            "raw_v6_livingroom_night.mp4|3.50|13.70|场景 1/4 · 夜间客厅（97面实时空间）",
            "raw_v6_livingroom_night.mp4|29.70|5.10|场景 1/4 · 夜间客厅（97面实时空间）",
            "raw_v6_livingroom_day.mp4|3.15|4.80|场景 2/4 · 日间客厅（日间光照适配）",
            "raw_v6_bedroom_night.mp4|3.20|4.80|场景 3/4 · 圣诞卧室（57面紧凑房型）",
            "raw_v6_museum_night.mp4|3.15|4.80|场景 4/4 · 宏大展厅（71面大空间）"
        ].map { try parse(dir + "/" + $0) }
    }
}

struct Options {
    var scenes = [Scene]()
    var crossfade = 0.35
    let duration: Double
    var audio = "tools/showcase/showcase_audio.wav"
    var output = "docs/showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4"
    var gif = "docs/showcase/demo_preview.gif"
    var preview = true
    var fps = 60, bitrate = 5_400_000

    init() throws {
        var input: String?, start: Double?, trim: Double?
        var args = CommandLine.arguments.dropFirst().makeIterator()
        while let flag = args.next() {
            if flag == "-h" || flag == "--help" { print(usage); exit(0) }
            if flag == "--no-gif" { preview = false; continue }
            guard let value = args.next(), !value.isEmpty else { throw Failure("Missing value for \(flag)") }
            switch flag {
            case "--scene": scenes.append(try Scene.parse(value))
            case "--crossfade": crossfade = Double(value) ?? .nan
            case "--input": input = value
            case "--audio": audio = value
            case "--output": output = value
            case "--gif": gif = value
            case "--start": start = Double(value) ?? .nan
            case "--duration": trim = Double(value) ?? .nan
            case "--fps": fps = Int(value) ?? 0
            case "--bitrate": bitrate = Int(value) ?? 0
            default: throw Failure("Unknown option \(flag)\n\(usage)")
            }
        }
        if let input {
            guard scenes.isEmpty else { throw Failure("Choose --input or --scene") }
            scenes = [Scene(path: input, start: start ?? 4.80, duration: trim ?? 33.20, label: "")]
        } else {
            guard start == nil, trim == nil else { throw Failure("--start and --duration require --input") }
            if scenes.isEmpty { scenes = try Scene.defaults() }
        }
        duration = scenes.reduce(0) { $0 + $1.duration }
        guard scenes.allSatisfy({ $0.start >= 0 && $0.duration > 0 && ($0.start + $0.duration).isFinite }),
              duration.isFinite, crossfade.isFinite, crossfade >= 0,
              (1...240).contains(fps), bitrate > 0 else { throw Failure(usage) }
        func canonical(_ path: String) -> URL {
            URL(fileURLWithPath: path).standardizedFileURL.resolvingSymlinksInPath()
        }
        let inputs = Set((scenes.map(\.path) + [audio]).map(canonical))
        let outputs = (preview ? [output, gif] : [output]).map(canonical)
        guard inputs.isDisjoint(with: outputs), Set(outputs).count == outputs.count else {
            throw Failure("Use distinct input and output paths")
        }
    }
}

let canvas = CGRect(x: 0, y: 0, width: 1920, height: 1080)
let rgb = CGColorSpace(name: CGColorSpace.sRGB)!
func seconds(_ t: Double) -> CMTime { CMTime(seconds: t, preferredTimescale: 44_100_000) }

func temporaryURL(_ ext: String) -> URL {
    FileManager.default.temporaryDirectory.appendingPathComponent("showcase-\(UUID().uuidString).\(ext)")
}

// POSIX rename replaces the old file atomically. Stage on the destination
// volume first if the output lives on a different disk from the temp folder.
func publish(_ source: URL, to path: String) throws {
    let destination = URL(fileURLWithPath: path)
    let directory = destination.deletingLastPathComponent()
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    if rename(source.path, destination.path) == 0 { return }
    guard errno == EXDEV else { throw POSIXError(POSIXErrorCode(rawValue: errno) ?? .EIO) }
    let staging = directory.appendingPathComponent(".showcase-\(UUID().uuidString)")
    defer { try? FileManager.default.removeItem(at: staging) }
    try FileManager.default.copyItem(at: source, to: staging)
    guard rename(staging.path, destination.path) == 0 else {
        throw POSIXError(POSIXErrorCode(rawValue: errno) ?? .EIO)
    }
}

// Load track metadata up front, but only decode the scenes visible at this instant.
final class Segment {
    let scene: Scene
    let asset: AVURLAsset
    let track: AVAssetTrack
    let transform: CGAffineTransform
    let range: CMTimeRange
    let start, end: Double
    let badge: CIImage?
    var before = 0.0, after = 0.0
    var frames: LiveFrames?
    var layout: Layout?

    init(_ scene: Scene, at time: Double) async throws {
        self.scene = scene
        start = time
        end = time + scene.duration
        asset = AVURLAsset(url: URL(fileURLWithPath: scene.path),
                           options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let video = try await asset.loadTracks(withMediaType: .video).first else {
            throw Failure("No video in \(scene.path)")
        }
        track = video
        range = try await video.load(.timeRange)
        guard scene.start >= range.start.seconds,
              scene.start + scene.duration <= range.end.seconds + 0.0001 else {
            throw Failure("Trim outside video range \(range.start.seconds)...\(range.end.seconds) in \(scene.path)")
        }
        transform = try await video.load(.preferredTransform)
        badge = scene.label.isEmpty ? nil : try roomBadge(scene.label)
    }

    func picture(at time: Double) throws -> CIImage {
        if frames == nil { frames = try LiveFrames(self) }
        let source = try frames!.nearest(to: scene.start + (time - start))
        if layout == nil { layout = try Layout(source.extent.size) }
        let raw = layout!.composeRaw(source)
        return badge?.composited(over: raw) ?? raw
    }
}

struct Timeline {
    var segments = [Segment]()
    var index = 0

    init(_ options: Options) async throws {
        for scene in options.scenes {
            let segment = try await Segment(scene, at: segments.last?.end ?? 0)
            if let previous = segments.last {
                // Limit each side independently to available footage. Even very short
                // custom scenes can never participate in two dissolves at once.
                let half = min(options.crossfade, previous.scene.duration, scene.duration) / 2
                segment.before = min(half, scene.start - max(0, segment.range.start.seconds))
                let tail = previous.range.end.seconds - (previous.scene.start + previous.scene.duration)
                previous.after = min(half, max(0, tail))
            }
            segments.append(segment)
        }
    }

    mutating func picture(at time: Double) throws -> CIImage {
        while index + 1 < segments.count && time >= segments[index].end + segments[index].after {
            segments[index].frames = nil
            segments[index].layout = nil
            index += 1
        }
        let current = segments[index]
        let image = try current.picture(at: time)
        guard index + 1 < segments.count else { return image }
        let next = segments[index + 1]
        let begin = next.start - next.before
        guard time >= begin else { return image }
        let progress = (time - begin) / (next.before + current.after)
        return image.applyingFilter("CIDissolveTransition", parameters: [
            kCIInputTargetImageKey: try next.picture(at: time), kCIInputTimeKey: smooth(progress)
        ]).cropped(to: canvas)
    }
}

final class LiveFrames {
    let reader: AVAssetReader
    let output: AVAssetReaderTrackOutput
    let transform: CGAffineTransform
    var current: CMSampleBuffer?
    var next: CMSampleBuffer?

    init(_ segment: Segment) throws {
        transform = segment.transform
        let asset = segment.asset, track = segment.track
        reader = try AVAssetReader(asset: asset)
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        ])
        output.alwaysCopiesSampleData = false
        reader.add(output)
        let scene = segment.scene
        let first = max(segment.range.start, seconds(max(0, scene.start - segment.before)))
        let last = min(segment.range.end, seconds(scene.start + scene.duration + segment.after))
        reader.timeRange = CMTimeRange(start: first, end: last)
        guard reader.startReading() else { throw reader.error ?? Failure("Cannot start video reader") }
        next = output.copyNextSampleBuffer()
    }

    deinit { reader.cancelReading() }

    func nearest(to time: Double) throws -> CIImage {
        // Only advance at the midpoint between actual presentation timestamps.
        while let candidate = next {
            if let prior = current,
               time < (prior.presentationTimeStamp.seconds + candidate.presentationTimeStamp.seconds) / 2 {
                break
            }
            current = candidate
            next = output.copyNextSampleBuffer()
        }
        if let error = reader.error { throw error }
        guard let sample = current, abs(sample.presentationTimeStamp.seconds - time) <= 2.0,
              let pixels = sample.imageBuffer else { throw Failure("No live frame within 2.0 s of \(time)") }
        let image = CIImage(cvPixelBuffer: pixels).transformed(by: transform)
        return image.transformed(by: CGAffineTransform(translationX: -image.extent.minX, y: -image.extent.minY))
    }
}

func bitmap(_ width: Int, _ height: Int) throws -> CGContext {
    guard let context = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8,
                                  bytesPerRow: 0, space: rgb,
                                  bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else {
        throw Failure("Cannot allocate \(width)×\(height) bitmap")
    }
    return context
}

func roomBadge(_ label: String) throws -> CIImage {
    func color(_ r: CGFloat, _ g: CGFloat, _ b: CGFloat, _ alpha: CGFloat = 1) -> CGColor {
        CGColor(red: r / 255, green: g / 255, blue: b / 255, alpha: alpha)
    }
    func line(at size: CGFloat) -> CTLine {
        let name = "PingFangSC-Semibold"
        let preferred = CTFontCreateWithName(name as CFString, size, nil)
        let font = CTFontCopyPostScriptName(preferred) as String == name
            ? preferred : (CTFontCreateUIFontForLanguage(.system, size, nil) ?? preferred)
        let foreground = NSAttributedString.Key(kCTForegroundColorAttributeName as String)
        let text = NSMutableAttributedString(string: label, attributes: [
            NSAttributedString.Key(kCTFontAttributeName as String): font,
            foreground: color(248, 250, 246)
        ])
        if let dot = label.firstIndex(of: "·") {
            let prefix = label[..<dot].trimmingCharacters(in: .whitespaces)
            text.addAttribute(foreground, value: color(244, 206, 120),
                              range: NSRange(location: 0, length: prefix.utf16.count))
        }
        return CTLineCreateWithAttributedString(text)
    }

    let padding: CGFloat = 18, dotWidth: CGFloat = 8, gap: CGFloat = 10
    let inset = 2 * padding + dotWidth + gap
    let available = 372 - inset
    var text = line(at: 16.5)
    if CTLineGetTypographicBounds(text, nil, nil, nil) > available {
        text = line(at: 15)
    }
    var ascent: CGFloat = 0, descent: CGFloat = 0
    let measured = CTLineGetTypographicBounds(text, &ascent, &descent, nil)
    let width = ceil(min(measured, available) + inset)
    // Leave room for the shadow. Both the bitmap and CI use a bottom-left origin.
    let c = try bitmap(Int(width) + 24, 70)
    let rect = CGRect(x: 12, y: 12, width: width, height: 46)
    let pill = CGPath(roundedRect: rect, cornerWidth: 23, cornerHeight: 23, transform: nil)
    c.saveGState()
    c.setShadow(offset: CGSize(width: 0, height: -2), blur: 7, color: CGColor(gray: 0, alpha: 0.36))
    c.setFillColor(color(10, 32, 24, 0.86))
    c.addPath(pill)
    c.fillPath()
    c.restoreGState()
    c.setStrokeColor(color(242, 203, 116, 0.62))
    c.setLineWidth(1.25)
    c.addPath(pill)
    c.strokePath()

    let gold = color(250, 214, 118, 0.96)
    c.saveGState()
    c.setShadow(offset: .zero, blur: 6, color: gold)
    c.setFillColor(gold)
    c.fillEllipse(in: CGRect(x: rect.minX + padding, y: rect.midY - dotWidth / 2,
                             width: dotWidth, height: dotWidth))
    c.restoreGState()
    c.translateBy(x: rect.minX + padding + dotWidth + gap, y: rect.midY - (ascent - descent) / 2)
    // Extra-long custom labels still fit the wing without flipping the baseline.
    if measured > available { c.scaleBy(x: available / measured, y: 1) }
    c.textMatrix = .identity
    c.textPosition = .zero
    CTLineDraw(text, c)
    guard let image = c.makeImage() else { throw Failure("Cannot cache room badge") }
    return CIImage(cgImage: image).transformed(by: CGAffineTransform(
        translationX: 1888 - rect.maxX, y: 1048 - rect.maxY))
}

func wingAccent(_ viewport: CGRect) throws -> CIImage {
    let c = try bitmap(1920, 1080)
    let gradient = CGGradient(colorSpace: rgb, colorComponents: [
        0.012, 0.022, 0.042, 0,  0.012, 0.022, 0.042, 0.14,  0.012, 0.022, 0.042, 0.52
    ], locations: [0, 0.55, 1], count: 3)!
    c.saveGState()
    c.translateBy(x: 960, y: 540)
    c.scaleBy(x: 1, y: 1.45)
    c.drawRadialGradient(gradient, startCenter: .zero, startRadius: 490,
                         endCenter: .zero, endRadius: 1020, options: [.drawsAfterEndLocation])
    c.restoreGState()
    let frame = viewport.integral
    c.saveGState()
    c.setShadow(offset: .zero, blur: 38, color: CGColor(gray: 0, alpha: 0.64))
    c.setFillColor(gray: 0, alpha: 1)
    c.fill(frame.insetBy(dx: 0, dy: -96))
    c.restoreGState()
    c.clear(frame)
    c.setFillColor(red: 1, green: 225.0 / 255, blue: 158.0 / 255, alpha: 0.28)
    for x in [frame.minX - 1, frame.maxX] {
        c.fill(CGRect(x: x, y: 0, width: 1, height: 1080))
    }
    guard let image = c.makeImage() else { throw Failure("Cannot cache viewport accent") }
    return CIImage(cgImage: image)
}

func smooth(_ value: Double) -> Double {
    let x = min(1, max(0, value))
    return x * x * (3 - 2 * x)
}

struct Layout {
    let fill, fit: CGAffineTransform
    let viewport: CGRect
    let accent: CIImage
    static let charcoal = CIImage(color: CIColor(red: 6.0/255, green: 9.0/255, blue: 13.0/255)).cropped(to: canvas)

    init(_ size: CGSize) throws {
        func centered(_ scale: CGFloat) -> CGAffineTransform {
            CGAffineTransform(a: scale, b: 0, c: 0, d: scale,
                              tx: (1920 - size.width * scale) / 2, ty: (1080 - size.height * scale) / 2)
        }
        let vertical = 1080 / size.height
        fill = centered(max(1920 / size.width, vertical))
        fit = centered(vertical)
        viewport = CGRect(x: fit.tx, y: 0, width: size.width * vertical, height: 1080)
        accent = try wingAccent(viewport)
    }

    func composeRaw(_ source: CIImage) -> CIImage {
        let wings = source.transformed(by: fill).clampedToExtent()
            .applyingFilter("CIGaussianBlur", parameters: [kCIInputRadiusKey: 38.0])
            .applyingFilter("CIColorControls", parameters: [
                kCIInputBrightnessKey: -0.17, kCIInputSaturationKey: 0.88, kCIInputContrastKey: 0.94
            ]).cropped(to: canvas)
        let live = source.clampedToExtent().transformed(by: fit)
            .applyingFilter("CISharpenLuminance", parameters: [kCIInputSharpnessKey: 0.15])
            .cropped(to: viewport)
        return live.composited(over: accent.composited(over: wings)).cropped(to: canvas)
    }

    static func fade(_ result: CIImage, time: Double, duration: Double) -> CIImage {
        let visibility = smooth(time / 0.45) * smooth((duration - time) / 0.70)
        if visibility >= 1 { return result }
        return result.applyingFilter("CIDissolveTransition", parameters: [
            kCIInputTargetImageKey: charcoal, kCIInputTimeKey: 1 - visibility
        ]).cropped(to: canvas)
    }
}

func resize(_ image: CGImage, _ width: Int, _ height: Int) throws -> CGImage {
    let c = try bitmap(width, height)
    c.interpolationQuality = .high
    c.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
    guard let result = c.makeImage() else { throw Failure("Preview scaling failed") }
    return result
}

func writePreview(_ images: [CGImage], to path: String) throws {
    // Keep the original 3× playback speed when reducing the frame count.
    let skip = images.count >= 99 ? 2 : 1
    for (width, height, step) in [(640, 360, 1), (640, 360, skip), (512, 288, 1), (480, 270, 1), (426, 240, 1),
                                  (426, 240, skip), (352, 198, skip), (288, 162, skip)] {
        let url = temporaryURL("gif")
        defer { try? FileManager.default.removeItem(at: url) }
        let count = (images.count + step - 1) / step
        guard let dst = CGImageDestinationCreateWithURL(url as CFURL, UTType.gif.identifier as CFString,
                                                        count, nil) else { throw Failure("Cannot open GIF encoder") }
        CGImageDestinationSetProperties(dst, [
            kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFLoopCount: 0]
        ] as CFDictionary)
        for i in stride(from: 0, to: images.count, by: step) {
            try autoreleasepool {
                let image = width == 640 ? images[i] : try resize(images[i], width, height)
                let delay = Double(min(step, images.count - i)) / 10
                CGImageDestinationAddImage(dst, image, [
                    kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFDelayTime: delay]
                ] as CFDictionary)
            }
        }
        guard CGImageDestinationFinalize(dst),
              let bytes = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize, bytes > 0 else {
            throw Failure("GIF encoding failed")
        }
        if bytes < 5_900_000 {
            try publish(url, to: path)
            print("GIF  \(count) frames  \(width)×\(height)  \(bytes) bytes  \(path)")
            return
        }
    }
    throw Failure("Could not fit the preview under 5,900,000 bytes")
}

// The serial callback owns the audio reader. The render thread reads the
// completion result only after the semaphore has been signalled.
final class AudioPump: @unchecked Sendable {
    let reader: AVAssetReader
    let output: AVAssetReaderTrackOutput
    let input = AVAssetWriterInput(mediaType: .audio, outputSettings: [
        AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44100, AVNumberOfChannelsKey: 2,
        AVEncoderBitRateKey: 192000, AVEncoderBitRateStrategyKey: AVAudioBitRateStrategy_Constant
    ])
    let done = DispatchSemaphore(value: 0)
    var failure: Error?
    var frames = 0
    let expected: Int

    init(_ options: Options) async throws {
        let asset = AVURLAsset(url: URL(fileURLWithPath: options.audio),
                               options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let track = try await asset.loadTracks(withMediaType: .audio).first else {
            throw Failure("No audio in \(options.audio)")
        }
        expected = Int((options.duration * 44100).rounded())
        reader = try AVAssetReader(asset: asset)
        reader.timeRange = CMTimeRange(start: .zero, duration: seconds(options.duration))
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 44100, AVNumberOfChannelsKey: 2,
            AVLinearPCMBitDepthKey: 16, AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false, AVLinearPCMIsNonInterleaved: false
        ])
        guard reader.canAdd(output) else { throw Failure("Cannot decode stereo PCM") }
        reader.add(output)
    }

    func start() throws {
        guard reader.startReading() else { throw reader.error ?? Failure("Cannot start audio reader") }
        input.requestMediaDataWhenReady(on: DispatchQueue(label: "christmas.showcase.aac")) { [self] in
            while input.isReadyForMoreMediaData {
                if let sample = output.copyNextSampleBuffer() {
                    if input.append(sample) {
                        frames += sample.numSamples
                        continue
                    }
                    failure = Failure("AAC encoder rejected PCM at \(sample.presentationTimeStamp.seconds)s")
                } else if reader.status != .completed || frames < expected - 1 {
                    failure = reader.error ?? Failure("Incomplete soundtrack (\(frames) of \(expected) frames)")
                }
                input.markAsFinished()
                done.signal()
                return
            }
        }
    }

    func wait() throws {
        guard done.wait(timeout: .now() + 30) == .success else { throw Failure("AAC encoder stalled") }
        if let failure { throw failure }
    }
}

func compose(_ options: Options) async throws {
    var timeline = try await Timeline(options)
    let audio = try await AudioPump(options)
    guard let metal = MTLCreateSystemDefaultDevice() else { throw Failure("No Metal device available") }
    let context = CIContext(mtlDevice: metal, options: [
        .workingColorSpace: rgb, .outputColorSpace: rgb, .cacheIntermediates: false
    ])
    let url = temporaryURL("mp4")
    defer { try? FileManager.default.removeItem(at: url) }
    let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
    defer { if writer.status == .writing { writer.cancelWriting() } }
    writer.movieTimeScale = 44100
    writer.shouldOptimizeForNetworkUse = true
    let settings: [String: Any] = [
        AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: 1920, AVVideoHeightKey: 1080,
        AVVideoEncoderSpecificationKey: [
            kVTVideoEncoderSpecification_EnableHardwareAcceleratedVideoEncoder as String: true
        ],
        AVVideoColorPropertiesKey: [
            AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
            AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
            AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2
        ],
        AVVideoCompressionPropertiesKey: [
            AVVideoAverageBitRateKey: options.bitrate, AVVideoExpectedSourceFrameRateKey: options.fps,
            AVVideoMaxKeyFrameIntervalKey: options.fps * 2, AVVideoAllowFrameReorderingKey: false,
            AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel
        ]
    ]
    let video = AVAssetWriterInput(mediaType: .video, outputSettings: settings)
    video.mediaTimeScale = Int32(options.fps * 1000)
    let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: video, sourcePixelBufferAttributes: [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA,
        kCVPixelBufferWidthKey as String: 1920, kCVPixelBufferHeightKey as String: 1080,
        kCVPixelBufferMetalCompatibilityKey as String: true,
        kCVPixelBufferIOSurfacePropertiesKey as String: [:] as [String: Any]
    ])
    for input in [video, audio.input] {
        guard writer.canAdd(input) else { throw Failure("Unsupported \(input.mediaType.rawValue) settings") }
        writer.add(input)
    }
    guard writer.startWriting() else { throw writer.error ?? Failure("Cannot start MP4 writer") }
    writer.startSession(atSourceTime: .zero)
    guard let pool = adaptor.pixelBufferPool else { throw Failure("Missing encoder pixel buffer pool") }
    try audio.start()
    let count = Int(CMTimeConvertScale(seconds(options.duration), timescale: Int32(options.fps), method: .roundTowardPositiveInfinity).value)
    var preview = [CGImage]()
    for index in 0..<count {
        try autoreleasepool {
            let deadline = ProcessInfo.processInfo.systemUptime + 30
            while !video.isReadyForMoreMediaData {
                guard writer.status == .writing, ProcessInfo.processInfo.systemUptime < deadline else {
                    throw writer.error ?? Failure("Video encoder stalled at frame \(index)")
                }
                Thread.sleep(forTimeInterval: 0.002)
            }
            let pts = CMTime(value: Int64(index), timescale: Int32(options.fps))
            let frame = try timeline.picture(at: pts.seconds)
            let picture = Layout.fade(frame, time: pts.seconds, duration: options.duration)
            var buffer: CVPixelBuffer?
            guard CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer) == kCVReturnSuccess,
                  let buffer else { throw Failure("Cannot allocate frame \(index)") }
            context.render(picture, to: buffer, bounds: canvas, colorSpace: rgb)
            if options.preview && index * 10 >= preview.count * 3 * options.fps {
                let rendered = CIImage(cvPixelBuffer: buffer, options: [.colorSpace: rgb])
                guard let image = context.createCGImage(rendered, from: canvas) else {
                    throw Failure("Cannot capture preview frame \(index)")
                }
                preview.append(try resize(image, 640, 360))
            }
            guard adaptor.append(buffer, withPresentationTime: pts) else {
                throw writer.error ?? Failure("H.264 encoder rejected frame \(index)")
            }
        }
        if index % (options.fps * 5) == 0 { print("Rendering  \(index)/\(count)"); fflush(stdout) }
    }
    video.markAsFinished()
    try audio.wait()
    writer.endSession(atSourceTime: seconds(options.duration))
    await writer.finishWriting()
    guard writer.status == .completed else { throw writer.error ?? Failure("MP4 finalization failed") }
    try publish(url, to: options.output)
    print("MP4  \(count) frames  \(options.output)")
    if options.preview { try writePreview(preview, to: options.gif) }
}

do {
    try await compose(Options())
} catch {
    FileHandle.standardError.write(Data("Composition failed: \(error.localizedDescription)\n".utf8))
    exit(1)
}
