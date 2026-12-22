#!/usr/bin/env python3
"""Bake upright, straight-alpha fire textures with NumPy and Pillow.

    uv run --with numpy --with pillow python3 tools/generate_fire_flipbook.py

The animation samples [0, 1) once. All heights in the renderer increase upward
from the bottom edge, so the first row of the PNG always contains the tip end.
"""

import argparse
from dataclasses import dataclass
from math import cos, sin, tau
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont


TEXTURES = Path(__file__).resolve().parents[1] / "app/src/main/assets/textures"
SOOT = "#141110"
FIRE = ("8E1002", "E63206", "FF6E0A", "FFB820", "FFE978", "FFFBE8")


def clamp(x):
    return np.clip(x, 0, 1)


def smooth(a, b, x):
    z = clamp((x - a) / (b - a))
    return z * z * (3 - 2 * z)


def mix(a, b, t):
    return a + (b - a) * t


def grid(size):
    axis = (np.arange(size, dtype=np.float32) + 0.5) / size
    return np.meshgrid(axis, 1 - axis)


def ramp(field, colors):
    """Interpolate the art-directed temperature stops in display RGB."""
    table = np.array([list(bytes.fromhex(color)) for color in colors], np.float32)
    p = clamp(field) * (len(table) - 1)
    i = np.minimum(p.astype(np.int32), len(table) - 2)
    return mix(table[i], table[i + 1], (p - i)[..., None])


def blur(field, radius):
    image = Image.fromarray(np.rint(255 * clamp(field)).astype(np.uint8))
    return np.asarray(image.filter(ImageFilter.GaussianBlur(radius))) / np.float32(255)


def rgba(rgb, alpha, margin, bottom, samples=1, flame=False):
    """Resolve supersamples, then guard every edge after glow and particles."""
    # Filter color separately so fully transparent texels retain their hue.
    if samples > 1:
        n = len(alpha) // samples
        shape = (n, samples, n, samples)
        rgb = rgb.reshape(*shape, 3).mean((1, 3))
        alpha = alpha.reshape(shape).mean((1, 3))
    n = len(alpha)
    x, y = grid(n)
    edge = n * np.minimum(np.minimum(x, 1 - x), 1 - y)
    alpha = alpha * smooth(margin, margin + 6, edge) * smooth(bottom, bottom + 5, n * y)
    if flame:
        # Bilinear filtering samples RGB outside the silhouette, even at A=0.
        crimson = np.array([142, 16, 2], np.float32)
        rgb = mix(crimson, rgb, smooth(0.04, 0.17, alpha)[..., None])
    pixels = np.dstack((rgb, clamp(alpha) * 255))
    return Image.fromarray(np.rint(pixels).astype(np.uint8))


# The lattice repeats vertically after exactly 'period' cells. Circular offsets
# evolve its cross-section as it rises, so advection and morphing both loop.
_angles = np.random.default_rng(817).uniform(0, tau, (256, 256))
_gx = np.cos(_angles).astype(np.float32)
_gy = np.sin(_angles).astype(np.float32)


def noise(x, y, t, fx, fy, period, seed):
    phase = tau * t + seed
    u = fx * x + 0.21 * cos(phase)
    v = fy * y - period * t + 0.15 * sin(phase)
    ix = np.floor(u).astype(np.int32)
    iy = np.floor(v).astype(np.int32)
    dx, dy = u - ix.astype(np.float32), v - iy.astype(np.float32)
    x0, x1 = (ix + seed * 31) % 256, (ix + 1 + seed * 31) % 256
    y0 = (iy % period + seed * 17) % 256
    y1 = ((iy + 1) % period + seed * 17) % 256

    def fade(z):
        return z ** 3 * (z * (6 * z - 15) + 10)

    def dot(i, j, a, b):
        return _gx[j, i] * a + _gy[j, i] * b

    sx = fade(dx)
    low = mix(dot(x0, y0, dx, dy), dot(x1, y0, dx - 1, dy), sx)
    high = mix(dot(x0, y1, dx, dy - 1), dot(x1, y1, dx - 1, dy - 1), sx)
    return 1.65 * mix(low, high, fade(dy))


def fbm(x, y, t, fx, fy, period, seed, octaves=4):
    field = 0.0
    for k in range(octaves):
        f = 2 ** k
        field += 0.49 ** k * noise(x, y, t, fx * f, fy * f, period * f, seed + k)
    return field


