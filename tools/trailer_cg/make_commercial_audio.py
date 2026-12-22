#!/usr/bin/env python3
"""Build the V8 Christmas Genesis Lab commercial trailer stereo master using Python and macOS audio tools."""

import argparse
from array import array
import math
from pathlib import Path
import random
import subprocess
import sys
import tempfile
import wave

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parents[1] / "app/src/main/assets/audio"
WALTZ = ASSETS / "bgm_christmas_waltz.m4a"
STUDIO_SCORE = HERE.parent / "showcase/studio_trailer_score.m4a"
DEFAULT_OUTPUT = Path("/tmp/christmas_commercial_trailer_build/commercial_trailer_audio.wav")
RATE = 44100

# Output seconds, asset, linear gain, equal-power pan.
CUES = (
    # Hero opening
    (0.30, "sfx_snowfall.wav", 0.34, 0.00),
    (3.25, "sfx_aurora.wav", 0.30, 0.00),
    # Two-hand alchemy
    (4.35, "sfx_pickup.wav", 0.46, -0.22),
    (4.55, "sfx_pickup.wav", 0.46, 0.22),
    (5.85, "sfx_combine.wav", 0.58, 0.00),
    (6.40, "sfx_discover.wav", 0.70, 0.00),
    (6.85, "sfx_fireplace.wav", 0.52, -0.25),
    (7.35, "sfx_place_tree.wav", 0.54, 0.28),
    # Fireplace and gift box
    (9.68, "sfx_pickup.wav", 0.52, -0.24),
    (10.10, "sfx_fireplace.wav", 0.46, -0.18),
    (12.00, "sfx_place_table.wav", 0.62, -0.10),
    (12.15, "sfx_creature_cheer.wav", 0.36, 0.24),
    (12.78, "sfx_pickup.wav", 0.48, 0.05),
    (13.52, "sfx_gift_open.wav", 0.54, 0.14),
    # Arctic fox wiggle, launch, bounce and jump
    (14.35, "sfx_pickup.wav", 0.48, -0.18),
    (14.95, "sfx_creature_cheer.wav", 0.56, -0.12),
    (16.48, "sfx_combine.wav", 0.56, -0.05),
    (17.96, "sfx_place_table.wav", 0.52, 0.24),
    (18.20, "sfx_creature_cheer.wav", 0.62, 0.26),
    (18.88, "sfx_creature_cheer.wav", 0.44, 0.16),
    # Hat and mantel stocking
    (19.72, "sfx_pickup.wav", 0.46, 0.08),
    (20.38, "sfx_discover.wav", 0.62, 0.05),
    (20.58, "sfx_creature_cheer.wav", 0.46, 0.00),
    (21.15, "sfx_pickup.wav", 0.46, -0.14),
    (21.79, "sfx_discover.wav", 0.62, -0.16),
    (21.95, "sfx_fireplace.wav", 0.34, -0.20),
    # Three rooms
    (22.60, "sfx_snowfall.wav", 0.42, 0.00),
    (24.90, "sfx_fireplace.wav", 0.44, -0.18),
    (27.30, "sfx_aurora.wav", 0.48, 0.00),
    # Flying sleigh
    (29.85, "sfx_aurora.wav", 0.50, 0.00),
    (31.10, "sfx_miracle_finale.wav", 0.76, 0.00),
    # Store lockup
    (33.55, "sfx_discover.wav", 0.52, 0.00),
    (35.40, "sfx_snowfall.wav", 0.28, 0.00),
)


def read_pcm(path, limit=None):
    with wave.open(str(path), "rb") as src:
        channels, width, rate, frames = src.getparams()[:4]
        if channels not in (1, 2) or (width, rate) != (2, RATE) or src.getcomptype() != "NONE":
            raise wave.Error("expected mono or stereo PCM16 at 44100 Hz")
        count = frames if limit is None else min(limit, frames)
        data = array("h", src.readframes(count))
    if not count or len(data) != count * channels:
        raise ValueError(f"Empty or incomplete audio in {path}")
    if sys.byteorder != "little":
        data.byteswap()
    return tuple(data[c::channels] for c in range(channels))


def read_music(path, count):
    if path.suffix.lower() in (".wav", ".wave"):
        try:
            return read_pcm(path, count)
        except (wave.Error, EOFError):
            pass
    with tempfile.TemporaryDirectory() as scratch:
        wav = Path(scratch) / "music.wav"
        subprocess.run(["/usr/bin/afconvert", "-f", "WAVE", "-d", "LEI16@44100",
                        "-c", "2", str(path), str(wav)], check=True)
        return read_pcm(wav, count)


def smooth(x):
    x = max(0.0, min(1.0, x))
    return x * x * (3 - 2 * x)


def music_bed(waltz_path, score_path, count, gain):
    left, right = [0.0] * count, [0.0] * count
    gain /= 32768.0
    start, end = round(3.50 * RATE), round(4.70 * RATE)
    step = math.pi / (2 * (end - start))
    coda, finish = round(34.60 * RATE), round(38.50 * RATE)
    source = round(6.50 * RATE)
    waltz = read_music(waltz_path, source + finish - coda)
    for i in range(min(count, end, len(waltz[0]))):
        level = 2.0 * gain
        if i >= start:
            level *= math.cos((i - start) * step)
        left[i] = waltz[0][i] * level
        right[i] = waltz[-1][i] * level

    # Score frame zero enters at the start of the crossfade.
    if count > start:
        score = read_music(score_path, min(count, finish) - start)
        t0, t1 = round(6.50 * RATE), round(8.80 * RATE)
        for j in range(len(score[0])):
            level = gain
            if j < t1:
                level *= 1.0 + 1.4 * (1.0 - smooth((j - t0) / (t1 - t0)))
            if j < end - start:
                level *= math.sin(j * step)
            left[start + j] += score[0][j] * level
            right[start + j] += score[-1][j] * level

    # Bring back the waltz chords under the end card as the orchestra dies away.
    for i in range(coda, min(count, finish, coda + len(waltz[0]) - source)):
        j = source + i - coda
        level = 0.36 * gain * smooth((i - coda) / (1.1 * RATE)) * smooth((finish - i) / (0.85 * RATE))
        left[i] += waltz[0][j] * level
        right[i] += waltz[-1][j] * level
    return left, right


