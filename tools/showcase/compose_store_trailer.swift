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
Usage: compose_store_trailer [options]
Render the 39.50 s V7 full-bleed 16:9 dual-hand PICO Store trailer. Relative paths use the working directory.
  --raw-dir DIR       V6 recordings (SHOWCASE_RAW_DIR or the V6 capture folder)
  --interaction PATH  1920×1080 ChristmasGenesisLab_Interaction_Demo.mp4
  --hand-dir DIR      64 PNGs (left_00..31 + right_00..31) and metadata.json
  --no-hand           Omit both hands, contact glows and bursts
  --icon PATH         Spatial launcher PNG (mipmap-xxxhdpi)
  --audio PATH        39.50 s soundtrack (build folder's store_trailer_audio.wav)
  --output PATH       Master (docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4)
  --gif PATH          Preview (docs/showcase/store_trailer_preview.gif)
  --no-gif            Skip the preview
  --fps 30|60         Output frame rate (60)
  --bitrate BPS       Average H.264 bitrate (5100000)
  -h, --help          Show this help
"""

struct Failure: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

let canvas = CGRect(x: 0, y: 0, width: 1920, height: 1080)
let rgb = CGColorSpace(name: CGColorSpace.sRGB)!
let files = FileManager.default

struct Scene {
    let path: String
    let at, start, duration, crossfade: Double
    let panKeys: [(Double, Double)]
    let interaction, finale: Bool

    init(_ path: String, _ at: Double, _ start: Double, _ duration: Double, _ crossfade: Double,
         panKeys: [(Double, Double)], interaction: Bool = false, finale: Bool = false) {
        self.path = path
        self.at = at
        self.start = start
        self.duration = duration
        self.crossfade = crossfade
        self.panKeys = panKeys
        self.interaction = interaction
        self.finale = finale
    }

    // Hold the endpoint compositions throughout the extra dissolve handles.
    func cropYNorm(_ localTime: Double) -> Double {
        guard let i = panKeys.firstIndex(where: { $0.0 > localTime }) else { return panKeys.last!.1 }
        guard i > 0 else { return panKeys[0].1 }
        let (t0, y0) = panKeys[i - 1], (t1, y1) = panKeys[i]
        return y0 + (y1 - y0) * smooth((localTime - t0) / (t1 - t0))
    }
}

struct Options {
    let duration = 39.50
    var rawDir = ProcessInfo.processInfo.environment["SHOWCASE_RAW_DIR"]
        ?? files.homeDirectoryForCurrentUser
            .appendingPathComponent(".gemini/antigravity/brain/4230734e-f90c-4b33-b7dd-2e1ba8033f0a").path
    var interaction = "docs/showcase/ChristmasGenesisLab_Interaction_Demo.mp4"
    var icon = "app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png"
    var handDir = "tools/showcase/virtual_hand_poses"
    var audio = files.temporaryDirectory.appendingPathComponent("christmas_store_trailer_build/store_trailer_audio.wav").path
    var output = "docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4"
    var gif = "docs/showcase/store_trailer_preview.gif"
    var preview = true, hand = true
    var fps = 60, bitrate = 5_100_000

    var scenes: [Scene] {
        let night = rawDir + "/raw_v6_livingroom_night.mp4"
        // Path, trailer cut, source in, duration, dissolve length. Cuts never shorten the edit.
        return [
            Scene(night, 0.00, 1.20, 4.00, 0.00,
                  panKeys: [(0.00, 0.33), (2.50, 0.36), (4.00, 0.42)]),
            Scene(night, 4.00, 5.20, 2.80, 0.00,
                  panKeys: [(0.00, 0.42), (2.80, 0.42)]),
            Scene(night, 6.80, 12.80, 4.00, 0.30,
                  panKeys: [(0.00, 0.41), (1.10, 0.40), (2.30, 0.32), (3.10, 0.31), (4.00, 0.28)]),
            Scene(interaction, 10.80, 0.55, 5.90, 0.30,
                  panKeys: [(0.00, 0.29), (3.00, 0.29), (4.20, 0.27), (5.90, 0.30)], interaction: true),
            Scene(interaction, 16.70, 7.35, 3.70, 0.30,
                  panKeys: [(0.00, 0.32), (0.45, 0.30), (0.95, 0.14), (1.90, 0.14),
                            (2.30, 0.11), (2.95, 0.24), (3.45, 0.32), (3.70, 0.32)], interaction: true),
            Scene(interaction, 20.40, 11.85, 3.70, 0.30,
                  panKeys: [(0.00, 0.32), (0.40, 0.30), (0.90, 0.14), (1.65, 0.14),
                            (2.05, 0.08), (2.85, 0.24), (3.40, 0.30), (3.70, 0.29)], interaction: true),
            Scene(interaction, 24.10, 17.55, 5.40, 0.30,
                  panKeys: [(0.00, 0.29), (2.50, 0.28), (5.40, 0.27)], interaction: true),
            Scene(rawDir + "/raw_v6_livingroom_day.mp4", 29.50, 5.65, 2.15, 0.35,
                  panKeys: [(0.00, 0.25), (2.15, 0.19)]),
            Scene(rawDir + "/raw_v6_bedroom_night.mp4", 31.65, 5.45, 2.15, 0.35,
                  panKeys: [(0.00, 0.26), (2.15, 0.28)]),
            Scene(rawDir + "/raw_v6_museum_night.mp4", 33.80, 5.60, 2.20, 0.35,
                  panKeys: [(0.00, 0.22), (1.15, 0.10), (2.20, 0.10)]),
            Scene(night, 36.00, 31.40, 3.50, 0.45,
                  panKeys: [(0.00, 0.22), (3.50, 0.20)], finale: true)
        ]
    }

    init() throws {
        var args = CommandLine.arguments.dropFirst().makeIterator()
        while let flag = args.next() {
            if flag == "-h" || flag == "--help" { print(usage); exit(0) }
            if flag == "--no-gif" { preview = false; continue }
            if flag == "--no-hand" { hand = false; continue }
            guard let value = args.next(), !value.isEmpty, !value.hasPrefix("--") else {
                throw Failure("Missing value for \(flag)")
            }
            switch flag {
            case "--raw-dir": rawDir = value
            case "--interaction": interaction = value
            case "--icon": icon = value
            case "--hand-dir": handDir = value
            case "--audio": audio = value
            case "--output": output = value
            case "--gif": gif = value
            case "--fps": fps = Int(value) ?? 0
            case "--bitrate": bitrate = Int(value) ?? 0
            default: throw Failure("Unknown option \(flag)\n\(usage)")
            }
        }
        guard [30, 60].contains(fps), bitrate > 0 else {
            throw Failure("Use --fps 30 or 60 and a positive integer --bitrate")
        }
        func canonical(_ path: String) -> URL {
            URL(fileURLWithPath: path).standardizedFileURL.resolvingSymlinksInPath()
        }
        var inputs = scenes.map(\.path) + [audio, icon]
        if hand {
            var directory: ObjCBool = false
            guard files.fileExists(atPath: handDir, isDirectory: &directory), directory.boolValue else {
                throw Failure("Missing hand directory \(handDir). Supply --hand-dir PATH or use --no-hand.")
            }
            inputs.append(handDir + "/metadata.json")
            for side in HandSide.allCases {
                inputs += (0..<32).map { handDir + "/" + side.file($0) }
            }
        }
        let outputs = (preview ? [output, gif] : [output]).map(canonical)
        guard Set(inputs.map(canonical)).isDisjoint(with: outputs), Set(outputs).count == outputs.count else {
            throw Failure("Use distinct input and output paths")
        }
        for path in inputs where !files.isReadableFile(atPath: path) { throw Failure("Cannot read \(path)") }
    }
}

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
        let last = min(segment.range.end, seconds(segment.decodeEnd))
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

func smooth(_ value: Double) -> Double {
    let x = min(1, max(0, value))
    return x * x * (3 - 2 * x)
}

// Decode only the active take and (during a dissolve) its neighbour.
final class Segment {
    let scene: Scene
    let asset: AVURLAsset
    let track: AVAssetTrack
    let transform: CGAffineTransform
    let range: CMTimeRange
    let activeSquare: CGRect
    var before = 0.0, after = 0.0
    var decodeEnd: Double
    var frames: LiveFrames?

    init(_ scene: Scene) async throws {
        self.scene = scene
        decodeEnd = scene.start + scene.duration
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
        let size = try await video.load(.naturalSize)
        let oriented = CGRect(origin: .zero, size: size).applying(transform).size
        if scene.interaction {
            guard oriented == canvas.size else { throw Failure("Expected 1920×1080 demo, got \(oriented)") }
            activeSquare = CGRect(x: 420, y: 0, width: 1080, height: 1080)
        } else {
            activeSquare = CGRect(origin: .zero, size: oriented)
        }
        guard activeSquare.width > 0, activeSquare.width * 9 / 16 <= activeSquare.height else {
            throw Failure("Cannot frame a full-width 16:9 crop in \(scene.path)")
        }
    }

    func framing(at time: Double) -> (cropYNorm: Double, windowHeightNorm: Double) {
        let windowHeightNorm = activeSquare.width * 9.0 / 16.0 / activeSquare.height
        let maxTop = max(0.0, 1.0 - windowHeightNorm)
        let yTop = min(maxTop, max(0.0, scene.cropYNorm(time - scene.at)))
        return (yTop, windowHeightNorm)
    }

    func picture(at time: Double, layout: Layout) throws -> CIImage {
        if frames == nil { frames = try LiveFrames(self) }
        let source = try frames!.nearest(to: scene.start + (time - scene.at))
        guard source.extent == (scene.interaction ? canvas : activeSquare) else {
            throw Failure("Unexpected decoded frame size \(source.extent.size) in \(scene.path)")
        }
        let (yTop, windowHeightNorm) = framing(at: time)
        let ciY = activeSquare.minY + (1.0 - yTop - windowHeightNorm) * activeSquare.height
        let cropRect = CGRect(x: activeSquare.minX, y: ciY, width: activeSquare.width,
                              height: activeSquare.width * 9.0 / 16.0)
        // Clamp before resampling so no Lanczos tap can reach the demo's chapter graphics.
        let clean = source.cropped(to: activeSquare).clampedToExtent()
        let live = clean.transformed(by: CGAffineTransform(translationX: -cropRect.minX, y: -cropRect.minY))
            .applyingFilter("CILanczosScaleTransform", parameters: [
                kCIInputScaleKey: 1920.0 / cropRect.width, kCIInputAspectRatioKey: 1.0
            ]).cropped(to: canvas).clampedToExtent()
        if scene.finale { return layout.finale(live) }
        return live.applyingFilter("CISharpenLuminance", parameters: [
            kCIInputSharpnessKey: scene.interaction ? 0.32 : 0.26, kCIInputRadiusKey: 1.4
        ]).cropped(to: canvas)
    }
}

struct Timeline {
    var segments = [Segment]()
    var index = 0
    let layout: Layout

    init(_ options: Options) async throws {
        layout = try Layout()
        for scene in options.scenes {
            let segment = try await Segment(scene)
            if let previous = segments.last {
                // Centre each dissolve on the cut, using handles outside the specified trims.
                let half = scene.crossfade / 2
                segment.before = min(half, scene.start - segment.range.start.seconds)
                let tail = previous.range.end.seconds - previous.scene.start - previous.scene.duration
                previous.after = min(half, max(0, tail))
                previous.decodeEnd += previous.after
            }
            segments.append(segment)
        }
        // Acts 1 and 2A are a single take. Keep the sample on either side of
        // 5.20 s available to the same nearest-PTS lookup, even for VFR input.
        segments[0].decodeEnd = segments[1].decodeEnd
    }

    // Picture and overlay use the same dissolve interval, including shortened handles.
    private func transition(at time: Double) -> (index: Int, mix: Double) {
        for i in 0..<(segments.count - 1) {
            let next = segments[i + 1]
            let end = next.scene.at + segments[i].after
            if time >= end { continue }
            let begin = next.scene.at - next.before
            return (i, time <= begin ? 0 : smooth((time - begin) / (end - begin)))
        }
        return (segments.count - 1, 0)
    }

    func framing(at time: Double) -> (cropYNorm: Double, windowHeightNorm: Double) {
        let (i, mix) = transition(at: time)
        let a = segments[i].framing(at: time)
        guard mix > 0 else { return a }
        let b = segments[i + 1].framing(at: time)
        return (a.cropYNorm + (b.cropYNorm - a.cropYNorm) * mix,
                a.windowHeightNorm + (b.windowHeightNorm - a.windowHeightNorm) * mix)
    }

    mutating func picture(at time: Double) throws -> CIImage {
        let (i, mix) = transition(at: time)
        while index < i {
            if index == 0 { segments[1].frames = segments[0].frames }
            segments[index].frames = nil
            index += 1
        }
        let image = try segments[i].picture(at: time, layout: layout)
        guard mix > 0 else { return image }
        return image.applyingFilter("CIDissolveTransition", parameters: [
            kCIInputTargetImageKey: try segments[i + 1].picture(at: time, layout: layout), kCIInputTimeKey: mix
        ]).cropped(to: canvas)
    }
}

// MARK: - Cached artwork in bottom-left canvas coordinates

func color(_ hex: Int, _ alpha: Double = 1) -> CGColor {
    CGColor(red: Double(hex >> 16) / 255, green: Double((hex >> 8) & 255) / 255,
            blue: Double(hex & 255) / 255, alpha: alpha)
}
let gold = color(0xF4CE78), ivory = color(0xFFF9EB), champagne = color(0xF6DFB0)
let brand = "创世实验台 · 圣诞奇境"
let bold = "PingFangSC-Semibold", medium = "PingFangSC-Medium", latin = "AvenirNext-DemiBold"

func loadPNG(_ path: String) throws -> CGImage {
    guard let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
          let image = CGImageSourceCreateImageAtIndex(src, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary)
    else { throw Failure("Cannot decode PNG \(path)") }
    return image
}

func artwork(_ bounds: CGRect = canvas, draw: (CGContext) -> Void) throws -> CIImage {
    let rect = bounds.integral
    let c = try bitmap(Int(rect.width), Int(rect.height))
    c.translateBy(x: -rect.minX, y: -rect.minY)
    draw(c)
    guard let image = c.makeImage() else { throw Failure("Cannot create artwork") }
    return CIImage(cgImage: image).transformed(by: CGAffineTransform(translationX: rect.minX, y: rect.minY))
}

extension CIImage {
    func opacity(_ alpha: Double) -> CIImage {
        if alpha >= 1 { return self }
        return applyingFilter("CIColorMatrix", parameters: [
            "inputAVector": CIVector(x: 0, y: 0, z: 0, w: max(0, alpha))
        ])
    }

    func scaled(_ scale: Double, about point: CGPoint) -> CIImage {
        transformed(by: CGAffineTransform(a: scale, b: 0, c: 0, d: scale,
                                          tx: point.x * (1 - scale), ty: point.y * (1 - scale)))
    }
}

func disc(_ point: CGPoint, _ radius: Double) -> CGRect {
    CGRect(x: point.x - radius, y: point.y - radius, width: radius * 2, height: radius * 2)
}

func radial(_ c: CGContext, _ center: CGPoint, _ radius: Double, _ colors: [CGColor], stretch: Double = 1) {
    let gradient = CGGradient(colorsSpace: rgb, colors: colors as CFArray, locations: nil)!
    c.saveGState()
    c.translateBy(x: center.x, y: center.y)
    c.scaleBy(x: stretch, y: 1)
    c.drawRadialGradient(gradient, startCenter: .zero, startRadius: 0, endCenter: .zero,
                         endRadius: radius, options: [.drawsAfterEndLocation])
    c.restoreGState()
}

func glass(_ c: CGContext, _ rect: CGRect, radius: Double, fill: CGColor, highlight: CGColor,
           border: CGColor = color(0xF4CE78, 0.65), lineWidth: Double = 1.25) {
    let path = CGPath(roundedRect: rect.insetBy(dx: lineWidth / 2, dy: lineWidth / 2), cornerWidth: radius,
                      cornerHeight: radius, transform: nil)
    c.saveGState()
    c.setShadow(offset: CGSize(width: 0, height: -4), blur: 10, color: color(0x000A0A, 0.5))
    c.setFillColor(fill)
    c.addPath(path)
    c.fillPath()
    c.restoreGState()
    c.saveGState()
    c.addPath(path)
    c.clip()
    let gradient = CGGradient(colorsSpace: rgb, colors: [highlight, color(0xFFFFFF, 0)] as CFArray,
                              locations: nil)!
    c.drawLinearGradient(gradient, start: CGPoint(x: rect.midX, y: rect.maxY),
                         end: CGPoint(x: rect.midX, y: rect.midY), options: [])
    c.restoreGState()
    c.setStrokeColor(border)
    c.setLineWidth(lineWidth)
    c.addPath(path)
    c.strokePath()
}

// Each editorial line has its own baseline and width budget. Fit fallback fonts
// by measuring both ink and advance, without clipping or ellipsizing any glyph.
func label(_ c: CGContext, _ string: String, _ font: String, _ size: Double, _ ink: CGColor,
           _ x: Double, _ y: Double, width: Double, tracking: Double = 0, glow: Double = 0,
           leftAligned: Bool = false) {
    let text = NSAttributedString(string: string, attributes: [
        NSAttributedString.Key(kCTFontAttributeName as String): CTFontCreateWithName(font as CFString, size, nil),
        NSAttributedString.Key(kCTForegroundColorAttributeName as String): ink,
        NSAttributedString.Key(kCTKernAttributeName as String): tracking
    ])
    let line = CTLineCreateWithAttributedString(text)
    let bounds = CTLineGetBoundsWithOptions(line, [.useGlyphPathBounds])
    let scale = min(1, width / max(bounds.width, CTLineGetTypographicBounds(line, nil, nil, nil)))
    c.saveGState()
    c.translateBy(x: x, y: y)
    c.scaleBy(x: scale, y: scale)
    if glow > 0 { c.setShadow(offset: .zero, blur: glow, color: color(0xFFBD56, 0.68)) }
    c.textMatrix = .identity
    c.textPosition = CGPoint(x: leftAligned ? -bounds.minX : -bounds.midX, y: -bounds.midY)
    CTLineDraw(line, c)
    c.restoreGState()
}

let center = CGPoint(x: 960, y: 540)
struct Layout {
    let finaleVeil: CIImage

    init() throws {
        finaleVeil = try artwork { c in
            radial(c, center, 700, [color(0x07251D, 0.64), color(0x104036, 0.58), color(0x031D1B, 0.90)],
                   stretch: 1.6)
            radial(c, iconCenter, 455, [color(0xFFBD57, 0.24), color(0xFFB246, 0)])
        }
    }

    func finale(_ live: CIImage) -> CIImage {
        let bokeh = live.applyingFilter("CIGaussianBlur", parameters: [kCIInputRadiusKey: 22])
            .applyingFilter("CIColorControls", parameters: [
                kCIInputBrightnessKey: -0.04, kCIInputSaturationKey: 1.06, kCIInputContrastKey: 0.95
            ]).applyingFilter("CIColorMatrix", parameters: [
                "inputBiasVector": CIVector(x: 0.032, y: 0.016, z: 0.004, w: 0)
            ]).cropped(to: canvas)
        return finaleVeil.composited(over: bokeh)
    }
}

struct Feature {
    let start, end: Double
    let title: String
    let captions: [(start: Double, copy: String)]
}
let features = [
    Feature(start: 4, end: 10.80, title: "双手炼金合成",
            captions: [(4, "37 元素 56 配方 · 双手合球点亮全屋")]),
    Feature(start: 10.80, end: 16.70, title: "直接抓取摆放",
            captions: [(10.80, "壁炉礼盒随心挪位 · 金环实时引导")]),
    Feature(start: 16.70, end: 24.10, title: "抓起生灵抛飞",
            captions: [(16.70, "雪狐驯鹿空中扑腾 · 甩手 Q 弹回弹")]),
    Feature(start: 24.10, end: 29.50, title: "小饰品自由装扮",
            captions: [(24.10, "戴圣诞帽 · 挂壁炉袜 · 磁吸贴合")]),
    Feature(start: 29.50, end: 36, title: "零配置全房型适配",
            captions: [(29.50, "日间客厅 · 97 面实时感知"), (31.65, "圣诞卧室 · 57 面紧凑适配"),
                       (33.80, "宏大展厅 · 71 面开阔空间")])
]

func subtitlePill(_ index: Int, copy: String) throws -> CIImage {
    // Keep all 5 Store feature pills consistently anchored at bottom-left, clear of both
    // the top-left in-app Synthesis Panel and the lower-center Alchemy Ring + hands.
    let rect = CGRect(x: 38, y: 32, width: 572, height: 80)
    return try artwork(rect.insetBy(dx: -20, dy: -22)) { c in
        glass(c, rect, radius: 22, fill: color(0x081E17, 0.82), highlight: color(0xFFFFE7, 0.10))
        let y = rect.midY
        label(c, String(format: "%02d", index + 1), latin, 27, gold, 80, y, width: 58, glow: 6)
        c.setFillColor(color(0xF4CE78, 0.45))
        c.fill(CGRect(x: 118, y: y - 22, width: 1, height: 44))
        label(c, features[index].title, bold, 24, ivory, 140, y + 13, width: 422, leftAligned: true)
        label(c, copy, "PingFangSC-Regular", 16.5, champagne, 140, y - 15, width: 422, leftAligned: true)
        for i in features.indices {
            let p = CGPoint(x: 582, y: y + Double(2 - i) * 11.5)
            if i == index {
                c.saveGState()
                c.setShadow(offset: .zero, blur: 6, color: gold)
                c.setFillColor(gold)
                c.fillEllipse(in: disc(p, 3.6))
                c.restoreGState()
            } else {
                ring(c, p, 2.4, color(0xF6DFB0, 0.55), 1)
            }
        }
    }
}

let iconCenter = CGPoint(x: 960, y: 678)
struct Titles {
    let opening, brandMark, closing, halo, icon: CIImage
    let pills: [[CIImage]]

    init(_ iconPath: String) throws {
        opening = try artwork { c in
            radial(c, center, 785, [color(0x061E19, 0.36), color(0x06291E, 0.43), color(0x041620, 0.74)],
                   stretch: 1.45)
            glass(c, CGRect(x: 807, y: 650, width: 306, height: 50), radius: 25,
                  fill: color(0x163A2C, 0.85), highlight: color(0xFFF5CF, 0.18))
            label(c, "PICO OS 6 原生 MR 体验", medium, 19, champagne, 960, 675, width: 268, tracking: 1.2)
            label(c, brand, bold, 60, ivory, 960, 574, width: 942, glow: 17)
            label(c, "一秒把你的家，变成圣诞魔法奇境", medium, 27, champagne, 960, 484, width: 884, tracking: 1.6)
            label(c, "CHRISTMAS GENESIS LAB  ·  FULL-ROOM MIXED REALITY", latin, 15,
                  color(0xCFB782), 960, 420, width: 890, tracking: 3.1)
        }
        brandMark = try artwork(CGRect(x: 1566, y: 978, width: 330, height: 96)) { c in
            glass(c, CGRect(x: 1586, y: 1000, width: 290, height: 52), radius: 26,
                  fill: color(0x081E17, 0.72), highlight: color(0xFFFFE7, 0.08),
                  border: color(0xF4CE78, 0.42), lineWidth: 1)
            label(c, brand, bold, 18, ivory, 1731, 1035, width: 246, tracking: 1)
            label(c, "PICO OS 6 · MR", latin, 11, champagne, 1731, 1015, width: 246, tracking: 2)
        }
        pills = try features.enumerated().map { i, feature in
            try feature.captions.map { try subtitlePill(i, copy: $0.copy) }
        }
        let png = try loadPNG(iconPath)
        icon = try artwork(disc(iconCenter, 126)) { c in
            c.interpolationQuality = .high
            c.draw(png, in: disc(iconCenter, 126))
        }
        halo = try artwork(disc(iconCenter, 255)) { c in
            radial(c, iconCenter, 254, [color(0xFFDC8B, 0.58), color(0xFFB745, 0.3), color(0xFFAD38, 0)])
            c.setShadow(offset: .zero, blur: 13, color: color(0xFFCE69))
            for radius in [144.0, 152.0] {
                c.setStrokeColor(color(0xFFE7A2, radius == 144 ? 0.86 : 0.38))
                c.setLineWidth(radius == 144 ? 2 : 1)
                c.strokeEllipse(in: disc(iconCenter, radius))
            }
        }
        closing = try artwork(CGRect(x: 420, y: 134, width: 1080, height: 390)) { c in
            label(c, brand, bold, 54, color(0xFFFFFF), 960, 454, width: 960, glow: 14)
            label(c, "Christmas Genesis Lab", latin, 22, champagne, 960, 388, width: 890, tracking: 1.6)
            label(c, "37 种元素 · 56 条配方 · 全屋 MR 自由互动", medium, 22, ivory,
                  960, 319, width: 910, tracking: 1)
            glass(c, CGRect(x: 739, y: 192, width: 442, height: 66), radius: 33,
                  fill: color(0x113328, 0.95), highlight: color(0xE1B151, 0.42), border: gold)
            label(c, "PICO OS 6 Spatial SDK · 立即体验", bold, 21, ivory, 960, 225, width: 396, glow: 5)
        }
    }

    func apply(to image: CIImage, at t: Double) -> CIImage {
        if t < 4 {
            let out = smooth((t - 3.05) / 0.90)
            return opening.scaled(1 + out * 0.055, about: center)
                .opacity(smooth(t / 0.35) * (1 - out)).composited(over: image)
        }
        if t >= 36 {
            let age = t - 36
            let k = 0.90 + 0.10 * smooth(age / 0.55)
            let pulse = sin(age * 3.5)
            let glow = halo.scaled(k + 0.025 * pulse, about: iconCenter).opacity(0.86 + 0.12 * pulse)
            let lockup = icon.scaled(k, about: iconCenter).composited(over: glow).composited(over: closing)
            return lockup.opacity(smooth(age / 0.35)).composited(over: image)
        }
        let marked = brandMark.opacity(smooth((t - 4) / 0.35) * smooth((36 - t) / 0.25)).composited(over: image)
        guard let i = features.firstIndex(where: { t >= $0.start && t < $0.end }) else { return marked }
        let enter = smooth((t - features[i].start) / 0.35)
        let exit = smooth((features[i].end - t) / 0.25)
        let caption = features[i].captions.lastIndex { $0.start <= t } ?? 0
        return pills[i][caption].opacity(enter * exit).composited(over: marked)
    }
}

// Seed once so that repeated renders and 30/60 fps exports agree at equal times.
struct Snow {
    struct Flake {
        let x, y, radius, speed, phase: Double
        let warm: Bool
    }
    let flakes: [Flake]

    init() {
        var seed: UInt64 = 0xDEC025
        func unit() -> Double {
            seed = seed &* 6364136223846793005 &+ 1
            return Double(seed >> 32) / 4294967296
        }
        flakes = (0..<96).map { i in
            let x = (Double(i) + unit()) * 1920 / 96
            let warm = i % 5 == 0
            return Flake(x: x, y: unit() * 1160, radius: warm ? 5 + unit() * 17 : 0.9 + unit() * 2.1,
                         speed: 17 + unit() * 46, phase: unit() * .pi * 2, warm: warm)
        }
    }

    func layer(at t: Double) throws -> CIImage {
        let festive = smooth((4 - t) / 0.55) + smooth((t - 36) / 0.45)
        return try artwork { c in
            for f in flakes {
                let x = f.x + 27 * sin(t * 0.8 + f.phase)
                let y = (f.y - t * f.speed + 3480).truncatingRemainder(dividingBy: 1160) - 40
                let point = CGPoint(x: x, y: y)
                let light = (0.14 + 0.71 * festive) * (0.80 + 0.20 * sin(t * 2.1 + f.phase))
                if f.warm {
                    c.saveGState()
                    c.clip(to: disc(point, f.radius))
                    radial(c, point, f.radius, [color(0xFFDB85, 0.23 * light),
                                                color(0xFFBC59, 0.12 * light), color(0xFFBC59, 0)])
                    c.restoreGState()
                } else {
                    c.setFillColor(color(0xFFFAE9, light))
                    c.fillEllipse(in: disc(point, f.radius))
                    if festive > 0 && f.phase < 1.8 {
                        star(c, point, f.radius * 3, color(0xFFDE8F, light * festive))
                    }
                }
            }
        }
    }
}


// MARK: - Measured hand animation

struct HandKey {
    let time, alpha, u, yTop: Double
    let pose: Int
    let scale, wristDeg, grip: Double

    init(_ time: Double, _ alpha: Double, _ u: Double, _ yTop: Double,
         _ pose: Int, _ scale: Double, _ wristDeg: Double, _ grip: Double) {
        self.time = time
        self.alpha = alpha
        self.u = u
        self.yTop = yTop
        self.pose = pose
        self.scale = scale
        self.wristDeg = wristDeg
        self.grip = grip
    }
}

// Trailer seconds, opacity, source u and top-down y, pose, scale, wrist degrees, grip.
let leftKeys: [HandKey] = [
    // Gift box
    HandKey( 4.00, 0.00, 0.22,  0.96,   0, 0.82, -10, 0.00),
    HandKey( 4.32, 0.96, 0.36,  0.86,   4, 0.82,  -4, 0.20),
    HandKey( 4.46, 1.00, 0.37,  0.86,  11, 0.82,   2, 0.95),
    HandKey( 4.62, 1.00, 0.44,  0.84,  21, 0.84,   8, 1.00),
    HandKey( 4.76, 1.00, 0.495, 0.83,  23, 0.85,  12, 1.00),
    HandKey( 4.95, 1.00, 0.41,  0.85,  29, 0.84, -10, 0.15),
    HandKey( 5.18, 0.94, 0.37,  0.87,   3, 0.82,  -5, 0.00),
    // Candle
    HandKey( 5.55, 1.00, 0.38,  0.86,  11, 0.82,   2, 0.95),
    HandKey( 5.80, 1.00, 0.45,  0.84,  21, 0.84,   8, 1.00),
    HandKey( 6.00, 1.00, 0.495, 0.83,  23, 0.85,  12, 1.00),
    HandKey( 6.20, 1.00, 0.40,  0.85,  30, 0.84, -10, 0.10),
    HandKey( 6.55, 0.65, 0.34,  0.90,   2, 0.80,  -8, 0.00),
    // Tree
    HandKey( 6.92, 0.96, 0.38,  0.86,   5, 0.82,  -4, 0.25),
    HandKey( 7.12, 1.00, 0.39,  0.85,  11, 0.82,   2, 0.95),
    HandKey( 7.34, 1.00, 0.46,  0.84,  22, 0.84,   9, 1.00),
    HandKey( 7.50, 1.00, 0.495, 0.83,  23, 0.85,  12, 1.00),
    HandKey( 7.72, 1.00, 0.40,  0.85,  30, 0.84, -10, 0.10),
    HandKey( 8.35, 0.45, 0.33,  0.88,   2, 0.78,  -8, 0.00),
    // Fireplace
    HandKey( 8.95, 0.95, 0.39,  0.83,   6, 0.80,  -2, 0.30),
    HandKey( 9.18, 1.00, 0.41,  0.82,  11, 0.82,   4, 0.95),
    HandKey( 9.40, 1.00, 0.47,  0.81,  22, 0.84,  10, 1.00),
    HandKey( 9.55, 1.00, 0.495, 0.805, 23, 0.85,  12, 1.00),
    HandKey( 9.78, 0.95, 0.39,  0.83,  30, 0.82, -12, 0.10),
    HandKey(10.25, 0.00, 0.25,  0.92,   0, 0.78, -14, 0.00)
]

let rightKeys: [HandKey] = [
    // Gift box
    HandKey( 4.00, 0.00, 0.82,  0.96,   0, 0.82,  10, 0.00),
    HandKey( 4.32, 0.96, 0.68,  0.86,   4, 0.82,   4, 0.20),
    HandKey( 4.46, 1.00, 0.67,  0.86,  11, 0.82,  -2, 0.95),
    HandKey( 4.62, 1.00, 0.60,  0.84,  21, 0.84,  -8, 1.00),
    HandKey( 4.76, 1.00, 0.545, 0.83,  23, 0.85, -12, 1.00),
    HandKey( 4.95, 1.00, 0.63,  0.85,  29, 0.84,  10, 0.15),
    HandKey( 5.18, 0.94, 0.67,  0.87,   3, 0.82,   5, 0.00),
    // Candle
    HandKey( 5.55, 1.00, 0.66,  0.86,  11, 0.82,  -2, 0.95),
    HandKey( 5.80, 1.00, 0.59,  0.84,  21, 0.84,  -8, 1.00),
    HandKey( 6.00, 1.00, 0.545, 0.83,  23, 0.85, -12, 1.00),
    HandKey( 6.20, 1.00, 0.64,  0.85,  30, 0.84,  10, 0.10),
    HandKey( 6.55, 0.65, 0.70,  0.90,   2, 0.80,   8, 0.00),
    // Tree
    HandKey( 6.92, 0.96, 0.66,  0.86,   5, 0.82,   4, 0.25),
    HandKey( 7.12, 1.00, 0.65,  0.85,  11, 0.82,  -2, 0.95),
    HandKey( 7.34, 1.00, 0.58,  0.84,  22, 0.84,  -9, 1.00),
    HandKey( 7.50, 1.00, 0.545, 0.83,  23, 0.85, -12, 1.00),
    HandKey( 7.72, 1.00, 0.64,  0.85,  30, 0.84,  10, 0.10),
    HandKey( 8.35, 0.45, 0.71,  0.88,   2, 0.78,   8, 0.00),
    // Fireplace
    HandKey( 8.95, 0.95, 0.65,  0.83,   6, 0.80,   2, 0.30),
    HandKey( 9.18, 1.00, 0.63,  0.82,  11, 0.82,  -4, 0.95),
    HandKey( 9.40, 1.00, 0.57,  0.81,  22, 0.84, -10, 1.00),
    HandKey( 9.55, 1.00, 0.545, 0.805, 23, 0.85, -12, 1.00),
    HandKey( 9.78, 0.95, 0.65,  0.83,  30, 0.82,  12, 0.10),
    HandKey(10.25, 0.00, 0.76,  0.90,   0, 0.78,  14, 0.00),
    // Mantel drag
    HandKey(10.80, 0.00, 0.18,  0.78,   0, 0.86,   8, 0.00),
    HandKey(11.02, 0.98, 0.10,  0.65,   4, 0.88,   4, 0.25),
    HandKey(11.18, 1.00, 0.10,  0.65,  13, 0.88,  -2, 1.00),
    HandKey(11.75, 1.00, 0.17,  0.65,  15, 0.88,  -4, 1.00),
    HandKey(12.55, 1.00, 0.26,  0.65,  16, 0.88,  -6, 1.00),
    HandKey(13.30, 1.00, 0.30,  0.65,  14, 0.88,  -4, 1.00),
    HandKey(13.42, 1.00, 0.30,  0.65,  26, 0.88,   6, 0.20),
    HandKey(13.68, 0.94, 0.34,  0.64,   3, 0.84,   8, 0.00),
    // Red gift box
    HandKey(14.05, 0.98, 0.47,  0.61,   5, 0.78,   4, 0.25),
    HandKey(14.25, 1.00, 0.47,  0.61,  11, 0.78,  -2, 1.00),
    HandKey(14.65, 1.00, 0.475, 0.61,  12, 0.78,  -3, 1.00),
    HandKey(14.95, 1.00, 0.505, 0.61,  13, 0.78,  -5, 1.00),
    HandKey(15.35, 1.00, 0.585, 0.61,  13, 0.78,  -6, 1.00),
    HandKey(15.72, 1.00, 0.645, 0.61,  13, 0.78,  -7, 1.00),
    HandKey(15.82, 1.00, 0.65,  0.61,  27, 0.80,   6, 0.20),
    HandKey(16.15, 0.92, 0.68,  0.64,   2, 0.80,   8, 0.00),
    HandKey(16.55, 0.85, 0.74,  0.72,   2, 0.82,   8, 0.00),
    // Arctic fox
    HandKey(16.95, 0.98, 0.73,  0.73,   5, 0.84,   6, 0.25),
    HandKey(17.15, 1.00, 0.71,  0.68,  13, 0.84,   0, 1.00),
    HandKey(17.35, 1.00, 0.65,  0.52,  15, 0.84,  -5, 1.00),
    HandKey(17.55, 1.00, 0.56,  0.39,  16, 0.84,  -8, 1.00),
    HandKey(17.85, 1.00, 0.56,  0.37,  19, 0.84,  10, 1.00),
    HandKey(18.15, 1.00, 0.48,  0.39,  13, 0.84, -12, 1.00),
    HandKey(18.35, 1.00, 0.57,  0.39,  18, 0.84,  10, 1.00),
    HandKey(18.55, 1.00, 0.58,  0.41,  15, 0.84,   8, 1.00),
    HandKey(18.64, 1.00, 0.55,  0.40,  25, 0.86, -14, 0.30),
    HandKey(18.82, 0.98, 0.45,  0.39,  31, 0.88, -24, 0.00),
    HandKey(19.25, 0.75, 0.46,  0.46,   4, 0.82,  -4, 0.00),
    HandKey(19.95, 0.70, 0.36,  0.68,   2, 0.82,   4, 0.00),
    // Reindeer
    HandKey(20.55, 0.98, 0.24,  0.75,   5, 0.86,   6, 0.25),
    HandKey(20.75, 1.00, 0.26,  0.72,  13, 0.88,   0, 1.00),
    HandKey(20.95, 1.00, 0.34,  0.52,  15, 0.88,  -4, 1.00),
    HandKey(21.15, 1.00, 0.40,  0.44,  16, 0.88,  -6, 1.00),
    HandKey(21.45, 1.00, 0.41,  0.38,  18, 0.88,   9, 1.00),
    HandKey(21.75, 1.00, 0.42,  0.39,  19, 0.88,  12, 1.00),
    HandKey(21.95, 1.00, 0.34,  0.41,  13, 0.88, -12, 1.00),
    HandKey(22.12, 1.00, 0.40,  0.42,  14, 0.88, -10, 1.00),
    HandKey(22.18, 1.00, 0.51,  0.38,  25, 0.90,  16, 0.30),
    HandKey(22.36, 0.98, 0.61,  0.33,  31, 0.90,  24, 0.00),
    HandKey(22.90, 0.72, 0.60,  0.45,   4, 0.82,   6, 0.00),
    HandKey(23.80, 0.78, 0.57,  0.56,   2, 0.80,   6, 0.00),
    // Santa hat
    HandKey(24.22, 0.98, 0.54,  0.60,   5, 0.78,   4, 0.25),
    HandKey(24.45, 1.00, 0.54,  0.60,  11, 0.78,  -2, 1.00),
    HandKey(24.80, 1.00, 0.54,  0.61,  12, 0.78,  -3, 1.00),
    HandKey(25.10, 1.00, 0.53,  0.64,  12, 0.78,  -4, 1.00),
    HandKey(25.40, 1.00, 0.52,  0.66,  12, 0.78,  -5, 1.00),
    HandKey(25.74, 1.00, 0.62,  0.65,  11, 0.78,  -4, 1.00),
    HandKey(25.80, 1.00, 0.63,  0.65,  27, 0.80,   6, 0.20),
    HandKey(26.25, 0.92, 0.54,  0.60,   2, 0.78,   6, 0.00),
    // Stockings
    HandKey(26.85, 0.98, 0.35,  0.56,   5, 0.80,   6, 0.25),
    HandKey(27.08, 1.00, 0.34,  0.56,  11, 0.80,   0, 1.00),
    HandKey(27.45, 1.00, 0.29,  0.56,  12, 0.80,  -3, 1.00),
    HandKey(27.80, 1.00, 0.27,  0.56,  12, 0.80,  -5, 1.00),
    HandKey(28.58, 1.00, 0.26,  0.57,  12, 0.80,  -5, 1.00),
    HandKey(28.70, 1.00, 0.26,  0.57,  28, 0.82,   8, 0.20),
    HandKey(29.25, 0.00, 0.34,  0.72,   0, 0.80,  12, 0.00)
]

typealias SampledHand = (key: HandKey, poseA: Int, poseB: Int, poseMix: Double)

func sampleHand(_ keys: [HandKey], at time: Double) -> SampledHand? {
    guard time >= keys[0].time, let j = keys.firstIndex(where: { $0.time > time }) else { return nil }
    let a = keys[j - 1], b = keys[j]
    let prev = keys[max(0, j - 2)], next = keys[min(keys.count - 1, j + 1)]
    let dt = b.time - a.time
    let t = (time - a.time) / dt
    let eased = smooth(t)
    func blend(_ x: Double, _ y: Double) -> Double { x + (y - x) * eased }
    // Time-weighted Hermite tangents. Stop at extrema to avoid overshooting a held target.
    func curve(_ path: KeyPath<HandKey, Double>) -> Double {
        let p = prev[keyPath: path], x = a[keyPath: path], y = b[keyPath: path], q = next[keyPath: path]
        let slope = (y - x) / dt
        func tangent(_ left: Double, _ right: Double) -> Double {
            left * right > 0 ? 2 * left * right / (left + right) : 0
        }
        let m0 = j == 1 ? slope : tangent((x - p) / (a.time - prev.time), slope)
        let m1 = j == keys.count - 1 ? slope : tangent(slope, (q - y) / (next.time - b.time))
        return blend(x, y) + dt * t * (1 - t) * ((1 - t) * m0 - t * m1)
    }
    // Enter the new sequence at its first pose. Returning from a hold uses
    // the closed pinch, while returning from a flick starts wide open.
    func phaseStart(_ pose: Int) -> Int {
        switch pose {
        case 0...11: return 0
        case 12...19: return 12
        case 20...23: return 20
        default: return 24
        }
    }
    let from = phaseStart(a.pose), to = phaseStart(b.pose)
    let entry = to == 0 && from == 12 ? 11 : to
    let poseA, poseB: Int
    let poseMix: Double
    if from != to && t < 0.25 {
        poseA = a.pose
        poseB = entry
        poseMix = smooth(t / 0.25)
    } else {
        let start = from == to ? a.pose : entry
        let progress = from == to ? eased : smooth((t - 0.25) / 0.75)
        poseA = Int((Double(start) + Double(b.pose - start) * progress).rounded())
        poseB = poseA
        poseMix = 0
    }
    let key = HandKey(time, blend(a.alpha, b.alpha), curve(\.u), curve(\.yTop),
                      poseA, curve(\.scale), curve(\.wristDeg), blend(a.grip, b.grip))
    return (key, poseA, poseB, poseMix)
}

enum HandSide: String, CaseIterable {
    case left, right

    func file(_ index: Int) -> String { rawValue + String(format: "_%02d.png", index) }
    var keys: [HandKey] { self == .left ? leftKeys : rightKeys }
}

func gripPoint(_ row: [String: Any]) -> CGPoint? {
    func number(_ value: Any?) -> Double? {
        if let n = value as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { return n.doubleValue }
        if let text = value as? String { return Double(text) }
        return nil
    }
    for (xKey, yKey) in [("gripX", "gripY"), ("grip_x", "grip_y"),
                         ("pinchX", "pinchY"), ("pinch_x", "pinch_y")] {
        guard let x = number(row[xKey]), let y = number(row[yKey]),
              (0...512).contains(x), (0...512).contains(y) else { continue }
        let factor = max(x, y) <= 1 ? 512.0 : 1.0
        return CGPoint(x: x * factor, y: 512 - y * factor)
    }
    return nil
}

func star(_ c: CGContext, _ p: CGPoint, _ radius: Double, _ ink: CGColor) {
    c.beginPath()
    c.move(to: CGPoint(x: p.x + radius, y: p.y))
    for i in 1..<8 {
        let a = Double(i) * .pi / 4
        let r = i.isMultiple(of: 2) ? radius : radius * 0.23
        c.addLine(to: CGPoint(x: p.x + cos(a) * r, y: p.y + sin(a) * r))
    }
    c.closePath()
    c.setFillColor(ink)
    c.fillPath()
}

func ring(_ c: CGContext, _ p: CGPoint, _ radius: Double, _ ink: CGColor, _ width: Double) {
    c.setStrokeColor(ink)
    c.setLineWidth(width)
    c.strokeEllipse(in: disc(p, radius))
}

struct BurstEvent {
    enum Style { case fusion, throwFlick, snap }
    let time, u, yTop: Double
    let style: Style

    init(_ time: Double, _ u: Double, _ yTop: Double, _ style: Style) {
        self.time = time
        self.u = u
        self.yTop = yTop
        self.style = style
    }

    func draw(_ c: CGContext, at point: CGPoint, age: Double) {
        let progress = age / 0.42
        let energy = 1 - smooth(progress)
        let reach: Double = style == .fusion ? 108 : style == .throwFlick ? 94 : 66
        let r = 20 + reach * (1 - pow(1 - progress, 2))
        c.saveGState()
        c.setAlpha(energy)
        c.setShadow(offset: .zero, blur: 8, color: color(0xFFBE56, 0.8))
        switch style {
        case .fusion:
            ring(c, point, r, color(0xFFE2A1, 0.92), 2.8 - progress)
            ring(c, point, r * 0.73, color(0x85F6FF, 0.8), 1.8)
            star(c, point, 78 * energy, color(0x89F8FF, 0.86))
            c.saveGState()
            c.translateBy(x: point.x, y: point.y)
            c.rotate(by: .pi / 4)
            star(c, .zero, 57 * energy, gold)
            c.restoreGState()
            star(c, point, 32 * energy, ivory)
        case .throwFlick:
            radial(c, point, r, [color(0xFFEEB7, 0.58), color(0xFFB743, 0.16), color(0xFFB743, 0)])
            star(c, point, 42 * energy, gold)
        case .snap:
            ring(c, point, r, color(0xFFDA87, 0.86), 2.4 - progress)
        }
        let count = style == .snap ? 6 : 8
        for i in 0..<count {
            let angle = Double(i) * 2 * .pi / Double(count) + 0.22
            let distance = r * (i.isMultiple(of: 2) ? 1.23 : 1.04)
            let p = CGPoint(x: point.x + distance * cos(angle), y: point.y + distance * sin(angle))
            let cool = style == .fusion && i.isMultiple(of: 2)
            star(c, p, (style == .snap ? 9 : 13) * (1 - 0.7 * progress), cool ? color(0x94F7FF) : champagne)
        }
        c.restoreGState()
    }
}

let bursts = [
    BurstEvent(4.76, 0.52, 0.83, .fusion),
    BurstEvent(6.00, 0.52, 0.83, .fusion),
    BurstEvent(7.50, 0.52, 0.83, .fusion),
    BurstEvent(9.55, 0.52, 0.805, .fusion),
    BurstEvent(13.42, 0.30, 0.65, .snap),
    BurstEvent(15.82, 0.65, 0.61, .snap),
    BurstEvent(18.64, 0.55, 0.40, .throwFlick),
    BurstEvent(22.18, 0.51, 0.38, .throwFlick),
    BurstEvent(25.80, 0.63, 0.65, .snap),
    BurstEvent(28.70, 0.26, 0.57, .snap)
]

struct Hand {
    let side: HandSide
    let poses: [CGImage]
    let points: [CGPoint]

    init(_ side: HandSide, dir: String, metadata: [String: Any]) throws {
        self.side = side
        guard let rows = metadata[side.rawValue] as? [[String: Any]], rows.count == 32 else {
            throw Failure("Expected 32 \(side.rawValue) entries in \(dir)/metadata.json")
        }
        points = try rows.enumerated().map { i, row in
            guard let point = gripPoint(row) else { throw Failure("Invalid grip for \(side.file(i))") }
            return point
        }
        poses = try (0..<32).map { index in
            let path = dir + "/" + side.file(index)
            let image = try loadPNG(path)
            guard image.width == 512, image.height == 512 else { throw Failure("Expected 512×512 PNG at \(path)") }
            return image
        }
    }

    func sprite(_ sample: SampledHand, at point: CGPoint) throws -> CIImage? {
        let (key, poseA, poseB, poseMix) = sample
        let rect = CGRect(x: 0, y: 0, width: 512, height: 512)
        func placement(_ index: Int) -> CGAffineTransform {
            let localGrip = points[index]
            return CGAffineTransform(translationX: point.x, y: point.y)
                .rotated(by: key.wristDeg * .pi / 180)
                .scaledBy(x: key.scale, y: key.scale)
                .translatedBy(x: -localGrip.x, y: -localGrip.y)
        }
        let extent = rect.applying(placement(poseA)).union(rect.applying(placement(poseB))).intersection(canvas)
        guard !extent.isEmpty else { return nil }
        return try artwork(extent) { c in
            c.interpolationQuality = .high
            // Register each grip independently before summing premultiplied pixels.
            c.setBlendMode(.plusLighter)
            for (i, weight) in [(poseA, 1 - poseMix), (poseB, poseMix)] where weight > 0 {
                c.saveGState()
                c.setAlpha(weight * key.alpha)
                c.concatenate(placement(i))
                c.draw(poses[i], in: rect)
                c.restoreGState()
            }
        }
    }

    func contact(_ c: CGContext, at point: CGPoint, key: HandKey, convergence: Double) {
        c.setAlpha(key.alpha)
        if key.grip > 0.25 {
            radial(c, point, 24 + 12 * key.grip, [color(0xFFE39B, 0.20), color(0xFFBC54, 0.08),
                                                  color(0xFFBC54, 0)])
            ring(c, point, 22 + 9 * key.grip, color(0xFFD479, 0.34 * key.grip), 1.4)
        }
        if convergence > 0 {
            let tint = side == .left ? 0xFFD26A : 0x65EDFF
            radial(c, point, 54 + 18 * convergence, [color(tint, 0.52 * convergence),
                                                     color(tint, 0.19 * convergence), color(tint, 0)])
        }
    }
}

struct DualHands {
    let hands: [Hand]

    init(_ dir: String) throws {
        let data = try Data(contentsOf: URL(fileURLWithPath: dir + "/metadata.json"))
        guard let metadata = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw Failure("Expected left and right arrays in \(dir)/metadata.json")
        }
        hands = try HandSide.allCases.map { try Hand($0, dir: dir, metadata: metadata) }
    }

    func apply(to image: CIImage, at t: Double, timeline: Timeline) throws -> CIImage {
        guard t >= 4, t < 29.25 else { return image }
        let (cropYNorm, windowHeightNorm) = timeline.framing(at: t)
        func screen(_ u: Double, _ yTop: Double) -> CGPoint {
            let winYTop = (yTop - cropYNorm) / windowHeightNorm
            return CGPoint(x: u * 1920.0, y: (1.0 - winYTop) * 1080.0)
        }
        var result = image
        func illuminate(_ point: CGPoint, radius: Double, draw: (CGContext) -> Void) throws {
            let bounds = disc(point, radius).intersection(canvas)
            guard !bounds.isEmpty else { return }
            let light = try artwork(bounds, draw: draw)
            result = light.applyingFilter("CIAdditionCompositing", parameters: [kCIInputBackgroundImageKey: result])
        }
        let clash = bursts.first { $0.style == .fusion && t >= $0.time - 0.35 && t <= $0.time }
        let convergence = clash.map { smooth(1 - ($0.time - t) / 0.35) } ?? 0
        for hand in hands {
            guard let sample = sampleHand(hand.side.keys, at: t), sample.key.alpha > 0 else { continue }
            let key = sample.key
            let point = screen(key.u, key.yTop)
            if let sprite = try hand.sprite(sample, at: point) {
                result = sprite.composited(over: result)
            }
            if key.grip > 0.25 || convergence > 0 {
                try illuminate(point, radius: 74) { hand.contact($0, at: point, key: key, convergence: convergence) }
            }
        }
        for event in bursts where t >= event.time && t < event.time + 0.42 {
            let point = screen(event.u, event.yTop)
            try illuminate(point, radius: 182) { event.draw($0, at: point, age: t - event.time) }
        }
        return result
    }
}

func resize(_ image: CGImage, _ width: Int, _ height: Int) throws -> CGImage {
    let c = try bitmap(width, height)
    c.interpolationQuality = .high
    c.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
    guard let result = c.makeImage() else { throw Failure("Preview scaling failed") }
    return result
}

// Keep both endpoints, dimensions and total playback time on every retry. Only
// reduce colour precision if thinning to sixty evenly distributed frames fails.
func writePreview(_ images: [CGImage], to path: String, context: CIContext) throws {
    guard images.count >= 60 else { throw Failure("Insufficient preview samples") }
    for (count, levels) in [(images.count, 0), (76, 0), (68, 0), (60, 0),
                            (60, 32), (60, 16), (60, 10), (60, 6), (60, 4)] where count <= images.count {
        let url = temporaryURL("gif")
        defer { try? files.removeItem(at: url) }
        guard let dst = CGImageDestinationCreateWithURL(url as CFURL, UTType.gif.identifier as CFString,
                                                        count, nil) else { throw Failure("Cannot open GIF encoder") }
        CGImageDestinationSetProperties(dst, [
            kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFLoopCount: 0]
        ] as CFDictionary)
        for i in 0..<count {
            try autoreleasepool {
                let index = (i * (images.count - 1) + (count - 1) / 2) / (count - 1)
                var frame = images[index]
                if levels > 0 {
                    let filtered = CIImage(cgImage: frame).applyingFilter("CIColorPosterize",
                                                                         parameters: ["inputLevels": levels])
                    guard let reduced = context.createCGImage(filtered, from: filtered.extent) else {
                        throw Failure("Cannot reduce preview palette")
                    }
                    frame = reduced
                }
                let ticks = images.count * 10
                let delay = Double((i + 1) * ticks / count - i * ticks / count) / 100
                CGImageDestinationAddImage(dst, frame, [
                    kCGImagePropertyGIFDictionary: [kCGImagePropertyGIFDelayTime: delay]
                ] as CFDictionary)
            }
        }
        guard CGImageDestinationFinalize(dst),
              let bytes = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize, bytes > 0 else {
            throw Failure("GIF encoding failed")
        }
        if bytes < 5_000_000 {
            try publish(url, to: path)
            print("GIF  \(count) frames  640×360  \(bytes) bytes  \(path)")
            return
        }
    }
    throw Failure("Could not fit the 640×360 preview under 5,000,000 bytes")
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
    let hands = options.hand ? try DualHands(options.handDir) : nil
    let titles = try Titles(options.icon)
    let charcoal = CIImage(color: CIColor(red: 5.0/255, green: 17.0/255, blue: 14.0/255)).cropped(to: canvas)
    let snow = Snow()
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
            let t = pts.seconds
            var frame = try timeline.picture(at: t)
            frame = try snow.layer(at: t).composited(over: frame)
            if let hands { frame = try hands.apply(to: frame, at: t, timeline: timeline) }
            var picture = titles.apply(to: frame, at: t).cropped(to: canvas)
            let visibility = smooth(t / 0.38) * smooth((options.duration - t) / 0.70)
            if visibility < 1 {
                picture = picture.applyingFilter("CIDissolveTransition", parameters: [
                    kCIInputTargetImageKey: charcoal, kCIInputTimeKey: 1 - visibility
                ]).cropped(to: canvas)
            }
            var buffer: CVPixelBuffer?
            guard CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer) == kCVReturnSuccess,
                  let buffer else { throw Failure("Cannot allocate frame \(index)") }
            context.render(picture, to: buffer, bounds: canvas, colorSpace: rgb)
            if options.preview && index * 20 >= preview.count * 9 * options.fps {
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
    if options.preview { try writePreview(preview, to: options.gif, context: context) }
}

do {
    try await compose(Options())
} catch {
    FileHandle.standardError.write(Data("Composition failed: \(error.localizedDescription)\n".utf8))
    exit(1)
}