def vortex(u, v, cx, cy, radius, spin, aspect=1):
    """Backtrace the area-preserving twist of a Gaussian vortex."""
    dx, dy = u - cx, (v - cy) * aspect
    angle = spin * np.exp(-(dx * dx + dy * dy) / radius**2)
    c, s = np.cos(angle) - 1, np.sin(angle)
    return u + c * dx - s * dy, v + (s * dx + c * dy) / aspect


def fire_flow(x, y, t):
    u, v = x, y
    for cx, offset, spin, radius in (
        (0.29, 0.13, 2.15, 0.099), (0.48, 0.47, -1.9, 0.112),
        (0.70, 0.72, -2.4, 0.105), (0.57, 0.93, 2.3, 0.081),
    ):
        age = (t + offset) % 1
        cx += 0.048 * sin(tau * age + spin)
        strength = 0.76 * spin * sin(age * tau / 2) ** 2
        u, v = vortex(u, v, cx, 0.03 + age * 0.91, radius, strength, 0.82)

    # Curl of a stream function, (d psi/dy, -d psi/dx), has zero divergence.
    # The grid's first array axis points down, hence the negative y spacing.
    psi = (0.00165 * noise(x, y, t, 4.7, 4.2, 3, 1)
           + 0.00032 * noise(x, y, t, 10, 8, 6, 2)) * smooth(0, 0.45, y)
    dy, dx = np.gradient(psi, -1 / len(y), 1 / len(x))
    u, v = u + dy, v - dx
    # Smaller folds follow the large eddies. Stretch the high frequencies
    # vertically to keep streaks of burning gas coherent along their ascent.
    scale = 0.38 + 0.75 * smooth(0, 0.62, y)
    u = u + 0.073 * scale * fbm(u, v, t, 8.3, 4.3, 3, 4)
    v = v + 0.043 * scale * fbm(u, v, t, 9, 7.1, 5, 9)
    return u, v


def sparks(x, y, t):
    """Subpixel coals lifted by the draft, with short motion trails."""
    light = np.zeros_like(x)
    rng = np.random.default_rng(403)
    for origin, offset, size, drift in rng.random((16, 4)).tolist():
        age = (t + offset) % 1
        cy = 0.28 + age * 0.68
        cx = 0.16 + 0.68 * origin + (drift - 0.5) * age * 0.18
        cx += 0.018 * sin(tau * (age + origin))
        # Each coal only affects a tiny patch, including its diffuse halo.
        i, j = int((1 - cy) * len(y)), int(cx * len(x))
        box = np.s_[max(i - 48, 0):i + 48, max(j - 28, 0):j + 28]
        dy = y[box] - cy
        dx = x[box] - cx - dy * (0.44 * drift - 0.22)
        r2 = (dx / (0.0016 + 0.0017 * size))**2 + (dy / (0.003 + 0.007 * size))**2
        kernel = np.exp(-r2) + 0.13 * np.exp(-r2 * 0.13)
        light[box] = np.maximum(light[box], 1.18 * kernel * sin(age * tau / 2) ** 1.4)
    return clamp(light)