def add_effects(left, right, gain):
    cache = {}
    for offset, name, level, pan in CUES:
        start = round(offset * RATE)
        if start >= len(left):
            continue
        if name not in cache:
            cache[name], = read_pcm(ASSETS / name)
        samples = cache[name]
        gl = level * gain * math.sqrt(1 - pan) / 32768
        gr = level * gain * math.sqrt(1 + pan) / 32768
        for j in range(min(len(samples), len(left) - start)):
            left[start + j] += samples[j] * gl
            right[start + j] += samples[j] * gr


def master(left, right):
    count = len(left)
    # Cross-fed, damped reflections tie the app cues to the orchestral stereo field.
    wet = 0.025
    for ms, weight, damping, offset in ((67, .34, .38, 149), (113, .29, .31, -211),
                                        (179, .22, .23, 307), (293, .15, .18, -389)):
        dl = round(ms * RATE / 1000)
        dr = dl + offset
        amount = wet * weight
        l = r = 0.0
        for i in range(max(dl, dr), count):
            l += damping * (right[i - dl] - l)
            r += damping * (left[i - dr] - r)
            left[i] += amount * l
            right[i] += amount * r

    rise, fall = round(0.30 * RATE), round(0.65 * RATE)
    tanh = math.tanh
    for i in range(count):
        level = 0.72
        if i < rise:
            level *= smooth(i / rise)
        if i >= count - fall:
            level *= smooth((count - 1 - i) / fall)
        left[i] = tanh(level * left[i])
        right[i] = tanh(level * right[i])

    peak = max(max(map(abs, left)), max(map(abs, right)))
    if not peak or left == right:
        raise ValueError("No stereo signal before dither. Check the music and gains.")
    scale = (32768 * 10 ** (-1.5 / 20) - 1) / peak
    rand = random.Random(1225).random
    pcm = array("h")
    append = pcm.append
    energy = side = 0
    seconds = [0] * ((count + RATE - 1) // RATE)
    for i, (l, r) in enumerate(zip(left, right)):
        a = round(l * scale + rand() - rand())
        b = round(r * scale + rand() - rand())
        append(a)
        append(b)
        power = a * a + b * b
        energy += power
        seconds[i // RATE] += power
        side += (a - b) ** 2

    peak = max(map(abs, pcm)) / 32768
    rms_db = 10 * math.log10(energy / (2 * count * 32768 ** 2))
    side_rms = math.sqrt(side / count) / 32768
    if len(pcm) != 2 * count or not 0.15 < peak < 0.995 or rms_db <= -26 or side_rms <= 1e-4:
        raise ValueError(f"Master failed QC (peak {peak:.4f}, RMS {rms_db:.2f} dBFS, L-R RMS {side_rms:.6f})")
    # Exclude only the bins touching the two endpoints, including a fractional tail.
    interior = range(1, len(seconds) - 1)
    minimum = None
    if interior:
        quietest = min(interior, key=seconds.__getitem__)
        power = seconds[quietest] / (2 * RATE * 32768 ** 2)
        minimum = 10 * math.log10(power) if power else -math.inf
        if minimum <= -65:
            raise ValueError(f"Master failed QC at second {quietest} (RMS {minimum:.2f} dBFS)")
    if sys.byteorder != "little":
        pcm.byteswap()
    return pcm, 20 * math.log10(peak), rms_db, minimum, 20 * math.log10(side_rms)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--duration", type=float, default=38.50)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--waltz", type=Path, default=WALTZ)
    parser.add_argument("--score", type=Path, default=STUDIO_SCORE)
    parser.add_argument("--bgm-gain", type=float, default=0.90)
    parser.add_argument("--sfx-gain", type=float, default=0.74)
    parser.add_argument("--no-sfx", action="store_true")
    args = parser.parse_args()
    if not all(map(math.isfinite, (args.duration, args.bgm_gain, args.sfx_gain))):
        parser.error("Duration and gains must be finite")
    count = round(args.duration * RATE)
    if count < 2 or min(args.bgm_gain, args.sfx_gain) < 0:
        parser.error("Provide a positive duration and nonnegative gains")
    sources = [args.waltz, args.score] + [ASSETS / name for _, name, _, _ in CUES]
    if args.output.resolve() in {path.resolve() for path in sources}:
        parser.error("Output must differ from the audio sources")
    left, right = music_bed(args.waltz, args.score, count, args.bgm_gain)
    if not args.no_sfx:
        add_effects(left, right, args.sfx_gain)
    pcm, peak, rms, minimum, stereo = master(left, right)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(args.output), "wb") as out:
        out.setparams((2, 2, RATE, count, "NONE", "not compressed"))
        out.writeframes(pcm)
    minimum_db = "n/a" if minimum is None else f"{minimum:.2f} dBFS"
    print(f"WAV  {count} frames  {count / RATE:.6f} s  44100 Hz stereo PCM16  "
          f"peak {peak:.2f} dBFS  RMS {rms:.2f} dBFS  min-second RMS {minimum_db}  L-R {stereo:.2f} dB")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, wave.Error, subprocess.CalledProcessError) as exc:
        sys.exit(f"Audio failed: {exc}")
