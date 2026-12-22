import AppKit
import CoreGraphics
import CoreImage
import Foundation
import ImageIO
import UniformTypeIdentifiers

struct PackError: Error, CustomStringConvertible {
    let description: String
}

let ciContext = CIContext(options: [.workingColorSpace: CGColorSpace(name: CGColorSpace.sRGB)!])

func loadCGImage(_ path: String) throws -> CGImage {
    let url = URL(fileURLWithPath: path)
    guard let src = CGImageSourceCreateWithURL(url as CFURL, nil),
          let img = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
        throw PackError(description: "Failed to load image: \(path)")
    }
    return img
}

func makeRGBContext(width: Int, height: Int) throws -> CGContext {
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!
    guard let ctx = CGContext(
        data: nil,
        width: width,
        height: height,
        bitsPerComponent: 8,
        bytesPerRow: width * 4,
        space: cs,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    ) else {
        throw PackError(description: "Failed to create CGContext \(width)x\(height)")
    }
    ctx.interpolationQuality = .high
    ctx.setShouldAntialias(true)
    ctx.setAllowsAntialiasing(true)
    return ctx
}

func lanczosScale(_ image: CGImage, targetWidth: Int, targetHeight: Int, sharpen: Bool = true) throws -> CGImage {
    let ci = CIImage(cgImage: image)
    let sx = CGFloat(targetWidth) / CGFloat(image.width)
    let sy = CGFloat(targetHeight) / CGFloat(image.height)
    let scale = max(sx, sy)

    let filter = CIFilter(name: "CILanczosScaleTransform")!
    filter.setValue(ci, forKey: kCIInputImageKey)
    filter.setValue(scale, forKey: kCIInputScaleKey)
    filter.setValue(1.0, forKey: kCIInputAspectRatioKey)

    guard let scaled = filter.outputImage else {
        throw PackError(description: "CILanczosScaleTransform failed")
    }
    let ext = scaled.extent
    let cropX = ext.origin.x + (ext.width - CGFloat(targetWidth)) * 0.5
    let cropY = ext.origin.y + (ext.height - CGFloat(targetHeight)) * 0.5
    let cropRect = CGRect(x: cropX, y: cropY, width: CGFloat(targetWidth), height: CGFloat(targetHeight))

    let cropped = scaled.cropped(to: cropRect)
    let out: CIImage
    if sharpen && scale > 1.01 {
        let sharp = CIFilter(name: "CIUnsharpMask")!
        sharp.setValue(cropped, forKey: kCIInputImageKey)
        sharp.setValue(1.1, forKey: kCIInputRadiusKey)
        sharp.setValue(0.28, forKey: kCIInputIntensityKey)
        out = sharp.outputImage ?? cropped
    } else {
        out = cropped
    }
    guard let cg = ciContext.createCGImage(out, from: cropRect) else {
        throw PackError(description: "Failed to render scaled CGImage")
    }
    return cg
}

func saveJPEG(_ image: CGImage, to path: String, maxBytes: Int, initialQuality: Double = 0.92) throws -> Int {
    let url = URL(fileURLWithPath: path)
    try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)

    var q = initialQuality
    while q >= 0.72 {
        let data = NSMutableData()
        guard let dest = CGImageDestinationCreateWithData(data, UTType.jpeg.identifier as CFString, 1, nil) else {
            throw PackError(description: "Failed to create JPEG destination")
        }
        let props: [CFString: Any] = [kCGImageDestinationLossyCompressionQuality: q]
        CGImageDestinationAddImage(dest, image, props as CFDictionary)
        guard CGImageDestinationFinalize(dest) else {
            throw PackError(description: "Failed to finalize JPEG")
        }
        if data.length <= maxBytes {
            try (data as Data).write(to: url)
            return data.length
        }
        q -= 0.04
    }
    throw PackError(description: "Could not compress \(path) under \(maxBytes) bytes")
}

func measureText(_ text: String, font: NSFont, kern: CGFloat = 0) -> CGSize {
    let attrs: [NSAttributedString.Key: Any] = [.font: font, .kern: kern]
    return NSAttributedString(string: text, attributes: attrs).size()
}

