import Foundation
import AVFoundation
import CoreGraphics
import ImageIO
import UniformTypeIdentifiers

let usage = """
Usage: verify_showcase [--mp4 MASTER.mp4] [--gif PREVIEW.gif | --skip-gif]
       [--inspect-dir /tmp/christmas_showcase_inspect] [--min-duration 30.0]
The master must contain exact frames at 2, 18 and 31 seconds.
"""
struct QCError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

struct Options {
    var mp4 = "docs/showcase/ChristmasGenesisLab_Showcase_WithAudio.mp4"
    var gif = "docs/showcase/demo_preview.gif"
    var inspectDir = "/tmp/christmas_showcase_inspect"
    var minDuration = 30.0
    var skipGIF = false

    init() throws {
        var args = CommandLine.arguments.dropFirst().makeIterator()
        while let flag = args.next() {
            if flag == "-h" || flag == "--help" { print(usage); exit(0) }
            if flag == "--skip-gif" { skipGIF = true; continue }
            guard let value = args.next(), !value.isEmpty else { throw QCError("Missing value for \(flag)") }
            switch flag {
            case "--mp4": mp4 = value
            case "--gif": gif = value
            case "--inspect-dir": inspectDir = value
            case "--min-duration": minDuration = Double(value) ?? .nan
            default: throw QCError("Unknown option \(flag)\n\(usage)")
            }
        }
        guard minDuration.isFinite, minDuration > 0 else { throw QCError("Invalid minimum duration") }
    }
}

func fileSize(_ url: URL) throws -> Int {
    guard let size = try url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 0 else {
        throw QCError("Missing or empty file \(url.path)")
    }
    return size
}

func sizeReport(_ bytes: Int) -> String {
    "\(bytes) bytes  " + String(format: "%.3f MiB", Double(bytes) / 1_048_576)
}

func verifyGIF(_ url: URL) throws {
    let bytes = try fileSize(url)
    guard bytes < 6_291_456 else { throw QCError("GIF too large (\(bytes) bytes)") }
    guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
          CGImageSourceGetType(source) == UTType.gif.identifier as CFString else {
        throw QCError("Cannot read GIF at \(url.path)")
    }
    let count = CGImageSourceGetCount(source)
    guard count >= 50 else { throw QCError("Only \(count) GIF frames") }
    var dimensions = ""
    for index in [0, count / 2, count - 1] {
        guard let frame = CGImageSourceCreateImageAtIndex(source, index,
                  [kCGImageSourceShouldCacheImmediately: true] as CFDictionary),
              frame.width > 0, frame.height > 0, CGImageSourceGetStatusAtIndex(source, index) == .statusComplete
        else { throw QCError("Corrupt GIF frame \(index)") }
        if index == 0 { dimensions = "\(frame.width)×\(frame.height)" }
    }
    print("GIF  \(count) frames  \(dimensions)  \(sizeReport(bytes))")
}

func checkLuma(_ pixels: CVPixelBuffer, at time: Double) throws {
    guard CVPixelBufferLockBaseAddress(pixels, .readOnly) == kCVReturnSuccess else {
        throw QCError("Could not lock video frame at \(time)s")
    }
    defer { CVPixelBufferUnlockBaseAddress(pixels, .readOnly) }
    guard let base = CVPixelBufferGetBaseAddressOfPlane(pixels, 0)?.assumingMemoryBound(to: UInt8.self)
    else { throw QCError("Missing Y plane at \(time)s") }
    let pitch = CVPixelBufferGetBytesPerRowOfPlane(pixels, 0)
    // Short-circuit as soon as max luma is known to exceed the threshold.
    for y in 0..<1080 {
        let row = base.advanced(by: y * pitch)
        for x in 0..<1920 where row[x] > 60 { return }
    }
    throw QCError("Black frame at \(time)s (maximum luma ≤ 60)")
}

