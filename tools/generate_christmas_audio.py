"""Render the original Christmas Genesis Lab score and cues with Python 3."""

import math
import os
import random
import struct
import wave


RATE = 44100
OUTPUT = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                      "..", "app", "src", "main", "assets", "audio")
TAU = 2 * math.pi


def hz(note):
    return 440 * 2 ** ((note - 69) / 12)


class Track:
    def __init__(self, seconds, loop=False):
        self.samples = [0.] * round(seconds * RATE)
        self.loop = loop
        self.rng = random.Random(2512)

    def mix(self, at, signal, gain, attack, release):
        """Cosine edges. Wrap whole note tails, including their natural decay."""
        start = round(at * RATE)
        size = len(self.samples)
        length = len(signal) if self.loop else min(size - start, len(signal))
        rise = max(1, round(attack * RATE))
        fall = max(1, round(release * RATE))
        for i in range(length):
            value = signal[i] * gain
            if i < rise:
                value *= .5 - .5 * math.cos(math.pi * i / rise)
            left = length - 1 - i
            if left < fall:
                value *= .5 - .5 * math.cos(math.pi * left / fall)
            self.samples[(start + i) % size] += value

    def tone(self, at, freq, length, gain, decay, attack=.004, release=.06,
             end_freq=None, vibrato=0.):
        """One decaying partial, optionally with a pitch slide or gentle vibrato."""
        step = TAU * freq / RATE
        slide = 0. if end_freq is None else TAU * (end_freq - freq) / (2 * length * RATE**2)
        wobble = TAU * 4.3 / RATE
        damp = math.exp(-1 / (RATE * decay))
        wave_data = []
        amp = 1.
        for i in range(round(length * RATE)):
            phase = i * (step + slide * i)
            if vibrato:
                phase += vibrato * math.sin(i * wobble)
            wave_data.append(amp * math.sin(phase))
            amp *= damp
        self.mix(at, wave_data, gain, attack, release)

    def bell(self, at, note, gain=1., length=.85, bright=.35):
        # Slightly inharmonic upper modes fall away before the ringing tine.
        for ratio, amp, tail in ((1, 1, .31), (2.003, bright, .19),
                                 (3.012, bright * .42, .11), (4.18, bright * .19, .065)):
            self.tone(at, hz(note) * ratio, min(length, length * tail * 6),
                      gain * amp, length * tail, attack=.0025)

    def pad(self, at, chord, length, gain):
        for i, note in enumerate(chord):
            freq = hz(note)
            for ratio, amp in ((.997, .56), (1.003, .48), (2., .12)):
                self.tone(at + i * .014, freq * ratio, length, gain * amp,
                          length * 2, length * .27, length * .54, vibrato=.08)

    def air(self, at, length, gain, low, high, attack, release):
        # Difference of two one-pole low passes gives a soft band of noise.
        slow = fast = 0.
        a, b = (1 - math.exp(-TAU * f / RATE) for f in (low, high))
        noise = []
        for _ in range(round(length * RATE)):
            sample = self.rng.uniform(-1., 1.)
            slow += a * (sample - slow)
            fast += b * (sample - fast)
            noise.append(fast - slow)
        self.mix(at, noise, gain, attack, release)

    def embers(self, at, length, gain):
        self.air(at, length, gain * 1.6, 55, 380, length * .18, length * .54)
        for _ in range(round(12 * length)):
            start = at + self.rng.random() * length * .86
            self.air(start, self.rng.uniform(.018, .075), gain * self.rng.uniform(.09, .35),
                     460, self.rng.uniform(1400, 4500), .002, .06)

    def jingle(self, at, gain):
        for freq in (1414, 1974, 2530, 3320, 4072, 5210):
            self.tone(at + self.rng.random() * .018, freq * self.rng.uniform(.98, 1.02),
                      .25, gain * self.rng.uniform(.3, .85), .061, .0015)

    def write(self, name, peak_db=-6.):
        scale = 32767 * 10 ** (peak_db / 20) / max(map(abs, self.samples))
        pcm = bytearray(2 * len(self.samples))
        for i, sample in enumerate(self.samples):
            struct.pack_into("<h", pcm, i * 2, round(sample * scale))
        path = os.path.join(OUTPUT, name + ".wav")
        with wave.open(path, "wb") as out:
            out.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
            out.writeframes(pcm)
        with wave.open(path, "rb") as check:
            assert check.getparams()[:4] == (1, 2, RATE, len(self.samples))
            assert check.readframes(len(self.samples)) == pcm
        print(f"{name:26} {len(self.samples)/RATE:5.2f} s   {peak_db:5.1f} dBFS peak")