func drawPill(
    in ctx: CGContext,
    rect: CGRect,
    fill: NSColor,
    border: NSColor,
    borderWidth: CGFloat,
    text: String,
    font: NSFont,
    textColor: NSColor,
    kern: CGFloat = 1.4
) {
    let radius = rect.height * 0.5
    let path = CGPath(roundedRect: rect, cornerWidth: radius, cornerHeight: radius, transform: nil)
    ctx.saveGState()
    ctx.setShadow(offset: CGSize(width: 0, height: -4), blur: 18, color: NSColor(calibratedWhite: 0, alpha: 0.45).cgColor)
    ctx.addPath(path)
    ctx.setFillColor(fill.cgColor)
    ctx.fillPath()
    ctx.restoreGState()

    ctx.saveGState()
    ctx.addPath(path)
    ctx.setStrokeColor(border.cgColor)
    ctx.setLineWidth(borderWidth)
    ctx.strokePath()
    ctx.restoreGState()

    let attrs: [NSAttributedString.Key: Any] = [
        .font: font,
        .foregroundColor: textColor,
        .kern: kern
    ]
    let attr = NSAttributedString(string: text, attributes: attrs)
    let sz = attr.size()
    let drawRect = CGRect(
        x: rect.midX - sz.width * 0.5,
        y: rect.midY - sz.height * 0.5 - 1,
        width: sz.width,
        height: sz.height
    )
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: false)
    attr.draw(in: drawRect)
    NSGraphicsContext.restoreGraphicsState()
}

func drawLeftText(
    in ctx: CGContext,
    text: String,
    x: CGFloat,
    baselineY: CGFloat,
    font: NSFont,
    color: NSColor,
    kern: CGFloat = 0,
    shadowBlur: CGFloat = 18,
    shadowAlpha: CGFloat = 0.85,
    glowColor: NSColor? = nil
) {
    let attrs: [NSAttributedString.Key: Any] = [
        .font: font,
        .foregroundColor: color,
        .kern: kern
    ]
    let attr = NSAttributedString(string: text, attributes: attrs)
    let sz = attr.size()
    let rect = CGRect(x: x, y: baselineY, width: sz.width + 8, height: sz.height)

    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: false)
    if let glow = glowColor {
        ctx.saveGState()
        ctx.setShadow(offset: .zero, blur: shadowBlur * 1.25, color: glow.cgColor)
        attr.draw(in: rect)
        ctx.restoreGState()
    }
    ctx.saveGState()
    ctx.setShadow(offset: CGSize(width: 0, height: -4), blur: shadowBlur, color: NSColor(calibratedWhite: 0, alpha: shadowAlpha).cgColor)
    attr.draw(in: rect)
    ctx.restoreGState()
    NSGraphicsContext.restoreGraphicsState()
}

func drawFourPointStar(in ctx: CGContext, center: CGPoint, radius: CGFloat, color: NSColor) {
    let inner = radius * 0.28
    let path = CGMutablePath()
    path.move(to: CGPoint(x: center.x, y: center.y + radius))
    for i in 1..<8 {
        let angle = CGFloat.pi * 0.5 + CGFloat(i) * CGFloat.pi * 0.25
        let r = i.isMultiple(of: 2) ? radius : inner
        path.addLine(to: CGPoint(x: center.x + cos(angle) * r, y: center.y + sin(angle) * r))
    }
    path.closeSubpath()

    ctx.saveGState()
    ctx.setShadow(offset: .zero, blur: radius * 1.4, color: NSColor(calibratedRed: 1.0, green: 0.78, blue: 0.36, alpha: 0.72).cgColor)
    ctx.addPath(path)
    ctx.setFillColor(color.cgColor)
    ctx.fillPath()
    ctx.restoreGState()
}