func verifyPicture(_ asset: AVAsset, _ track: AVAssetTrack, duration: Double) throws -> Int {
    let reader = try AVAssetReader(asset: asset)
    let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
        kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
    ])
    output.alwaysCopiesSampleData = false
    reader.add(output)
    guard reader.startReading() else { throw reader.error ?? QCError("Cannot start H.264 decoder") }
    var count = 0, checks = 0
    var last = -Double.infinity
    while let sample = output.copyNextSampleBuffer() {
        let time = sample.presentationTimeStamp.seconds
        guard let pixels = sample.imageBuffer, CVPixelBufferGetWidth(pixels) == 1920,
              CVPixelBufferGetHeight(pixels) == 1080, time.isFinite, time > last else {
            throw QCError("Invalid decoded video frame \(count) at \(time)s")
        }
        if count % 10 == 0 && time >= 1 && time <= duration - 1 {
            try checkLuma(pixels, at: time)
            checks += 1
        }
        last = time
        count += 1
    }
    guard reader.status == .completed, checks > 0, last >= duration - 0.25 else {
        throw reader.error ?? QCError("Incomplete H.264 decode after \(count) frames")
    }
    return count
}

struct Levels {
    var peak = 0.0, power = 0.0, sidePower = 0.0
    var frames = 0
    var seconds: [Double]

    init(duration: Double) {
        seconds = Array(repeating: 0.0, count: Int(duration))
    }

    mutating func accumulate(_ sample: CMSampleBuffer) throws {
        guard let block = sample.dataBuffer else { throw QCError("Missing decoded PCM data") }
        let bytes = CMBlockBufferGetDataLength(block)
        guard bytes > 0, bytes == sample.numSamples * 2 * MemoryLayout<Float>.size,
              sample.presentationTimeStamp.seconds.isFinite else { throw QCError("Invalid stereo PCM buffer") }
        var pcm = [Float](repeating: 0, count: sample.numSamples * 2)
        let status = pcm.withUnsafeMutableBytes { buf in
            CMBlockBufferCopyDataBytes(block, atOffset: 0, dataLength: bytes, destination: buf.baseAddress!)
        }
        guard status == noErr else { throw QCError("Cannot copy PCM (\(status))") }
        let offset = Int((sample.presentationTimeStamp.seconds * 44100).rounded())
        for j in stride(from: 0, to: pcm.count, by: 2) {
            let l = Double(pcm[j]), r = Double(pcm[j+1])
            guard l.isFinite, r.isFinite else { throw QCError("Nonfinite audio at sample \(frames)") }
            let energy = (l*l + r*r) / 2
            peak = max(peak, abs(l), abs(r))
            power += energy
            sidePower += (l-r) * (l-r)
            let second = (offset + j/2) / 44100
            if seconds.indices.contains(second) { seconds[second] += energy }
            frames += 1
        }
    }

    func report(duration: Double) throws {
        guard frames > 0, Double(frames) >= duration * 44100 - 1024 else {
            throw QCError("Incomplete audio decode (\(frames) stereo samples)")
        }
        let rmsDB = 10 * log10(power / Double(frames))
        let stereoEnergy = sqrt(sidePower / Double(frames))
        print(String(format: "PCM  %d frames  peak %.6f (%.2f dBFS)  RMS %.2f dBFS  L-R RMS %.6f",
                     frames, peak, 20 * log10(peak), rmsDB, stereoEnergy))
        guard peak > 0.15, peak < 0.995 else { throw QCError("Audio peak outside (0.15, 0.995)") }
        guard rmsDB > -40 else { throw QCError("Audio RMS at or below −40 dBFS") }
        guard stereoEnergy > 1e-4 else { throw QCError("Insufficient L-R energy") }
        for second in seconds.indices.dropFirst().dropLast() {
            guard seconds[second] / 44100 > 1e-8 else {
                throw QCError("Silent audio at second \(second) (RMS ≤ −80 dBFS)")
            }
        }
    }
}

func verifySound(_ asset: AVAsset, _ track: AVAssetTrack, duration: Double) throws {
    let reader = try AVAssetReader(asset: asset)
    let output = AVAssetReaderTrackOutput(track: track, outputSettings: [
        AVFormatIDKey: kAudioFormatLinearPCM, AVLinearPCMBitDepthKey: 32, AVLinearPCMIsFloatKey: true,
        AVLinearPCMIsNonInterleaved: false, AVLinearPCMIsBigEndianKey: false,
        AVSampleRateKey: 44100, AVNumberOfChannelsKey: 2
    ])
    reader.add(output)
    guard reader.startReading() else { throw reader.error ?? QCError("Cannot start AAC decoder") }
    var levels = Levels(duration: duration)
    while let sample = output.copyNextSampleBuffer() { try levels.accumulate(sample) }
    guard reader.status == .completed else { throw reader.error ?? QCError("AAC decode failed") }
    try levels.report(duration: duration)
}