def music_box():
    # 16 bars of 3/4 at 120 bpm. Each event is (beat, MIDI note).
    # The second phrase lifts the first motif, then answers it an octave lower.
    score = [
        ((48, 64, 67, 72), ((0, 76), (1.5, 79), (2, 81))),
        ((43, 62, 67, 71), ((0, 79), (2, 74))),
        ((45, 60, 64, 69), ((0, 72), (1, 76), (2.5, 79))),
        ((41, 60, 65, 69), ((0, 77), (1.5, 76), (2, 72))),
        ((40, 60, 64, 67), ((0, 74), (1, 72), (2, 67))),
        ((38, 60, 65, 69), ((0, 69), (1.5, 72), (2, 77))),
        ((43, 62, 65, 71), ((0, 76), (1, 74), (2.5, 71))),
        ((48, 60, 64, 67), ((0, 72), (2, 67))),
        ((41, 60, 65, 69), ((0, 77), (1.5, 81), (2, 84))),
        ((40, 59, 64, 67), ((0, 83), (1, 79), (2, 76))),
        ((45, 60, 64, 69), ((0, 81), (1.5, 79), (2, 76))),
        ((38, 60, 65, 69), ((0, 74), (2, 69))),
        ((41, 60, 65, 69), ((0, 72), (1, 77), (2.5, 76))),
        ((43, 59, 62, 67), ((0, 74), (1, 71), (2, 67))),
        ((48, 60, 64, 67), ((0, 64), (1, 67), (2, 72))),
        ((43, 59, 62, 67), ((0, 71), (1.5, 74), (2.5, 67))),
    ]
    song = Track(24, loop=True)
    for bar, (chord, melody) in enumerate(score):
        start = bar * 1.5
        song.pad(start - .22, chord, 2.04, .105)
        song.tone(start, hz(chord[0]), 1.35, .37, .49, .012, .19)
        for beat in (1, 2):
            song.bell(start + beat * .5 + .014, chord[beat], .16, .71, .11)
        for beat, note in melody:
            at = start + beat * .5 + song.rng.uniform(-.009, .009)
            gain = (.82 if beat == 0 else .64) * (1 - .012 * (note - 72))
            song.bell(at, note, gain, 1.62, .23)
            song.tone(at + .061, hz(note) * 1.001, 1.55, gain * .105, .57, .042, .24)
        if bar % 2 == 0:
            song.embers(start - .4, 4.3, .055)
    song.write("bgm_christmas_musicbox", -14.)


def effects():
    cue = Track(.43)
    cue.bell(0, 88, .82, .39)
    cue.bell(.054, 95, .39, .36)
    cue.write("sfx_pickup")

    cue = Track(1.06)
    for i, note in enumerate((67, 72, 76, 83, 88)):
        cue.bell(i * .046, note, 1 - i * .14, .97)
    cue.air(0, .46, .22, 650, 5100, .15, .31)
    cue.write("sfx_combine")

    cue = Track(1.28)
    for i, note in enumerate((65, 69, 72, 84)):
        cue.bell(i * .112, note, .88, .92, .55)
        cue.tone(i * .112, hz(note) / 2, .48, .33, .13)
    cue.write("sfx_discover")

    cue = Track(.23)
    cue.tone(0, 302, .21, .78, .043, end_freq=162)
    cue.tone(0, 670, .13, .3, .025, end_freq=485)
    cue.air(0, .06, .64, 250, 1650, .003, .055)
    cue.write("sfx_reject", -9.)

    cue = Track(.61)
    cue.tone(0, 167, .34, .86, .078, end_freq=62)
    cue.air(0, .17, 1.1, 175, 1190, .005, .16)
    cue.jingle(.084, .11)
    cue.bell(.123, 83, .19, .46)
    cue.write("sfx_place_table")

    cue = Track(1.66)
    cue.air(0, .78, 1.5, 95, 1400, .28, .5)
    cue.tone(.21, 127, .68, .68, .23, .02, end_freq=65)
    cue.pad(.18, (48, 55, 64), 1.41, .26)
    for i, note in enumerate((60, 67, 76, 79)):
        cue.bell(.32 + i * .063, note, .59, 1.13)
    cue.write("sfx_place_tree")

    cue = Track(.84)
    for at, pitch in ((0, 493), (.19, 660)):
        cue.jingle(at, .143)
        cue.tone(at + .02, pitch, .19, .69, .16, .014, .074, pitch * 1.54, .45)
    cue.bell(.34, 88, .47, .49)
    cue.write("sfx_creature_cheer", -8.)

    cue = Track(1.23)
    cue.air(0, .19, 1.17, 850, 4200, .022, .14)
    cue.tone(.015, 271, .14, .88, .068, end_freq=755)
    for i, note in enumerate((84, 91, 96, 93, 88, 84)):
        cue.bell(.086 + .081 * i, note, .66 - .048 * i, .69)
    cue.write("sfx_gift_open")

    cue = Track(1.79)
    cue.air(0, 1.79, 1.4, 300, 2800, .52, 1.14)
    for i, note in enumerate((91, 88, 79, 84, 88, 76)):
        cue.bell(.23 + i * .19, note, .29, .72, .18)
    cue.write("sfx_snowfall", -9.)

    cue = Track(1.66)
    cue.embers(0, 1.66, 1.)
    cue.tone(0, 107, 1.62, .11, .85, .21, .88, end_freq=77)
    cue.write("sfx_fireplace", -8.)

    cue = Track(1.8)
    cue.pad(0, (53, 60, 69, 72, 76), 1.72, .52)
    cue.tone(.09, 780, 1.69, .19, 1.7, .54, .92, 797, .26)
    cue.bell(.66, 88, .23, 1.11, .12)
    cue.write("sfx_aurora", -8.)

    cue = Track(2.2)
    for i, chord in enumerate(((53, 60, 69, 77), (55, 62, 71, 79), (48, 67, 76, 84))):
        start = .42 * i
        cue.pad(start, chord[:3], .72 if i < 2 else 1.3, .36)
        for j, note in enumerate(chord):
            cue.bell(start + .023 * j, note, .64, .71 if i < 2 else 1.23)
    for i in (0, 1, 2, 3, 4, 6, 7):
        cue.jingle(i * .21, .18)
    cue.write("sfx_miracle_finale")


if __name__ == "__main__":
    os.makedirs(OUTPUT, exist_ok=True)
    music_box()
    effects()