func drawMetallicLeftText(
    in ctx: CGContext,
    text: String,
    x: CGFloat,
    baselineY: CGFloat,
    font: NSFont,
    kern: CGFloat = 0
) {
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!
    let attrs: [NSAttributedString.Key: Any] = [
        .font: font,
        .foregroundColor: NSColor.white,
        .kern: kern
    ]
    let attr = NSAttributedString(string: text, attributes: attrs)
    let sz = attr.size()
    let rect = CGRect(x: x, y: baselineY, width: sz.width + 20, height: sz.height)

    // Pass 1: Crisp midnight drop shadow for strong figure-ground separation
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: false)
    ctx.saveGState()
    ctx.setShadow(offset: CGSize(width: 0, height: -8), blur: 26, color: NSColor(calibratedRed: 0.008, green: 0.031, blue: 0.063, alpha: 0.90).cgColor)
    attr.draw(in: rect)
    ctx.restoreGState()

    // Pass 2: Warm amber-gold outer aura glow
    ctx.saveGState()
    ctx.setShadow(offset: .zero, blur: 32, color: NSColor(calibratedRed: 1.0, green: 0.737, blue: 0.282, alpha: 0.52).cgColor)
    attr.draw(in: rect)
    ctx.restoreGState()
    NSGraphicsContext.restoreGraphicsState()

    // Pass 3: 4-stop vertical champagne-gold metallic fill inside a transparency layer
    let layerBounds = rect.insetBy(dx: -8, dy: -8)
    ctx.saveGState()
    ctx.beginTransparencyLayer(in: layerBounds, auxiliaryInfo: nil)
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: false)
    attr.draw(in: rect)
    NSGraphicsContext.restoreGraphicsState()

    ctx.setBlendMode(.sourceAtop)
    let goldColors = [
        NSColor(calibratedRed: 1.000, green: 0.992, blue: 0.957, alpha: 1.0).cgColor, // #FFFDF4
        NSColor(calibratedRed: 0.992, green: 0.902, blue: 0.659, alpha: 1.0).cgColor, // #FDE6A8
        NSColor(calibratedRed: 0.933, green: 0.737, blue: 0.337, alpha: 1.0).cgColor, // #EEBC56
        NSColor(calibratedRed: 1.000, green: 0.941, blue: 0.729, alpha: 1.0).cgColor  // #FFF0BA
    ] as CFArray
    let goldGrad = CGGradient(colorsSpace: cs, colors: goldColors, locations: [0.0, 0.42, 0.74, 1.0])!
    ctx.drawLinearGradient(
        goldGrad,
        start: CGPoint(x: rect.minX, y: rect.maxY - 12),
        end: CGPoint(x: rect.minX, y: rect.minY + 12),
        options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
    )
    ctx.endTransparencyLayer()
    ctx.restoreGState()
}

func buildFullBleedSquareIcon(srcPath: String, outPath: String) throws {
    let size = 1024
    let raw = try loadCGImage(srcPath)
    let scaled = try lanczosScale(raw, targetWidth: size, targetHeight: size, sharpen: false)
    // Pure full-bleed 1024x1024 JPEG — ZERO circle mask, ZERO rounded-rect border, ZERO white margin!
    let bytes = try saveJPEG(scaled, to: outPath, maxBytes: 4 * 1024 * 1024, initialQuality: 0.95)
    print(String(format: "OK icon (full-bleed square): %@ (1024x1024, %.2f MB)", outPath, Double(bytes) / 1_048_576.0))
}

