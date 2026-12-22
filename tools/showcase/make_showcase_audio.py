#!/usr/bin/env python3
"""Build the Christmas Genesis Lab stereo master using only Python and macOS audio tools."""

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
STUDIO_SCORE = HERE / "studio_trailer_score.m4a"
MUSIC_BOX = ASSETS / "bgm_christmas_musicbox.wav"
DEFAULT_BGM = STUDIO_SCORE if STUDIO_SCORE.is_file() else MUSIC_BOX
RATE = 44100

# Seconds from demo onset (raw 5.10s -> output 1.60s), asset, linear gain, equal-power pan.
CUES = (
    # Night living room, Act 1A
    (0.40, "sfx_combine.wav", 0.40, 0.0),
    (0.75, "sfx_place_table.wav", 0.46, 0.05),
    (1.70, "sfx_combine.wav", 0.28, -0.10),
    (2.10, "sfx_place_table.wav", 0.42, -0.18),
    (3.20, "sfx_place_table.wav", 0.36, 0.22),
    (4.00, "sfx_creature_cheer.wav", 0.46, -0.24),
    (5.50, "sfx_creature_cheer.wav", 0.42, 0.22),
    (7.90, "sfx_creature_cheer.wav", 0.48, 0.05),
    (8.40, "sfx_place_tree.wav", 0.56, 0.28),
    (9.80, "sfx_discover.wav", 0.48, 0.20),
    (10.90, "sfx_fireplace.wav", 0.62, -0.32),
    # Night living room, Act 1B
    (12.30, "sfx_snowfall.wav", 0.60, 0.0),
    (15.10, "sfx_gift_open.wav", 0.46, -0.18),
    # Day living room
    (17.35, "sfx_discover.wav", 0.38, 0.0),
    (18.70, "sfx_creature_cheer.wav", 0.42, -0.18),
    (20.30, "sfx_gift_open.wav", 0.44, 0.18),
    # Bedroom
    (22.15, "sfx_aurora.wav", 0.50, 0.0),
    (23.80, "sfx_fireplace.wav", 0.48, -0.28),
    (25.50, "sfx_creature_cheer.wav", 0.42, 0.20),
    # Museum and sleigh finale
    (26.95, "sfx_discover.wav", 0.44, 0.0),
    (28.60, "sfx_miracle_finale.wav", 0.72, 0.0),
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


def loop_channel(samples, count, gain, seamless):
    original = [v * (gain / 32768.0) for v in samples]
    length = len(original)
    if length == count:
        return original
    # Each repeat consumes the head of the next pass during the overlap.
    overlap = 0 if seamless else min(round(0.8 * RATE), length // 2)
    if not overlap:
        return (original * ((count + length - 1) // length))[:count]
    step = math.pi / (2 * max(1, overlap - 1))
    join = [original[i - overlap] * math.cos(i * step) + original[i] * math.sin(i * step)
            for i in range(overlap)]
    cycle = join + original[overlap:length - overlap]
    needed = count - (length - overlap)
    repeats, tail = divmod(needed, len(cycle))
    return original[:length - overlap] + cycle * repeats + cycle[:tail]


def music_bed(path, count, gain):
    channels = read_music(path, count)
    seamless = path.resolve() == MUSIC_BOX.resolve()
    left = loop_channel(channels[0], count, gain, seamless)
    # afconvert also emits two identical channels for a mono compressed source.
    mono = len(channels) == 1 or channels[0] == channels[1]
    if mono:
        right = [0.0] * count
        delay = round(0.0075 * RATE)
        high = [0.0] * (count + delay)
        low = 0.0
        for i, dry in enumerate(left):
            warm = math.tanh(1.25 * dry) / 1.25
            low += 0.13 * (warm - low)
            high[i + delay] = warm - low
            side = 0.17 * (high[i + delay] - high[i])
            left[i], right[i] = warm + side, warm - side
        del high
    else:
        right = loop_channel(channels[1], count, gain, seamless)
        # Preserve delicate orchestral openings (e.g. studio celesta intro) with a gentle
        # presence lift that smoothly returns to 1.0 before the strings & sleigh-bell build.
        if path.resolve() == STUDIO_SCORE.resolve():
            t0, t1 = round(6.8 * RATE), round(8.6 * RATE)
            for i in range(min(t1, count)):
                lift = 1.0 + 1.25 * (1.0 - smooth((i - t0) / max(1, t1 - t0)))
                left[i] *= lift
                right[i] *= lift

    # Cross-fed, damped reflections. Keep studio stereo scores clean with whisper-light glue.
    wet = 0.30 if mono else 0.02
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
    return left, right, not mono


def add_effects(left, right, demo_start, gain):
    cache = {}
    for offset, name, level, pan in CUES:
        start = round((demo_start + offset) * RATE)
        if start >= len(left):
            continue
        if name not in cache:
            cache[name], = read_pcm(ASSETS / name)
        samples = cache[name]
        gl = level * gain * math.sqrt(1 - pan) / 32768
        gr = level * gain * math.sqrt(1 + pan) / 32768
        # A later trim may begin partway through a cue. Preserve its actual tail.
        for j in range(max(0, -start), min(len(samples), len(left) - start)):
            left[start + j] += samples[j] * gl
            right[start + j] += samples[j] * gr


def smooth(x):
    x = max(0.0, min(1.0, x))
    return x * x * (3 - 2 * x)


def master(left, right, demo_start, native_stereo=False):
    count = len(left)
    rise = round((0.40 if native_stereo else 0.65) * RATE)
    fall = round((0.55 if native_stereo else 1.50) * RATE)
    start, end = round((demo_start + 27.0) * RATE), count - round(1.3 * RATE)
    drive = 0.72 if native_stereo else 1.42
    tanh = math.tanh
    for i in range(count):
        level = drive
        if i < rise:
            level *= smooth(i / rise)
        if i >= count - fall:
            level *= smooth((count - 1 - i) / fall)
        if not native_stereo and start < i < end:
            level *= 1 + .14 * math.sin(math.pi * (i - start) / (end - start)) ** 2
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
    for l, r in zip(left, right):
        a = round(l * scale + rand() - rand())
        b = round(r * scale + rand() - rand())
        append(a)
        append(b)
        energy += a * a + b * b
        side += (a - b) ** 2
    peak = max(map(abs, pcm)) / 32768
    rms_db = 10 * math.log10(energy / (2 * count * 32768 ** 2))
    if len(pcm) != 2 * count or peak >= 1 or rms_db <= -35 or side <= 0:
        raise ValueError(f"Master failed QC (peak {peak:.4f}, RMS {rms_db:.2f} dBFS, L-R energy {side})")
    side_db = 10 * math.log10(side / (count * 32768 ** 2))
    if sys.byteorder != "little":
        pcm.byteswap()
    return pcm, 20 * math.log10(peak), rms_db, side_db


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--duration", type=float, default=33.20)
    parser.add_argument("--demo-start", type=float, default=1.60, help="Demo onset in output seconds")
    parser.add_argument("--bgm", type=Path, default=DEFAULT_BGM)
    parser.add_argument("--output", type=Path, default=HERE / "showcase_audio.wav")
    parser.add_argument("--no-sfx", action="store_true")
    parser.add_argument("--bgm-gain", type=float, default=None)
    parser.add_argument("--sfx-gain", type=float, default=None)
    args = parser.parse_args()
    default_bgm_gain = 0.88 if args.bgm.resolve() != MUSIC_BOX.resolve() else 1.0
    default_sfx_gain = 0.68 if args.bgm.resolve() != MUSIC_BOX.resolve() else 1.0
    bgm_gain = default_bgm_gain if args.bgm_gain is None else args.bgm_gain
    sfx_gain = default_sfx_gain if args.sfx_gain is None else args.sfx_gain
    if not all(map(math.isfinite, (args.duration, args.demo_start, bgm_gain, sfx_gain))):
        parser.error("Times and gains must be finite")
    count = round(args.duration * RATE)
    if count < 2 or min(bgm_gain, sfx_gain) < 0:
        parser.error("Provide a positive duration and nonnegative gains")
    if args.output.resolve() == args.bgm.resolve():
        parser.error("Output must differ from the music source")
    left, right, native_stereo = music_bed(args.bgm, count, bgm_gain)
    if not args.no_sfx:
        add_effects(left, right, args.demo_start, sfx_gain)
    pcm, peak, rms, stereo = master(left, right, args.demo_start, native_stereo)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(args.output), "wb") as out:
        out.setparams((2, 2, RATE, count, "NONE", "not compressed"))
        out.writeframes(pcm)
    print(f"WAV  {count} frames  {count / RATE:.6f} s  44100 Hz stereo PCM16  "
          f"peak {peak:.2f} dBFS  RMS {rms:.2f} dBFS  L-R {stereo:.2f} dB  BGM {args.bgm}")


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, wave.Error, subprocess.CalledProcessError) as exc:
        sys.exit(f"Audio failed: {exc}")