def hearth(t):
    t %= 1.0
    x, y = grid(512)
    u, v = fire_flow(x, y, t)
    # Individual gas jets emerging from the gaps between split logs.
    fuel = np.full_like(x, -10)
    for cx, width, height, phase, lean in (
        (0.228, 0.089, 0.46, 0.2, 0.054),
        (0.355, 0.107, 0.724, 2.3, -0.036),
        (0.495, 0.116, 0.795, 4.1, 0.042),
        (0.645, 0.103, 0.651, 1.5, -0.023),
        (0.764, 0.094, 0.485, 5.7, -0.042),
    ):
        wave = tau * (1.7 * v - t) + phase
        h = height + 0.064 * sin(tau * t + phase) + 0.027 * sin(2 * tau * t - phase)
        center = cx + lean * v + (0.010 + 0.051 * v) * np.sin(wave)
        transverse = np.abs((u - center) / width)
        jet = 1 - (np.maximum(v - 0.05, 0) / h)**1.04 - transverse**1.18
        fuel = np.maximum(fuel, jet)

    folds = fbm(u, v, t, 13, 6.3, 5, 14)
    grain = fbm(u, v, t, 28, 11, 8, 20, 3)
    ridges = np.exp(-5.8 * np.abs(1.05 * folds + 0.32 * grain))
    body = (fuel + (0.19 + 0.18 * y) * folds + 0.092 * grain
            + 0.072 * ridges - 0.45 * smooth(0.755, 0.985, y))
    base = smooth(0.02, 0.092, y + 0.028 * folds + 0.012 * grain - 0.013 * np.sin(24 * x + 1.9))
    coverage = smooth(-0.088, 0.142, body) * base
    heat = (0.146 + 0.548 * body + 0.084 * ridges + 0.135 * grain
            + 0.21 * folds + 0.053 * (1 - smooth(0.08, 0.45, y)))
    veins = fbm(u + 0.011 * folds, v, t, 24, 5.9, 4, 30)
    streaks = np.exp(-4.9 * np.abs(veins + 0.23 * grain))
    heat += (0.367 * veins + 0.216 * streaks) * smooth(-0.08, 0.72, body)

    # A second, cooler sheet shows through the gaps between jets.
    s = x + 0.41 * (u - x) + 0.023 * np.sin(17 * y - tau * t * 2) + 0.008 * folds
    back = fbm(s, y, t, 14.2, 4.05, 3, 35)
    ember = 0.61 - 1.12 * y - (np.abs(x - 0.5) / 0.38)**2.5 + 0.38 * back
    rear = smooth(-0.18, 0.36, ember) * base
    heat = np.maximum(heat, (0.15 + 0.425 * ember + 0.16 * back) * rear)
    heat += 0.064 * rear * coverage
    coverage = mix(coverage, 1, rear * 0.91)
    fine = fbm(0.48 * x + 0.52 * u, y, t, 42, 8.2, 6, 42, 3)
    heat += 0.106 * fine + 0.032 * np.sin(17 * veins + 2 * fine)
    heat = mix(heat, blur(heat, 1.8), 0.32)
    heat *= 0.405 + 0.595 * base
    heat *= 1 - 0.46 * smooth(0.51, 0.92, y)
    # A little scattered light outside the sharp combustion front.
    halo = 0.47 * blur(coverage, 4.6) + 0.26 * blur(coverage, 20)
    spark = sparks(x, y, t)
    alpha = 0.969 * np.maximum(mix(halo, 1, coverage), spark)
    temperature = np.maximum(heat, 0.82 * np.sqrt(spark))
    return rgba(ramp(temperature, FIRE), alpha, 6, 3, samples=2, flame=True)


def candle(t):
    t %= 1.0
    x, y = grid(256)
    a = tau * t
    length = 0.815 + 0.029 * sin(a - 0.6) + 0.014 * sin(3 * a + 1.8)
    height = (y - 0.047) / length
    h = clamp(height)
    # The wick anchors the foot. Each successive bend travels up the taper.
    center = (0.5 + 0.064 * h**1.8 * sin(a + 0.6)
              + 0.018 * h * np.sin(8 * h - 2 * a)
              + 0.011 * h**4 * np.sin(16 * h - 3 * a))
    radius = (0.233 + 0.005 * cos(2 * a)) * (1 - h)**1.18 * np.sqrt(1 - np.exp(-3.65 * h))
    dx = x - center
    edge = radius - np.abs(dx)
    lateral = dx / (radius + 0.005)
    flame = (smooth(-0.009, 0.014, edge) * smooth(0, 0.074, height)
             * smooth(1.015, 0.93, height))

    # A hot soot mantle around a cooler, narrow column of unburned wax vapour.
    heat = (1.035 - 0.705 * (lateral + 0.061)**2 - 0.76 * smooth(0.355, 1, h)
            - 0.57 * smooth(0.295, 0.034, h) + 0.024 * np.sin(15 * h - 2 * a))
    inner = 0.56 - 0.25 * np.sin(5.3 * h - 0.3 + 0.18 * sin(a))
    heat += 0.115 * np.exp(-((lateral - inner) / 0.215)**2) * smooth(0.79, 0.27, h)
    heat = mix(heat, 0.03, smooth(0.81, 1, h))
    colors = ("D82E04", "FF6A08", "FF9E1A", "FFD44A", "FFFCE8")
    rgb = ramp(heat, colors)
    cup = smooth(0.12, 0.054, h - 0.078 * clamp(lateral**2))
    blue = ramp(0.15 + 0.85 * smooth(0.01, 0.14, h), ("3A78FF", "68AEFF"))
    rgb = mix(rgb, blue, cup[..., None])
    wick = (dx - 0.008 * np.sin(13 * h)) / (0.015 + 0.050 * smooth(0.23, 0.01, h))
    hollow = np.exp(-wick**2 * (1.45 + 3 * h)) * smooth(0.258, 0.15, h)
    rgb = mix(rgb, np.array([92, 38, 8]), hollow[..., None])

    # Keep the fringe warm even where the cool cup meets the surrounding air.
    rim = smooth(-0.025, 0.002, edge) * smooth(-0.018, 0.035, height) * smooth(1.04, 0.95, height)
    rgb = mix(np.array([180, 39, 4]), rgb, rim[..., None])
    glow = 0.60 * blur(flame, 5) + 0.32 * blur(flame, 15)
    alpha = 0.965 * mix(glow, 1, flame) * (1 - 0.28 * hollow - 0.30 * cup)
    return rgba(rgb, alpha, 6, 4, samples=2, flame=True)