// Keep the poster and trailer cover on the same artwork, lighting and type layout.
func makeHeroCover(srcPath: String, badge: String, scrimStartRadius: CGFloat, tagline: String, taglineSize: CGFloat,
                   footnote: String) throws -> CGContext {
    let w = 2560, h = 1440
    let raw = try loadCGImage(srcPath)
    let bg = try lanczosScale(raw, targetWidth: w, targetHeight: h, sharpen: false)
    let ctx = try makeRGBContext(width: w, height: h)
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!

    ctx.draw(bg, in: CGRect(x: 0, y: 0, width: w, height: h))

    // Lighter localized upper-left radial scrim so the brightened warm room stays luminous while title text stays razor-sharp
    let ulGlowColors = [
        NSColor(calibratedRed: 0.015, green: 0.025, blue: 0.045, alpha: 0.38).cgColor,
        NSColor(calibratedRed: 0.015, green: 0.025, blue: 0.045, alpha: 0.18).cgColor,
        NSColor(calibratedRed: 0.015, green: 0.025, blue: 0.045, alpha: 0.00).cgColor
    ] as CFArray
    let ulGrad = CGGradient(colorsSpace: cs, colors: ulGlowColors, locations: [0.0, 0.56, 1.0])!
    ctx.drawRadialGradient(
        ulGrad,
        startCenter: CGPoint(x: 360, y: 1140),
        startRadius: scrimStartRadius,
        endCenter: CGPoint(x: 360, y: 1140),
        endRadius: 760,
        options: []
    )

    // Subtle bottom grounding vignette strictly on the floor edge (lightened so firelit oak gleams)
    let botVigColors = [
        NSColor(calibratedRed: 0.015, green: 0.020, blue: 0.030, alpha: 0.26).cgColor,
        NSColor(calibratedRed: 0.015, green: 0.020, blue: 0.030, alpha: 0.00).cgColor
    ] as CFArray
    let botGrad = CGGradient(colorsSpace: cs, colors: botVigColors, locations: [0.0, 1.0])!
    ctx.drawLinearGradient(
        botGrad,
        start: CGPoint(x: 0, y: 0),
        end: CGPoint(x: 0, y: 150),
        options: []
    )

    // Upper-left editorial typography block placed cleanly above the fireplace mantel & candles (~y=770px)
    let leftX: CGFloat = 96

    // Top-left frosted platform pill
    let pillFont = NSFont(name: "PingFangSC-Semibold", size: 23) ?? NSFont.systemFont(ofSize: 23, weight: .semibold)
    let pillW = ceil(measureText(badge, font: pillFont, kern: 1.4).width) + 60
    drawPill(
        in: ctx,
        rect: CGRect(x: leftX, y: 1272, width: pillW, height: 54),
        fill: NSColor(calibratedRed: 0.020, green: 0.094, blue: 0.110, alpha: 0.80),
        border: NSColor(calibratedRed: 0.965, green: 0.843, blue: 0.533, alpha: 0.82),
        borderWidth: 2.0,
        text: badge,
        font: pillFont,
        textColor: NSColor(calibratedRed: 1.000, green: 0.969, blue: 0.894, alpha: 1.0),
        kern: 1.4
    )

    // Sculpted metallic champagne-gold hero title
    let titleFont = NSFont(name: "PingFangSC-Semibold", size: 132) ?? NSFont.boldSystemFont(ofSize: 132)
    drawMetallicLeftText(
        in: ctx,
        text: "合成圣诞树",
        x: 92,
        baselineY: 1084,
        font: titleFont,
        kern: 9.0
    )

    // English sub-brand lockup
    let enFont = NSFont(name: "AvenirNext-DemiBold", size: 23) ?? NSFont.systemFont(ofSize: 23, weight: .semibold)
    drawLeftText(
        in: ctx,
        text: "MERGE CHRISTMAS TREE",
        x: 98,
        baselineY: 1024,
        font: enFont,
        color: NSColor(calibratedRed: 0.957, green: 0.835, blue: 0.553, alpha: 0.92),
        kern: 6.0,
        shadowBlur: 12,
        shadowAlpha: 0.86
    )

    // 4-point champagne-gold star glint + tapered hairline divider
    drawFourPointStar(
        in: ctx,
        center: CGPoint(x: 106, y: 992),
        radius: 9.5,
        color: NSColor(calibratedRed: 0.996, green: 0.933, blue: 0.725, alpha: 0.96)
    )
    let divColors = [
        NSColor(calibratedRed: 0.965, green: 0.843, blue: 0.533, alpha: 0.92).cgColor,
        NSColor(calibratedRed: 0.965, green: 0.843, blue: 0.533, alpha: 0.55).cgColor,
        NSColor(calibratedRed: 0.965, green: 0.843, blue: 0.533, alpha: 0.00).cgColor
    ] as CFArray
    let divGrad = CGGradient(colorsSpace: cs, colors: divColors, locations: [0.0, 0.52, 1.0])!
    ctx.saveGState()
    ctx.clip(to: CGRect(x: 126, y: 990.5, width: 560, height: 2.5))
    ctx.drawLinearGradient(
        divGrad,
        start: CGPoint(x: 126, y: 991.75),
        end: CGPoint(x: 686, y: 991.75),
        options: []
    )
    ctx.restoreGState()

    // Crisp 1-line tagline above the mantel
    let subFont = NSFont(name: "PingFangSC-Medium", size: taglineSize) ?? NSFont.systemFont(ofSize: taglineSize, weight: .medium)
    drawLeftText(
        in: ctx,
        text: tagline,
        x: leftX,
        baselineY: 918,
        font: subFont,
        color: NSColor(calibratedRed: 1.0, green: 0.969, blue: 0.886, alpha: 0.98),
        kern: 1.6,
        shadowBlur: 18,
        shadowAlpha: 0.92
    )

    // Subtle bottom-left footnote cleanly over the dark herringbone floor
    let footFont = NSFont(name: "PingFangSC-Regular", size: 21) ?? NSFont.systemFont(ofSize: 21, weight: .regular)
    drawLeftText(
        in: ctx,
        text: footnote,
        x: leftX,
        baselineY: 72,
        font: footFont,
        color: NSColor(calibratedRed: 0.863, green: 0.914, blue: 0.925, alpha: 0.86),
        kern: 1.1,
        shadowBlur: 12,
        shadowAlpha: 0.86
    )

    return ctx
}