func extractFrames(_ asset: AVAsset, directory: URL) async throws {
    try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    let generator = AVAssetImageGenerator(asset: asset)
    generator.appliesPreferredTrackTransform = true
    generator.requestedTimeToleranceBefore = .zero
    generator.requestedTimeToleranceAfter = .zero
    for second in [2, 18, 31] {
        let time = CMTime(value: Int64(second), timescale: 1)
        let (picture, actual) = try await generator.image(at: time)
        guard actual == time else { throw QCError("Wanted frame at \(second)s, got \(actual.seconds)s") }
        let url = directory.appendingPathComponent(String(format: "frame_%02ds.png", second))
        let data = NSMutableData()
        guard let dst = CGImageDestinationCreateWithData(data, UTType.png.identifier as CFString, 1, nil) else {
            throw QCError("Cannot create PNG for \(url.path)")
        }
        CGImageDestinationAddImage(dst, picture, nil)
        guard CGImageDestinationFinalize(dst) else { throw QCError("Cannot encode \(url.path)") }
        try (data as Data).write(to: url, options: .atomic)
        print("PNG  \(url.path)")
    }
}

func verify(_ options: Options) async throws {
    let url = URL(fileURLWithPath: options.mp4)
    let bytes = try fileSize(url)
    guard bytes > 1_000_000, bytes <= 32_000_000 else { throw QCError("MP4 size \(bytes) outside (1, 32] MB") }
    let asset = AVURLAsset(url: url, options: [AVURLAssetPreferPreciseDurationAndTimingKey: true])
    let duration = try await asset.load(.duration).seconds
    let video = try await asset.loadTracks(withMediaType: .video)
    let audio = try await asset.loadTracks(withMediaType: .audio)
    guard video.count == 1, audio.count == 1 else {
        throw QCError("Expected one video and one audio track, got \(video.count) and \(audio.count)")
    }
    let v = video[0], a = audio[0]
    let videoDuration = try await v.load(.timeRange).duration.seconds
    let audioDuration = try await a.load(.timeRange).duration.seconds
    guard [duration, videoDuration, audioDuration].allSatisfy({ $0.isFinite && $0 >= options.minDuration }) else {
        throw QCError("Duration below \(options.minDuration)s (movie \(duration), video \(videoDuration), audio \(audioDuration))")
    }
    guard let vf = try await v.load(.formatDescriptions).first,
          CMFormatDescriptionGetMediaSubType(vf) == kCMVideoCodecType_H264,
          try await v.load(.naturalSize) == CGSize(width: 1920, height: 1080) else {
        throw QCError("Expected 1920×1080 H.264 video")
    }
    guard let af = try await a.load(.formatDescriptions).first,
          CMFormatDescriptionGetMediaSubType(af) == kAudioFormatMPEG4AAC,
          let stream = CMAudioFormatDescriptionGetStreamBasicDescription(af)?.pointee,
          stream.mSampleRate == 44100, stream.mChannelsPerFrame == 2 else {
        throw QCError("Expected 44100 Hz stereo AAC")
    }
    let fps = try await v.load(.nominalFrameRate)
    let videoRate = try await v.load(.estimatedDataRate)
    let audioRate = try await a.load(.estimatedDataRate)
    print("MP4  \(sizeReport(bytes))  " + String(format: "%.6f s", duration) + "  \(url.path)")
    let count = try verifyPicture(asset, v, duration: videoDuration)
    print(String(format: "H.264  1920×1080  %.3f fps  %d frames  %.6f s  %.3f Mbps",
                 fps, count, videoDuration, videoRate / 1e6))
    print(String(format: "AAC  44100 Hz stereo  %.6f s  %.2f kbps", audioDuration, audioRate / 1000))
    try verifySound(asset, a, duration: audioDuration)
    if !options.skipGIF { try verifyGIF(URL(fileURLWithPath: options.gif)) }
    try await extractFrames(asset, directory: URL(fileURLWithPath: options.inspectDir, isDirectory: true))
    print("QC passed")
}

do {
    try await verify(Options())
} catch {
    FileHandle.standardError.write(Data("QC failed: \(error.localizedDescription)\n".utf8))
    exit(1)
}