def smoke(t):
    t %= 1.0
    x, y = grid(128)
    # A slowly rising draft entrains air and fans into two translucent folds.
    u = x + (0.015 + 0.068 * y) * fbm(x, y, t, 5.3, 6.7, 2, 51, 3)
    v = y + 0.037 * fbm(u, y, t, 5.6, 7.7, 2, 54, 3)
    for cx, cy, size, spin in ((0.557, 0.405, 0.116, -2.05), (0.461, 0.622, 0.15, 2.35)):
        u, v = vortex(u, v, cx, cy + 0.015 * sin(tau * t + spin), size, spin)
    drift = 0.051 * np.sin(11.7 * v - 2.5) + 0.01 * np.sin(20 * v - tau * t)
    width = 0.019 + 0.103 * v
    d = (u - 0.48 - drift) / np.maximum(0.03, width)
    wisp = np.exp(-1.1 * d**2) + 0.6 * np.exp(-9 * (d + 1.18)**2)
    wisp += 0.53 * np.exp(-((u - 0.54 + 1.30 * drift) / 0.071)**2)
    billow = fbm(u, v, t, 7.5, 9.5, 2, 60, 3)
    density = wisp * (0.8 + 0.42 * billow) * smooth(0.095, 0.275, y) * smooth(0.92, 0.60, y)
    density = blur(density * 0.75, 1.30)
    shade = 0.40 + 0.42 * (1 - y) + 0.18 * billow + 0.21 * density
    rgb = ramp(shade, ("3A312C", "5E5048"))
    return rgba(rgb, 0.274 * density / density.max(), 8, 8)


@dataclass(frozen=True)
class Flipbook:
    name: str
    render: Callable[[float], Image.Image]
    count: int
    size: int
    margin: int
    bottom: int
    opacity: tuple[float, float]
    columns: int

    def path(self, index):
        return TEXTURES / f"fire_{self.name}_{index:02d}.png"


BOOKS = (
    Flipbook("hearth", hearth, 16, 256, 6, 3, (0.88, 0.99), 4),
    Flipbook("candle", candle, 12, 128, 6, 4, (0.90, 0.98), 6),
    Flipbook("smoke", smoke, 4, 128, 8, 8, (0.22, 0.32), 4),
)