func buildLandscapePoster(srcPath: String, outPath: String) throws {
    let ctx = try makeHeroCover(
        srcPath: srcPath, badge: "PICO OS 6 · 原生全屋混合现实", scrimStartRadius: 100,
        tagline: "把你的真实房间，一秒变成圣诞魔法奇境", taglineSize: 36,
        footnote: "裸手手势与手柄全兼容 · 无需扫描开箱即用"
    )

    // Single sleek row of 3 compact frosted feature chips (clear breathing gap above the candles)
    let chipFont = NSFont(name: "PingFangSC-Medium", size: 21) ?? NSFont.systemFont(ofSize: 21, weight: .medium)
    let chipFill = NSColor(calibratedRed: 0.020, green: 0.086, blue: 0.118, alpha: 0.74)
    let chipBorder = NSColor(calibratedRed: 0.965, green: 0.843, blue: 0.533, alpha: 0.58)
    let chipTextColor = NSColor(calibratedRed: 0.957, green: 0.973, blue: 0.973, alpha: 0.98)
    let chipLabels = ["双手空间炼金", "37 元素 56 配方", "零配置全屋 MR"]
    var cursorX: CGFloat = 96
    for chipLabel in chipLabels {
        let chipW = ceil(measureText(chipLabel, font: chipFont, kern: 0.9).width) + 40
        drawPill(
            in: ctx,
            rect: CGRect(x: cursorX, y: 838, width: chipW, height: 46),
            fill: chipFill,
            border: chipBorder,
            borderWidth: 1.6,
            text: chipLabel,
            font: chipFont,
            textColor: chipTextColor,
            kern: 0.9
        )
        cursorX += chipW + 14
    }

    guard let outImg = ctx.makeImage() else { throw PackError(description: "Landscape makeImage failed") }
    let bytes = try saveJPEG(outImg, to: outPath, maxBytes: 5 * 1024 * 1024, initialQuality: 0.92)
    print(String(format: "OK landscape: %@ (2560x1440, %.2f MB)", outPath, Double(bytes) / 1_048_576.0))
}

