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
Usage: compose_commercial_trailer [options]

Render the 38.50 s V8 PICO Store trailer with Metal and VideoToolbox.
Relative paths use the working directory.

  --keyart PATH      Opening artwork (docs/showcase/store_poster_bg.png)
  --endcard-bg PATH  Closing artwork (docs/showcase/store_endcard_bg.png)
  --renders-dir DIR  Blender sequences (tools/trailer_cg/renders)
  --raw-dir DIR      V7 room recordings (raw_v6_*.mp4)
  --icon PATH        Spatial launcher PNG (mipmap-xxxhdpi)
  --audio PATH       /tmp/christmas_commercial_trailer_build/commercial_trailer_audio.wav
  --output PATH      docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4
  --gif PATH         docs/showcase/store_trailer_preview.gif
  --no-gif           Skip preview generation
  --fps 30|60        Output frame rate (60)
  --bitrate BPS      Average H.264 bitrate (5300000)
  -h, --help         Show this help
"""

struct Failure: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

let canvas = CGRect(x: 0, y: 0, width: 1920, height: 1080)
let center = CGPoint(x: 960, y: 540)
let rgb = CGColorSpace(name: CGColorSpace.sRGB)!
let duration = 38.50
let previewSamples = 96

struct Options {
    var keyart = "docs/showcase/store_poster_bg.png"
    var endcard = "docs/showcase/store_endcard_bg.png"
    var rendersDir = "tools/trailer_cg/renders"
    var rawDir = ProcessInfo.processInfo.environment["SHOWCASE_RAW_DIR"]
        ?? FileManager.default.homeDirectoryForCurrentUser
            .appendingPathComponent(".gemini/antigravity/brain/4230734e-f90c-4b33-b7dd-2e1ba8033f0a").path
    var icon = "vibelab/assets/icon_1024x1024.jpg"
    var audio = "/tmp/christmas_commercial_trailer_build/commercial_trailer_audio.wav"
    var output = "docs/showcase/ChristmasGenesisLab_Store_Trailer.mp4"
    var gif = "docs/showcase/store_trailer_preview.gif"
    var preview = true
    var fps = 60, bitrate = 5_300_000

    init() throws {
        var args = CommandLine.arguments.dropFirst().makeIterator()
        while let flag = args.next() {
            if flag == "-h" || flag == "--help" { print(usage); exit(0) }
            if flag == "--no-gif" { preview = false; continue }
            guard let value = args.next(), !value.isEmpty, !value.hasPrefix("--") else {
                throw Failure("Missing value for \(flag)")
            }
            switch flag {
            case "--keyart": keyart = value
            case "--endcard-bg": endcard = value
            case "--renders-dir": rendersDir = value
            case "--raw-dir": rawDir = value
            case "--icon": icon = value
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
        let inputs = [keyart, endcard, icon, audio] + rooms.map { rawDir + "/" + $0.file }
        let outputs = (preview ? [output, gif] : [output]).map(canonical)
        guard Set(inputs.map(canonical)).isDisjoint(with: outputs), Set(outputs).count == outputs.count,
              !outputs.contains(where: { $0.path.hasPrefix(canonical(rendersDir).path + "/") && $0.pathExtension.lowercased() == "png" })
        else { throw Failure("Use distinct input and output paths") }
        for path in inputs where !FileManager.default.isReadableFile(atPath: path) { throw Failure("Cannot read \(path)") }
    }
}

func clamp(_ value: Double) -> Double { min(1, max(0, value)) }
func easeOutCubic(_ value: Double) -> Double { 1 - pow(1 - clamp(value), 3) }
func spring(_ value: Double) -> Double {
    let x = clamp(value) - 1
    return 1 + x * x * (2.25 * x + 1.25)
}

extension CIImage {
    func moved(_ x: Double, _ y: Double) -> CIImage {
        transformed(by: CGAffineTransform(translationX: x, y: y))
    }

    func dissolve(to target: CIImage, mix: Double) -> CIImage {
        applyingFilter("CIDissolveTransition", parameters: [
            kCIInputTargetImageKey: target, kCIInputTimeKey: mix
        ]).cropped(to: extent)
    }

    // Crop by translation first. Extend edge pixels so the resampling kernels
    // never introduce transparent seams around the full-bleed picture.
    func upscale(sharpness: Double, radius: Double) -> CIImage {
        clampedToExtent().applyingFilter("CILanczosScaleTransform", parameters: [
            kCIInputScaleKey: canvas.width / extent.width, kCIInputAspectRatioKey: 1.0
        ]).applyingFilter("CISharpenLuminance", parameters: [
            kCIInputSharpnessKey: sharpness, kCIInputRadiusKey: radius
        ]).cropped(to: canvas)
    }
}

// MARK: - Forward-only sources

final class PNGSequenceClip {
    let folder: String
    let firstFrame, lastFrame: Int
    let duration: Double
    let cutFrames: Set<Int>
    private var cache: [(Int, CIImage)] = []

    init(_ folder: String, _ range: ClosedRange<Int>, duration: Double, cutFrames: Set<Int> = []) {
        self.folder = folder
        firstFrame = range.lowerBound
        lastFrame = range.upperBound
        self.duration = duration
        self.cutFrames = cutFrames
    }

    private func image(_ index: Int) throws -> CIImage {
        if let entry = cache.first(where: { $0.0 == index }) { return entry.1 }
        let path = folder + String(format: "/frame_%04d.png", index)
        let frame = CIImage(cgImage: try loadPNG(path))
        guard frame.extent == canvas else { throw Failure("Expected 1920×1080 PNG at \(path)") }
        if cache.count == 2 { cache.removeFirst() }
        cache.append((index, frame))
        return frame
    }

    func picture(at localT: Double) throws -> CIImage {
        let u = clamp(localT / duration)
        let pos = Double(firstFrame) + u * Double(lastFrame - firstFrame)
        let f0 = Int(floor(pos)), f1 = min(lastFrame, f0 + 1)
        let frac = pos - Double(f0)
        if f0 == f1 || frac < 0.001 { return try image(f0) }
        if cutFrames.contains(f1) { return try image(frac < 0.5 ? f0 : f1) }
        return try image(f0).dissolve(to: image(f1), mix: frac)
    }
}

struct Room {
    let file, title: String
    let at, start, transition: Double
    let panKeys: [(Double, Double)]
    let duration = 2.40

    func top(at age: Double) -> Double {
        guard let i = panKeys.firstIndex(where: { $0.0 > age }) else { return panKeys.last!.1 }
        guard i > 0 else { return panKeys[0].1 }
        let (t0, y0) = panKeys[i - 1], (t1, y1) = panKeys[i]
        return y0 + (y1 - y0) * smooth((age - t0) / (t1 - t0))
    }
}

let rooms = [
    Room(file: "raw_v6_livingroom_day.mp4", title: "PICO OS 6 实机实景 · 日间客厅（97面）",
         at: 22.50, start: 6.10, transition: 0.28, panKeys: [(0, 0.37), (2.40, 0.43)]),
    Room(file: "raw_v6_bedroom_night.mp4", title: "PICO OS 6 实机实景 · 圣诞卧室（57面）",
         at: 24.90, start: 6.20, transition: 0.25, panKeys: [(0, 0.37), (2.40, 0.43)]),
    Room(file: "raw_v6_museum_night.mp4", title: "PICO OS 6 实机实景 · 宏大展厅（71面）",
         at: 27.30, start: 4.10, transition: 0.25, panKeys: [(0, 0.31), (2.40, 0.37)])
]

final class RoomClip {
    let room: Room
    let reader: AVAssetReader
    let output: AVAssetReaderTrackOutput
    let transform: CGAffineTransform
    let handleStart, handleEnd: Double
    private typealias Frame = (time: Double, image: CIImage)
    private var current: Frame?
    private var next: Frame?

    init(_ room: Room, in directory: String) async throws {
        self.room = room
        let asset = AVURLAsset(url: URL(fileURLWithPath: directory + "/" + room.file),
                               options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
        guard let track = try await asset.loadTracks(withMediaType: .video).first else {
            throw Failure("No video in \(room.file)")
        }
        let range = try await track.load(.timeRange)
        guard room.start >= range.start.seconds, room.start + room.duration <= range.end.seconds + 0.0001
        else { throw Failure("Not enough footage in \(room.file)") }
        handleStart = max(range.start.seconds, room.start - 0.28)
        handleEnd = min(range.end.seconds, room.start + room.duration + 0.28)
        transform = try await track.load(.preferredTransform)
        reader = try AVAssetReader(asset: asset)
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
        ])
        output.alwaysCopiesSampleData = false
        guard reader.canAdd(output) else { throw Failure("Cannot decode \(room.file)") }
        reader.add(output)
        reader.timeRange = CMTimeRange(start: seconds(handleStart), end: seconds(handleEnd))
    }

    deinit { reader.cancelReading() }

    private func decode() throws -> Frame? {
        guard let sample = output.copyNextSampleBuffer() else {
            if let error = reader.error { throw error }
            return nil
        }
        guard let pixels = sample.imageBuffer else { throw Failure("Cannot decode \(room.file)") }
        return (sample.presentationTimeStamp.seconds, CIImage(cvPixelBuffer: pixels).transformed(by: transform))
    }

    private func frame(at time: Double) throws -> CIImage {
        if reader.status == .unknown {
            guard reader.startReading() else { throw reader.error ?? Failure("Cannot start \(room.file)") }
            next = try decode()
        }
        while let candidate = next, candidate.time <= time {
            current = candidate
            next = try decode()
        }
        // Blend in capture coordinates, before the moving crop. Avoid ghosting across long gaps.
        if let current, let next, current.time < time, time < next.time,
           next.time - current.time <= 0.050, current.image.extent == next.image.extent {
            let mix = (time - current.time) / (next.time - current.time)
            return current.image.dissolve(to: next.image, mix: mix)
        }
        var closest = current ?? next
        if let current, let next, abs(next.time - time) < abs(current.time - time) { closest = next }
        guard let closest, abs(closest.time - time) < 0.5 else {
            throw Failure("Missing footage in \(room.file) at \(time)s")
        }
        return closest.image
    }

    func picture(at age: Double) throws -> CIImage {
        let time = min(handleEnd, max(handleStart, room.start + age))
        let frame = try frame(at: time)
        let bounds = frame.extent
        let height = bounds.width * 9 / 16
        guard bounds.width > 0, height <= bounds.height else { throw Failure("Cannot crop \(room.file)") }
        let y = max(bounds.minY, bounds.maxY - room.top(at: age) * bounds.height - height)
        return frame.moved(-bounds.minX, -y).upscale(sharpness: 0.28, radius: 1.4)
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

func color(_ hex: Int, _ alpha: Double = 1) -> CGColor {
    CGColor(red: Double(hex >> 16) / 255, green: Double((hex >> 8) & 255) / 255,
            blue: Double(hex & 255) / 255, alpha: alpha)
}
let gold = color(0xF4CE78), ivory = color(0xFFF9EB), champagne = color(0xF6DFB0)
let brand = "合成圣诞树"
let bold = "PingFangSC-Semibold", medium = "PingFangSC-Medium", latin = "AvenirNext-DemiBold"

func loadPNG(_ path: String) throws -> CGImage {
    guard let src = CGImageSourceCreateWithURL(URL(fileURLWithPath: path) as CFURL, nil),
          let kind = CGImageSourceGetType(src),
          kind == UTType.png.identifier as CFString || kind == UTType.jpeg.identifier as CFString,
          let image = CGImageSourceCreateImageAtIndex(src, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary),
          CGImageSourceGetStatusAtIndex(src, 0) == .statusComplete
    else { throw Failure("Cannot decode PNG/JPEG \(path)") }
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

// MARK: - Light leaks and edit decision list

struct LightLeak {
    let wash, flare: CIImage

    init() throws {
        // Paint each texture once. The GPU only moves and attenuates it at cut time.
        wash = try artwork(CGRect(x: -480, y: 0, width: 2880, height: 1080)) { c in
            radial(c, CGPoint(x: 900, y: 810), 1160,
                   [color(0xFFAE42, 0.72), color(0xFF8A2F, 0.30), color(0xFF701D, 0)], stretch: 1.2)
            radial(c, CGPoint(x: 1070, y: 320), 910,
                   [color(0xFFE99B, 0.76), color(0xFFBB47, 0.38), color(0xFF8D16, 0)], stretch: 0.48)
        }
        flare = try artwork(CGRect(x: 0, y: 240, width: 1920, height: 600)) { c in
            radial(c, center, 280, [color(0xFFE6A1, 0.52), color(0xFFD06D, 0.14), color(0xFFBE53, 0)])
            radial(c, center, 11, [color(0xFFF2CD, 0.85), color(0xFFCE73, 0.18), color(0xFFBE53, 0)], stretch: 84)
            c.translateBy(x: center.x, y: center.y)
            for i in 0..<6 {
                c.rotate(by: .pi / 6)
                radial(c, .zero, 6, [color(0xFFFAE5, 0.7), color(0xFFCF78, 0)], stretch: i % 2 == 0 ? 18 : 39)
            }
        }
    }

    func transition(from a: CIImage, to b: CIImage, u: Double, intensity: Double) -> CIImage {
        let mix = smooth(u)
        let power = intensity * pow(max(0, sin(.pi * mix)), 1.55)
        let base = a.dissolve(to: b, mix: mix)
        let streak = wash.moved((u - 0.5) * 2600, 0).opacity(power)
        let lit = streak.applyingFilter("CIAdditionCompositing", parameters: [kCIInputBackgroundImageKey: base])
        // Addition also sums alpha. Keep RGB energy intact when the opaque master
        // is converted from premultiplied Core Image pixels to encoder pixels.
        return flare.opacity(power * 0.54).applyingFilter("CIAdditionCompositing",
            parameters: [kCIInputBackgroundImageKey: lit]).settingAlphaOne(in: canvas).cropped(to: canvas)
    }
}

struct Take {
    let at, transition, intensity: Double
    let picture: (Double) throws -> CIImage

    init(_ at: Double, _ transition: Double, _ intensity: Double,
         _ picture: @escaping (Double) throws -> CIImage) {
        self.at = at
        self.transition = transition
        self.intensity = intensity
        self.picture = picture
    }
}

struct Timeline {
    let takes: [Take]
    let leak: LightLeak

    init(_ options: Options, context: CIContext) async throws {
        func still(_ path: String, _ sharpness: Double) throws -> CIImage {
            let image = CIImage(cgImage: try loadPNG(path)).upscale(sharpness: sharpness, radius: 1.2)
            guard let scaled = context.createCGImage(image, from: canvas) else {
                throw Failure("Cannot prepare \(path)")
            }
            return CIImage(cgImage: scaled)
        }
        let hero = try still(options.keyart, 0.22)
        let scrim = try artwork(CGRect(x: 0, y: 520, width: 1080, height: 560)) { c in
            radial(c, CGPoint(x: 270, y: 860), 580,
                   [color(0x040A14, 0.40), color(0x040A14, 0.18), color(0x040A14, 0)])
            // Feather the lower edge to clear the candles before the artwork crop.
            c.setBlendMode(.destinationIn)
            let mask = CGGradient(colorsSpace: rgb, colors: [color(0xFFFFFF, 0), ivory] as CFArray, locations: nil)!
            c.drawLinearGradient(mask, start: CGPoint(x: 0, y: 578), end: CGPoint(x: 0, y: 730),
                                 options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        }
        let end = try still(options.endcard, 0.20)
        let vignette = try artwork { c in
            radial(c, center, 830, [color(0x0B422F, 0.33), color(0x082F24, 0.15),
                                     color(0x021B15, 0.04), color(0x01130F, 0.28)], stretch: 1.45)
        }
        let root = options.rendersDir + "/"
        let dress = root + "shot_4_dressup_sleigh"
        var edit = [
            Take(0, 0, 0) { age in
                let dolly = hero.scaled(1 + 0.06 * smooth(age / 3.50), about: CGPoint(x: 1180, y: 480))
                return scrim.composited(over: dolly).cropped(to: canvas)
            },
            Take(3.50, 0.35, 0.41, PNGSequenceClip(root + "shot_1_alchemy", 1...132, duration: 5.50).picture),
            Take(9.00, 0.32, 0.55, PNGSequenceClip(root + "shot_2_fireplace", 1...120, duration: 5, cutFrames: [85]).picture),
            Take(14.00, 0.32, 0.46, PNGSequenceClip(root + "shot_3_fox_throw", 1...132, duration: 5.50).picture),
            Take(19.50, 0.30, 0.44, PNGSequenceClip(dress, 1...72, duration: 3, cutFrames: [39]).picture)
        ]
        for room in rooms {
            let clip = try await RoomClip(room, in: options.rawDir)
            edit.append(Take(room.at, room.transition, 0.38, clip.picture))
        }
        edit.append(Take(29.70, 0.32, 0.49, PNGSequenceClip(dress, 73...144, duration: 3.80).picture))
        edit.append(Take(33.50, 0.45, 0.45) { age in
            let drift = end.scaled(1 + 0.055 * smooth(age / 5), about: center)
            return vignette.composited(over: drift).cropped(to: canvas)
        })
        takes = edit
        leak = try LightLeak()
    }

    func picture(at t: Double) throws -> CIImage {
        var active = takes[0]
        for next in takes.dropFirst() {
            let start = next.at - next.transition / 2
            if t < start { break }
            if t < start + next.transition {
                return try leak.transition(from: active.picture(t - active.at), to: next.picture(t - next.at),
                                           u: (t - start) / next.transition, intensity: next.intensity)
            }
            active = next
        }
        return try active.picture(t - active.at)
    }
}

// MARK: - Kinetic typography

func gradient(_ c: CGContext, _ colors: [CGColor], from start: CGPoint, to end: CGPoint) {
    let ramp = CGGradient(colorsSpace: rgb, colors: colors as CFArray, locations: nil)!
    c.drawLinearGradient(ramp, start: start, end: end, options: [])
}

func titleLine(_ copy: String, y: Double, size: Double, font: String, ink: CGColor,
               tracking: Double = 0, glow: Double = 0, metallic: Bool = false,
               leftX: Double? = nil) throws -> CIImage {
    let x = leftX ?? 960
    let bounds = CGRect(x: leftX.map { $0 - 30 } ?? 360, y: y - size - 18, width: 1200, height: size * 2 + 36)
    return try artwork(bounds) { c in
        c.setShadow(offset: CGSize(width: 0, height: -2), blur: 5, color: color(0x06100C, 0.95))
        label(c, copy, font, size, ink, x, y, width: 1140, tracking: tracking, leftAligned: leftX != nil)
        if glow > 0 {
            label(c, copy, font, size, ink, x, y, width: 1140, tracking: tracking, glow: glow, leftAligned: leftX != nil)
        }
        if metallic {
            c.setShadow(offset: .zero, blur: 0, color: nil)
            c.setBlendMode(.sourceAtop)
            gradient(c, [color(0xFFC968, 0.46), color(0xFFFAE6, 0.15), color(0xFFFFFF, 0.48)],
                     from: CGPoint(x: x, y: y - size / 2), to: CGPoint(x: x, y: y + size / 2))
        }
    }
}

struct Caption {
    let start, end: Double
    let title, detail: String
}

let captions = [
    Caption(start: 4.00, end: 8.65, title: "双手炼金合成", detail: "37 种圣诞元素 · 56 条配方 · 双手合球点亮全屋"),
    Caption(start: 9.35, end: 13.65, title: "自由抓取摆放", detail: "壁炉与家具随心拖拽挪位 · 金环实时引导"),
    Caption(start: 14.35, end: 19.15, title: "鲜活生灵互动", detail: "掌心抓起空中扑腾 · 甩手抛飞 Q 弹回弹"),
    Caption(start: 19.75, end: 22.25, title: "小饰品自由装扮", detail: "给小动物戴圣诞帽 · 为壁炉与圣诞树挂袜"),
    Caption(start: 22.75, end: 29.45, title: "零配置全房型实景适配", detail: "无需繁琐扫描 · 客厅 / 卧室 / 展厅开箱即用"),
    Caption(start: 30.00, end: 33.15, title: "圣诞奇迹降临", detail: "驯鹿雪橇环屋飞翔 · 极光飘雪点亮整夜奇境")
]

struct Pill {
    let face, mask: CIImage
    let rect: CGRect

    init(_ rect: CGRect, radius: Double, cta: Bool = false, draw: (CGContext) -> Void) throws {
        self.rect = rect
        let path = CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil)
        mask = try artwork(rect) { c in
            c.setFillColor(color(0xFFFFFF))
            c.addPath(path)
            c.fillPath()
        }
        face = try artwork(rect.insetBy(dx: -22, dy: -22)) { c in
            glass(c, rect, radius: radius, fill: cta ? color(0x0E3226, 0.94) : color(0x071F1B, 0.82),
                  highlight: color(0xFFFDE8, cta ? 0.17 : 0.12),
                  border: color(0xF6D893, cta ? 0.94 : 0.67), lineWidth: cta ? 1.5 : 1)
            if cta {
                c.saveGState()
                c.addPath(path)
                c.replacePathWithStrokedPath()
                c.clip()
                gradient(c, [gold, ivory, gold, champagne], from: rect.origin,
                         to: CGPoint(x: rect.maxX, y: rect.maxY))
                c.restoreGState()
            }
            draw(c)
        }
    }

    func apply(over image: CIImage, x: Double = 0, y: Double = 0, alpha: Double, sheen: CIImage? = nil) -> CIImage {
        guard alpha > 0 else { return image }
        let window = rect.offsetBy(dx: x, dy: y)
        let frost = image.clampedToExtent().cropped(to: window.insetBy(dx: -24, dy: -24))
            .applyingFilter("CIGaussianBlur", parameters: [kCIInputRadiusKey: 7])
            .applyingFilter("CISourceInCompositing", parameters: [kCIInputBackgroundImageKey: mask.moved(x, y)])
            .cropped(to: window)
        let layer = sheen?.composited(over: face) ?? face
        return layer.moved(x, y).composited(over: frost).opacity(alpha).composited(over: image)
    }
}

func lowerThird(_ index: Int, _ beat: Caption) throws -> Pill {
    try Pill(CGRect(x: 46, y: 40, width: 626, height: 84), radius: 22) { c in
        label(c, String(format: "%02d", index + 1), latin, 33, gold, 94, 82, width: 64, tracking: 1)
        c.setFillColor(color(0xF6DFB0, 0.67))
        c.fill(CGRect(x: 137, y: 59, width: 1, height: 46))
        label(c, beat.title, bold, 26, ivory, 158, 99, width: 403, leftAligned: true)
        label(c, beat.detail, medium, 18, color(0xF2EBD7), 158, 66, width: 405, leftAligned: true)
        for i in captions.indices {
            let point = CGPoint(x: 581 + 13 * i, y: 82)
            c.setFillColor(i == index ? gold : color(0xF6DFB0, i < index ? 0.64 : 0.27))
            c.fillEllipse(in: disc(point, i == index ? 4.3 : 2.6))
        }
    }
}

let iconCenter = CGPoint(x: 960, y: 686)

struct EndIcon {
    let face, halo, rings, sweep: CIImage

    init(_ path: String) throws {
        let source = try loadPNG(path)
        let p = iconCenter
        face = try artwork(disc(p, 126)) { c in
            c.addEllipse(in: disc(p, 126))
            c.clip()
            c.interpolationQuality = .high
            c.draw(source, in: disc(p, 126))
            gradient(c, [color(0xFFFFFF, 0.22), color(0xFFFFFF, 0)],
                     from: CGPoint(x: p.x, y: p.y + 126), to: p)
        }
        halo = try artwork(disc(p, 312)) { c in
            radial(c, p, 308, [color(0xFFBE58, 0.74), color(0xFCAA30, 0.23), color(0xFB941D, 0)])
            radial(c, p, 181, [color(0xFFFAE2, 0.93), color(0xFFDE93, 0.54), color(0xFFB235, 0)])
        }
        rings = try artwork(disc(p, 164)) { c in
            for (radius, width) in [(136.0, 2.6), (148.0, 1.25)] {
                c.saveGState()
                c.addEllipse(in: disc(p, radius))
                c.setLineWidth(width)
                c.replacePathWithStrokedPath()
                c.clip()
                gradient(c, [gold, ivory, color(0xBE883B), champagne, ivory, gold],
                         from: CGPoint(x: 850, y: 574), to: CGPoint(x: 1070, y: 798))
                c.restoreGState()
            }
        }
        sweep = try artwork(CGRect(x: -150, y: -160, width: 300, height: 320)) { c in
            gradient(c, [color(0xFFF8DB, 0), color(0xFFF8DB, 0.09), color(0xFFFFFF, 0.62),
                         color(0xFFF9EA, 0.14), color(0xFFEDB5, 0)],
                     from: CGPoint(x: -56, y: 24), to: CGPoint(x: 56, y: -24))
        }
    }

    func sheen(on mask: CIImage, progress: Double) -> CIImage? {
        guard progress > 0, progress < 1 else { return nil }
        let box = mask.extent
        let x = box.midX + (progress - 0.5) * (box.width + 260)
        return sweep.moved(x, box.midY).applyingFilter("CISourceInCompositing",
            parameters: [kCIInputBackgroundImageKey: mask]).cropped(to: box)
    }

    func apply(over image: CIImage, age: Double) throws -> CIImage {
        let p = iconCenter
        let scale = 0.88 + 0.12 * spring(age / 0.72)
        let glints = try artwork(disc(p, 170)) { c in
            for i in 0..<5 {
                let phase = Double(i) * 1.256 + age * 0.32
                let radius = i.isMultiple(of: 2) ? 148.0 : 136.0
                let point = CGPoint(x: p.x + radius * cos(phase), y: p.y + radius * sin(phase))
                let pulse = pow(0.5 + 0.5 * cos(4.3 * age + Double(i) * 5), 3)
                c.setShadow(offset: .zero, blur: 6, color: gold)
                star(c, point, 2.5 + 9 * pulse, color(0xFFFBE1, 0.45 + 0.55 * pulse))
            }
        }
        let shine = sheen(on: face, progress: age - 0.65) ?? sheen(on: face, progress: age - 2.75)
        let icon = shine?.composited(over: face) ?? face
        let back = halo.opacity(0.81 + 0.17 * sin(age * 3.2))
        return glints.composited(over: rings).composited(over: icon).composited(over: back)
            .scaled(scale, about: p).opacity(smooth(age / 0.44)).composited(over: image)
    }
}

struct Titles {
    let badge, brandMark, cta: Pill
    let hero, divider, subtitle, name, english, features: CIImage
    let lower: [Pill]
    let proofs: [Pill]
    let icon: EndIcon

    init(_ path: String) throws {
        badge = try Pill(CGRect(x: 72, y: 952, width: 344, height: 44), radius: 22) { c in
            label(c, "PICO OS 6 · 原生全屋混合现实", bold, 19, champagne, 244, 974, width: 304, tracking: 0.6)
        }
        hero = try titleLine(brand, y: 874, size: 92, font: bold, ink: color(0xFFF9E6),
                             tracking: 6.5, glow: 14, metallic: true, leftX: 68)
        divider = try artwork(CGRect(x: 72, y: 804, width: 410, height: 4)) { c in
            c.move(to: CGPoint(x: 72, y: 804.5))
            c.addLine(to: CGPoint(x: 482, y: 806))
            c.addLine(to: CGPoint(x: 72, y: 807.5))
            c.closePath()
            c.setFillColor(champagne)
            c.fillPath()
        }
        subtitle = try titleLine("把你的真实房间，一秒变成圣诞魔法奇境", y: 754, size: 28,
                                 font: medium, ink: color(0xFFF4D8), tracking: 1.2, leftX: 72)
        lower = try captions.enumerated().map { try lowerThird($0.offset, $0.element) }
        proofs = try rooms.map { room in
            try Pill(CGRect(x: 44, y: 990, width: 406, height: 48), radius: 24) { c in
                c.saveGState()
                c.setShadow(offset: .zero, blur: 9, color: color(0x34FCA0))
                c.setFillColor(color(0x61FFB7))
                c.fillEllipse(in: disc(CGPoint(x: 70, y: 1014), 5))
                c.restoreGState()
                label(c, room.title, bold, 19, ivory, 89, 1014, width: 344, leftAligned: true)
            }
        }
        brandMark = try Pill(CGRect(x: 1630, y: 966, width: 246, height: 72), radius: 20) { c in
            label(c, brand, bold, 19, ivory, 1753, 1015, width: 218)
            label(c, "PICO OS 6 · MR", latin, 14, champagne, 1753, 987, width: 205, tracking: 2.2)
        }
        icon = try EndIcon(path)
        name = try titleLine(brand, y: 468, size: 58, font: bold, ink: color(0xFFFDF7), glow: 15)
        english = try titleLine("Merge Christmas Tree", y: 402, size: 23, font: latin, ink: champagne, tracking: 2.2)
        features = try titleLine("37 种圣诞元素 · 56 条配方 · 双手炼金 · 自由摆放 · 抓抛生灵 · 全屋 MR",
                                 y: 334, size: 21, font: medium, ink: color(0xFFF7E6))
        cta = try Pill(CGRect(x: 666, y: 182, width: 588, height: 68), radius: 34, cta: true) { c in
            label(c, "PICO OS 6 Spatial SDK · 现已上线 PICO 应用商店", bold, 21, color(0xFFFFFF),
                  960, 216, width: 546)
        }
    }

    func apply(to image: CIImage, at t: Double) throws -> CIImage {
        var result = image
        if t < 3.42 {
            let fade = smooth((3.42 - t) / 0.42)
            let badgeT = (t - 0.18) / 0.54
            result = badge.apply(over: result, y: 24 * (easeOutCubic(badgeT) - 1), alpha: smooth(badgeT) * fade)
            for (line, progress) in [(hero, (t - 0.34) / 0.60), (subtitle, (t - 0.56) / 0.58)] where progress > 0 {
                result = line.moved(0, 24 * (easeOutCubic(progress) - 1))
                    .opacity(smooth(progress) * fade).composited(over: result)
            }
            let width = smooth((t - 0.54) / 0.63)
            if width > 0 {
                let expand = CGAffineTransform(a: width, b: 0, c: 0, d: 1, tx: 72 * (1 - width), ty: 0)
                result = divider.transformed(by: expand).opacity(fade).composited(over: result)
            }
        }
        for (i, beat) in captions.enumerated() where beat.start <= t && t < beat.end {
            let enter = (t - beat.start) / 0.40, exit = (beat.end - t) / 0.35
            result = lower[i].apply(over: result, x: -26 * (1 - easeOutCubic(enter) * easeOutCubic(exit)),
                                    alpha: smooth(enter) * smooth(exit))
        }
        for (i, room) in rooms.enumerated() where t >= room.at && t < room.at + room.duration {
            let age = t - room.at
            result = proofs[i].apply(over: result, x: -30 * (1 - easeOutCubic(age / 0.32)),
                                     alpha: smooth(age / 0.32) * smooth((room.duration - age) / 0.20))
        }
        let mark = smooth((t - 3.75) / 0.38) * smooth((33.30 - t) / 0.35)
        result = brandMark.apply(over: result, alpha: 0.91 * mark)
        if t >= 33.50 {
            let age = t - 33.50
            result = try icon.apply(over: result, age: age)
            for (line, delay) in [(name, 0.18), (english, 0.28), (features, 0.38)] where age > delay {
                let u = (age - delay) / 0.50
                result = line.moved(0, 24 * (spring(u) - 1)).opacity(smooth(u)).composited(over: result)
            }
            let u = (age - 0.50) / 0.50
            let shine = icon.sheen(on: cta.mask, progress: (age - 1.4) / 1.65)
            result = cta.apply(over: result, y: 24 * (spring(u) - 1), alpha: smooth(u), sheen: shine?.opacity(0.39))
        }
        return result.cropped(to: canvas)
    }
}

struct Snow {
    struct Particle {
        let x, y, depth, phase: Double
    }
    let particles: [Particle]

    init() {
        var seed: UInt64 = 0xDEC025
        func unit() -> Double {
            seed = seed &* 6364136223846793005 &+ 1
            return Double(seed >> 32) / 4294967296
        }
        particles = (0..<92).map { i in
            Particle(x: (Double(i) + unit()) * 1920 / 92, y: unit() * 1160,
                     depth: 0.3 + 0.7 * unit(), phase: unit() * 2 * .pi)
        }
    }

    func layer(at t: Double) throws -> CIImage {
        let festive = smooth((3.675 - t) / 0.35) + smooth((t - 33.275) / 0.45)
        return try artwork { c in
            for (i, f) in particles.enumerated() {
                let x = f.x + 43 * f.depth * sin(t * 0.73 + f.phase)
                let y = (f.y - t * (9 + 69 * f.depth) + 3480).truncatingRemainder(dividingBy: 1160) - 40
                let edge = smooth((max(abs(x - 960) / 960, abs(y - 540) / 540) - 0.52) / 0.29)
                let twinkle = 0.72 + 0.28 * sin(t * 2.7 + f.phase)
                let light = twinkle * (0.16 * edge * (1 - festive) + 0.90 * festive)
                if light < 0.001 { continue }
                let p = CGPoint(x: x, y: y)
                if i % 5 == 0 {
                    let radius = 24 * f.depth
                    c.saveGState()
                    c.clip(to: disc(p, radius))
                    radial(c, p, radius, [color(0xFFE5A2, 0.35 * light), color(0xFFC660, 0.20 * light),
                                           color(0xFFB44A, 0)])
                    c.restoreGState()
                } else if i % 7 == 0 {
                    star(c, p, 10 * f.depth * twinkle, color(0xFFE7A7, light))
                } else {
                    c.setFillColor(color(0xFFFEF7, light))
                    c.fillEllipse(in: disc(p, 2.7 * f.depth))
                }
            }
        }
    }
}

// Keep both endpoints, dimensions and total playback time on every retry. Only
// reduce colour precision if thinning to sixty evenly distributed frames fails.
func writePreview(_ images: [CGImage], to path: String, context: CIContext) throws {
    guard images.count >= 60 else { throw Failure("Insufficient preview samples") }
    for (count, levels) in [(images.count, 0), (76, 0), (68, 0), (60, 0),
                            (60, 32), (60, 16), (60, 10), (60, 6), (60, 4), (60, 3), (60, 2)] where count <= images.count {
        let url = temporaryURL("gif")
        defer { try? FileManager.default.removeItem(at: url) }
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
                let ticks = previewSamples * 10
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
        expected = Int((duration * 44100).rounded())
        reader = try AVAssetReader(asset: asset)
        reader.timeRange = CMTimeRange(start: .zero, duration: seconds(duration))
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
    let titles = try Titles(options.icon)
    let charcoal = CIImage(color: CIColor(red: 5.0/255, green: 17.0/255, blue: 14.0/255)).cropped(to: canvas)
    let snow = Snow()
    let audio = try await AudioPump(options)
    guard let metal = MTLCreateSystemDefaultDevice() else { throw Failure("No Metal device available") }
    let context = CIContext(mtlDevice: metal, options: [
        .workingColorSpace: rgb, .outputColorSpace: rgb, .cacheIntermediates: false
    ])
    let timeline = try await Timeline(options, context: context)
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
    let count = Int(CMTimeConvertScale(seconds(duration), timescale: Int32(options.fps), method: .roundTowardPositiveInfinity).value)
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
            var picture = try titles.apply(to: frame, at: t).cropped(to: canvas)
            let visibility = smooth(t / 0.32) * smooth((duration - t) / 0.55)
            if visibility < 1 {
                picture = picture.applyingFilter("CIDissolveTransition", parameters: [
                    kCIInputTargetImageKey: charcoal, kCIInputTimeKey: 1 - visibility
                ]).cropped(to: canvas)
            }
            var buffer: CVPixelBuffer?
            guard CVPixelBufferPoolCreatePixelBuffer(nil, pool, &buffer) == kCVReturnSuccess,
                  let buffer else { throw Failure("Cannot allocate frame \(index)") }
            context.render(picture, to: buffer, bounds: canvas, colorSpace: rgb)
            if options.preview && index * (previewSamples - 1) >= preview.count * (count - 1) {
                let rendered = CIImage(cvPixelBuffer: buffer, options: [.colorSpace: rgb])
                let small = rendered.clampedToExtent().applyingFilter("CILanczosScaleTransform", parameters: [
                    kCIInputScaleKey: 1.0 / 3, kCIInputAspectRatioKey: 1.0
                ])
                guard let image = context.createCGImage(small, from: CGRect(x: 0, y: 0, width: 640, height: 360)) else {
                    throw Failure("Cannot capture preview frame \(index)")
                }
                preview.append(image)
            }
            guard adaptor.append(buffer, withPresentationTime: pts) else {
                throw writer.error ?? Failure("H.264 encoder rejected frame \(index)")
            }
        }
        if index % (options.fps * 5) == 0 { print("Rendering  \(index)/\(count)") }
    }
    video.markAsFinished()
    try audio.wait()
    writer.endSession(atSourceTime: seconds(duration))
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