def verify(book, frames):
    """Measure the seam against the other steps, excluding it from the mean."""
    n, m = book.size, book.margin
    assert len(frames) == book.count, book.name
    for i, frame in enumerate(frames):
        label = book.path(i).name
        assert frame.mode == "RGBA" and frame.size == (n, n), label
        pixels = np.asarray(frame)
        alpha = pixels[..., 3]
        assert not (alpha[:m].any() or alpha[-book.bottom:].any()
                    or alpha[:, :m].any() or alpha[:, -m:].any()), f"{label} border"
        low, high = book.opacity
        assert low <= alpha.max() / 255 <= high, f"{label} peak alpha"
        if book.name != "smoke":
            core = alpha[n // 2:9 * n // 10, n // 4:3 * n // 4]
            assert core.max() / 255 >= low, f"{label} core alpha"
            assert np.all(pixels[alpha <= 10, :3] == (142, 16, 2)), f"{label} fringe"
            assert alpha[n // 2:].sum() > alpha[:n // 2].sum(), f"{label} orientation"

    data = np.asarray(frames, dtype=np.float32)
    opacity = data[..., 3:]
    background = np.array(list(bytes.fromhex(SOOT[1:])), np.float32)
    composite = mix(background, data[..., :3], opacity / 255)
    ratios = []
    for label, values in (("RGBA", data), ("alpha", opacity), ("visible", composite)):
        steps = np.abs(np.diff(values, axis=0)).mean(axis=(1, 2, 3))
        wrap = np.abs(values[-1] - values[0]).mean()
        assert steps.min() > 0 and 0 < wrap <= 1.35 * steps.mean(), (
            f"{book.name} {label} wrap {wrap:.3f}, mean step {steps.mean():.3f}"
        )
        ratios.append(f"{label} {wrap / steps.mean():.3f}x")
    print(f"{book.name}: {book.count} frames, {n}x{n} RGBA, peak alpha "
          f"{opacity.max() / 255:.3f}, wrap / mean step {', '.join(ratios)}", flush=True)


def contact_sheet(sequences):
    """Full-color frames over soot, with unscaled alpha values in index order."""
    pad, width, top = 80, 2048, 160
    heights = {}
    for book in BOOKS:
        rows = book.count // book.columns
        cell = width // book.columns
        strip = min(240, width // book.count - 8)
        heights[book] = 80 + rows * (cell + 18) + 62 + strip + 74
    sheet = Image.new("RGB", (width + 2 * pad, top + sum(heights.values())), SOOT)
    draw = ImageDraw.Draw(sheet)
    cream, gold, muted = "#FFF3DC", "#FFB557", "#C2ACA0"

    def label(x, y, text, size, fill, anchor="lm"):
        draw.text((x, y), text, fill, font=ImageFont.load_default(size=size), anchor=anchor)

    label(pad, 81, "Fire flipbooks", 63, cream)
    label(pad + width, 86, "STRAIGHT RGBA    /    BACKGROUND  #141110", 24, muted, "rm")
    y = top
    for book in BOOKS:
        frames = sequences[book]
        draw.line((pad, y, pad + width, y), fill="#594136", width=2)
        label(pad, y + 46, book.name.title(), 40, gold)
        details = f"{book.count:02d} FRAMES     /     {book.size} x {book.size} PX"
        label(pad + width, y + 46, details, 24, muted, "rm")
        cell = width // book.columns
        size = cell - 32
        for i, frame in enumerate(frames):
            row, col = divmod(i, book.columns)
            cx = pad + col * cell + cell // 2
            cy = y + 80 + row * (cell + 18)
            tile = frame.resize((size, size), Image.Resampling.LANCZOS)
            sheet.paste(tile, (cx - size // 2, cy), tile)
            label(cx, cy + size + 20, f"{i:02d}", 23, muted, "mm")

        strip_y = y + 80 + (book.count // book.columns) * (cell + 18)
        label(pad, strip_y + 26, "ALPHA", 23, gold)
        strip_size = min(240, width // book.count - 8)
        for i, frame in enumerate(frames):
            cx = pad + (2 * i + 1) * width // (2 * book.count)
            mask = frame.getchannel("A").resize((strip_size, strip_size), Image.Resampling.LANCZOS)
            sheet.paste(mask, (cx - strip_size // 2, strip_y + 62))
            label(cx, strip_y + 84 + strip_size, f"{i:02d}", 18, muted, "mm")
        y += heights[book]
    return sheet


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--contact-sheet", type=Path, metavar="PATH",
                        help="also write a labeled RGB and alpha QA sheet as PNG")
    args = parser.parse_args()
    sequences = {}
    for book in BOOKS:
        frames = [book.render(i / book.count) for i in range(book.count)]
        verify(book, frames)
        sequences[book] = frames

    TEXTURES.mkdir(parents=True, exist_ok=True)
    for book, frames in sequences.items():
        for i, frame in enumerate(frames):
            frame.save(book.path(i))
    print(f"Wrote {sum(map(len, sequences.values()))} PNGs to {TEXTURES}")
    if args.contact_sheet is not None:
        contact_sheet(sequences).save(args.contact_sheet, format="PNG")
        print(f"Wrote contact sheet to {args.contact_sheet}")


if __name__ == "__main__":
    main()