func buildVideoCover(srcPath: String, outPath: String) throws {
    let ctx = try makeHeroCover(
        srcPath: srcPath, badge: "官方商店宣传片 · 1080p 60fps · 38.5s", scrimStartRadius: 0,
        tagline: "双手炼金 · 自由摆放 · 抓抛生灵 · 全屋 MR 实景", taglineSize: 34,
        footnote: "Blender 3D CG × PICO OS 6 多房型实机实景混剪"
    )

    let play = "▶  观看 38.5s 旗舰宣传片"
    let font = NSFont(name: "PingFangSC-Semibold", size: 24) ?? NSFont.systemFont(ofSize: 24, weight: .semibold)
    let width = ceil(measureText(play, font: font, kern: 1.4).width) + 60
    drawPill(
        in: ctx,
        rect: CGRect(x: 96, y: 834, width: width, height: 54),
        fill: NSColor(calibratedRed: 0.020, green: 0.094, blue: 0.110, alpha: 0.80),
        border: NSColor(calibratedRed: 0.965, green: 0.843, blue: 0.533, alpha: 0.92),
        borderWidth: 2.0,
        text: play,
        font: font,
        textColor: NSColor(calibratedRed: 1.000, green: 0.969, blue: 0.894, alpha: 1.0)
    )

    guard let outImg = ctx.makeImage() else { throw PackError(description: "Video cover makeImage failed") }
    let bytes = try saveJPEG(outImg, to: outPath, maxBytes: 5 * 1024 * 1024, initialQuality: 0.92)
    print(String(format: "OK video_cover: %@ (2560x1440, %.2f MB)", outPath, Double(bytes) / 1_048_576.0))
}

struct DetailCard {
    let src: String
    let dst: String
    let tag: String
    let title: String
    let subtitle: String
}

func buildCaptionedDetailImage(_ card: DetailCard) throws {
    let w = 2560, h = 1440
    let raw = try loadCGImage(card.src)
    let scaled = try lanczosScale(raw, targetWidth: w, targetHeight: h)
    let ctx = try makeRGBContext(width: w, height: h)
    let cs = CGColorSpace(name: CGColorSpace.sRGB)!

    ctx.draw(scaled, in: CGRect(x: 0, y: 0, width: w, height: h))

    // Subtle bottom dark-emerald gradient scrim for high-contrast store-card legibility
    let botColors = [
        NSColor(calibratedRed: 0.02, green: 0.07, blue: 0.06, alpha: 0.84).cgColor,
        NSColor(calibratedRed: 0.02, green: 0.07, blue: 0.06, alpha: 0.52).cgColor,
        NSColor(calibratedRed: 0.02, green: 0.07, blue: 0.06, alpha: 0.0).cgColor
    ] as CFArray
    let botGrad = CGGradient(colorsSpace: cs, colors: botColors, locations: [0.0, 0.52, 1.0])!
    ctx.drawLinearGradient(botGrad, start: CGPoint(x: 0, y: 0), end: CGPoint(x: 0, y: 390), options: [])

    // Subtle corner top-right scrim behind brand pill
    let topColors = [
        NSColor(calibratedRed: 0.02, green: 0.06, blue: 0.05, alpha: 0.34).cgColor,
        NSColor(calibratedRed: 0.02, green: 0.06, blue: 0.05, alpha: 0.0).cgColor
    ] as CFArray
    let topGrad = CGGradient(colorsSpace: cs, colors: topColors, locations: [0.0, 1.0])!
    ctx.drawLinearGradient(topGrad, start: CGPoint(x: 0, y: CGFloat(h)), end: CGPoint(x: 0, y: CGFloat(h) - 180), options: [])

    // Top-right unified brand mark pill
    let brandFont = NSFont(name: "PingFangSC-Semibold", size: 24) ?? NSFont.systemFont(ofSize: 24, weight: .semibold)
    let brandText = "合成圣诞树 · PICO OS 6 MR"
    let brandW = ceil(measureText(brandText, font: brandFont, kern: 1.2).width) + 64
    drawPill(
        in: ctx,
        rect: CGRect(x: CGFloat(w) - 72 - brandW, y: CGFloat(h) - 108, width: brandW, height: 54),
        fill: NSColor(calibratedRed: 0.04, green: 0.14, blue: 0.11, alpha: 0.76),
        border: NSColor(calibratedRed: 0.96, green: 0.84, blue: 0.52, alpha: 0.68),
        borderWidth: 1.8,
        text: brandText,
        font: brandFont,
        textColor: NSColor(calibratedRed: 0.99, green: 0.96, blue: 0.88, alpha: 0.96),
        kern: 1.2
    )

    // Bottom-left luxury editorial stack: gold-bordered tag pill -> headline -> 1-line subtitle
    let leftX: CGFloat = 88
    let tagFont = NSFont(name: "PingFangSC-Semibold", size: 26) ?? NSFont.systemFont(ofSize: 26, weight: .semibold)
    let tagW = ceil(measureText(card.tag, font: tagFont, kern: 1.5).width) + 58
    drawPill(
        in: ctx,
        rect: CGRect(x: leftX, y: 204, width: tagW, height: 52),
        fill: NSColor(calibratedRed: 0.05, green: 0.18, blue: 0.14, alpha: 0.86),
        border: NSColor(calibratedRed: 0.96, green: 0.84, blue: 0.52, alpha: 0.85),
        borderWidth: 2.0,
        text: card.tag,
        font: tagFont,
        textColor: NSColor(calibratedRed: 0.99, green: 0.93, blue: 0.74, alpha: 1.0),
        kern: 1.5
    )

    // Subtle vertical champagne-gold accent bar alongside title + subtitle
    let barRect = CGRect(x: leftX, y: 62, width: 6, height: 114)
    let barPath = CGPath(roundedRect: barRect, cornerWidth: 3, cornerHeight: 3, transform: nil)
    ctx.saveGState()
    ctx.setShadow(offset: .zero, blur: 10, color: NSColor(calibratedRed: 0.98, green: 0.80, blue: 0.36, alpha: 0.55).cgColor)
    ctx.addPath(barPath)
    ctx.setFillColor(NSColor(calibratedRed: 0.97, green: 0.84, blue: 0.50, alpha: 0.95).cgColor)
    ctx.fillPath()
    ctx.restoreGState()

    let titleFont = NSFont(name: "PingFangSC-Semibold", size: 58) ?? NSFont.boldSystemFont(ofSize: 58)
    drawLeftText(
        in: ctx,
        text: card.title,
        x: leftX + 28,
        baselineY: 114,
        font: titleFont,
        color: NSColor(calibratedRed: 1.0, green: 0.97, blue: 0.88, alpha: 1.0),
        kern: 2.2,
        shadowBlur: 20,
        shadowAlpha: 0.88,
        glowColor: NSColor(calibratedRed: 0.98, green: 0.78, blue: 0.34, alpha: 0.36)
    )

    let subFont = NSFont(name: "PingFangSC-Medium", size: 31) ?? NSFont.systemFont(ofSize: 31, weight: .medium)
    drawLeftText(
        in: ctx,
        text: card.subtitle,
        x: leftX + 28,
        baselineY: 60,
        font: subFont,
        color: NSColor(calibratedRed: 0.95, green: 0.97, blue: 0.96, alpha: 0.95),
        kern: 1.0,
        shadowBlur: 14,
        shadowAlpha: 0.90
    )

    guard let outImg = ctx.makeImage() else { throw PackError(description: "Detail makeImage failed for \(card.dst)") }
    let bytes = try saveJPEG(outImg, to: card.dst, maxBytes: 5 * 1024 * 1024, initialQuality: 0.92)
    print(String(format: "OK detail: %@ (2560x1440, %.2f MB)", card.dst, Double(bytes) / 1_048_576.0))
}

do {
    let root = FileManager.default.currentDirectoryPath
    let outDir = "\(root)/vibelab/assets"
    var iconSrc = "\(root)/docs/showcase/store_icon_hero.png"
    var posterSrc = "\(root)/docs/showcase/store_poster_bg.png"
    let args = Array(CommandLine.arguments.dropFirst())
    if let idx = args.firstIndex(of: "--icon-src"), idx + 1 < args.count {
        iconSrc = args[idx + 1]
    }
    if let idx = args.firstIndex(of: "--poster-src"), idx + 1 < args.count {
        posterSrc = args[idx + 1]
    }

    try buildFullBleedSquareIcon(
        srcPath: iconSrc,
        outPath: "\(outDir)/icon_1024x1024.jpg"
    )
    try buildLandscapePoster(
        srcPath: posterSrc,
        outPath: "\(outDir)/cover_landscape_2560x1440.jpg"
    )
    try buildVideoCover(
        srcPath: posterSrc,
        outPath: "\(outDir)/trailer_cover_2560x1440.jpg"
    )

    let cards: [DetailCard] = [
        DetailCard(
            src: "\(root)/session-output-ab-clean-20261220-053620/qa_after_night.png",
            dst: "\(outDir)/detail_01_fullroom_night.jpg",
            tag: "01 · 零配置全屋 MR",
            title: "真实客厅 · 一秒合成圣诞奇境",
            subtitle: "无需繁琐扫描，壁炉、圣诞树、拉花与生灵自动适配真实空间"
        ),
        DetailCard(
            src: "\(root)/session-output-ab-clean-20261220-053620/qa_after_day.png",
            dst: "\(outDir)/detail_02_fullroom_day.jpg",
            tag: "02 · 多房型日夜自适应",
            title: "客厅卧室展厅 · 开箱即用透视通透",
            subtitle: "自动感知桌台、地面与墙面，日间强光下画面依然清晰自然"
        ),
        DetailCard(
            src: "\(root)/docs/showcase/05_hero_closeup.png",
            dst: "\(outDir)/detail_03_fireplace_realtime.jpg",
            tag: "03 · 动态流火与暖冬光影",
            title: "16 帧流火壁炉 · 点亮全屋暖冬氛围",
            subtitle: "开放式砖砌壁炉搭配跃动流火、四支摇曳烛火与柔和暖光"
        ),
        DetailCard(
            src: "\(root)/tools/trailer_cg/renders/shot_1_alchemy/frame_0060.png",
            dst: "\(outDir)/detail_04_two_hand_alchemy.jpg",
            tag: "04 · 双手空间炼金",
            title: "双手合球合成 · 37 种圣诞魔法元素",
            subtitle: "从冰雪、松木、暖火、星光出发，自由探索 56 条惊喜炼金配方"
        ),
        DetailCard(
            src: "\(root)/tools/trailer_cg/renders/shot_3_fox_throw/frame_0078.png",
            dst: "\(outDir)/detail_05_fox_throw_interaction.jpg",
            tag: "05 · 鲜活生灵互动",
            title: "掌心抓起扑腾 · 甩手抛飞 Q 弹回弹",
            subtitle: "北极狐、企鹅、驯鹿等 6 种骨骼生灵，在真实地板自由漫步互动"
        ),
        DetailCard(
            src: "\(root)/tools/trailer_cg/renders/shot_4_dressup_sleigh/frame_0022.png",
            dst: "\(outDir)/detail_06_reindeer_dressup.jpg",
            tag: "06 · 小饰品自由装扮",
            title: "亲手戴圣诞帽 · 为壁炉圣诞树挂袜",
            subtitle: "合成绒面圣诞帽、迷你圣诞袜与金铃铛，实时磁吸装扮爱宠与家具"
        ),
        DetailCard(
            src: "\(root)/tools/trailer_cg/renders/shot_4_dressup_sleigh/frame_0115.png",
            dst: "\(outDir)/detail_07_sleigh_grand_finale.jpg",
            tag: "07 · 全屋圣诞奇迹",
            title: "驯鹿雪橇环屋飞翔 · 一键 30s 奇境",
            subtitle: "全屋飘雪、极光星尘与独立沙盒演示，手势、手柄与单指针全兼容"
        ),
    ]
    for card in cards {
        try buildCaptionedDetailImage(card)
    }
    print("ALL VIBELAB VISUAL ASSETS BUILT SUCCESSFULLY.")
} catch {
    fputs("ERROR: \(error)\n", stderr)
    exit(1)
}
