"""Original 68-second score. Python 3 + NumPy; no sampled recordings.

Write a stereo WAV, then master with ffmpeg loudnorm to -16 LUFS / -1.5 dBTP.
"""
from pathlib import Path
import sys
import wave
import numpy as np

RATE = 48000
DURATION = 68
rng = np.random.default_rng(20261129)
mix = np.zeros((RATE * DURATION, 2), dtype=np.float32)


def place(signal, start, level=1.0, pan=0.0):
    at = round(start * RATE)
    begin = max(0, -at)
    end = min(len(signal), len(mix) - at)
    if end <= begin:
        return
    gains = np.sqrt([(1 - pan) / 2, (1 + pan) / 2])
    mix[max(0, at):at + end] += signal[begin:end, None] * gains * level


def frequency(note):
    return 440 * 2 ** ((note - 69) / 12)


def bell(note, duration=3.0):
    t = np.arange(round(RATE * duration)) / RATE
    f = frequency(note)
    sound = sum(np.sin(2 * np.pi * f * h * t) * np.exp(-t * decay) * weight
                for h, decay, weight in [(1, 1.9, 1), (2, 3.3, .22), (3, 5.2, .07)])
    return sound * np.minimum(t / .012, 1) * np.minimum((duration - t) / .14, 1)


def pad(notes, duration=9.0):
    t = np.arange(round(RATE * duration)) / RATE
    sound = np.zeros_like(t)
    for note in notes:
        f = frequency(note)
        sound += (np.sin(2 * np.pi * f * t) + .28 * np.sin(2 * np.pi * f * 1.003 * t)
                  + .13 * np.sin(4 * np.pi * f * t)) / len(notes)
    envelope = np.minimum(t / 1.8, 1) * np.minimum((duration - t) / 2.6, 1)
    return sound * envelope * (.92 + .08 * np.sin(2 * np.pi * .17 * t))


# D minor 9, Bb major 9, F add 9, C suspended/6.
chords = [[50, 57, 60, 64, 69], [46, 53, 57, 60, 65],
          [41, 53, 57, 60, 67], [48, 55, 57, 62, 67]]
for bar in range(8):
    start = bar * 8
    notes = chords[bar % 4]
    place(pad(notes), start, .20, -.18)
    place(pad([n + 12 for n in notes[2:]]), start + .14, .07, .32)
    place(bell(notes[0] - 12, 5), start, .17)
    pattern = [0, 2, 3, 1, 4, 2, 3, 2]
    for step in range(16):
        at = start + step * .5
        if at >= 60 or (bar == 0 and step % 2):
            continue
        note = notes[pattern[step % len(pattern)]] + 12
        level = .105 if step % 4 == 0 else .065
        pan = -.28 if step % 2 == 0 else .28
        sound = bell(note)
        place(sound, at, level, pan)
        place(sound, at + .375, level * .28, -pan)
        place(sound, at + .75, level * .12, pan)

# Restrained pulse leaves space for the UI.
for at in np.arange(8, 60, 1.0):
    t = np.arange(round(RATE * .5)) / RATE
    phase = 2 * np.pi * (47 * t + 54 * .026 * (1 - np.exp(-t / .026)))
    kick = np.sin(phase) * np.exp(-t * 14) * np.minimum(t / .004, 1)
    place(kick, at, .20 if at < 52 else .24)
    t = np.arange(round(RATE * .075)) / RATE
    noise = rng.standard_normal(len(t))
    tick = np.diff(noise, prepend=noise[0]) * np.exp(-t * 65) * np.minimum(t / .002, 1)
    place(tick, at + .5, .013, .38 if int(at) % 2 else -.38)

# Soft air transitions at the chapter cuts.
for at in [8, 17, 25, 36, 44, 52, 60]:
    t = np.arange(RATE * 2) / RATE
    noise = rng.standard_normal(len(t))
    kernel = np.ones(18) / 18
    air = np.convolve(noise, kernel, mode='same')
    envelope = np.sin(np.pi * np.clip(t / 2, 0, 1)) ** 3
    place(air * envelope, at - 1.5, .07, -.3)
    place(air * envelope, at - 1.37, .06, .3)

# Resolve without a percussion tail.
place(pad([50, 57, 62, 64, 69], 8), 60, .24)
for offset, note in [(0, 74), (.5, 69), (1, 64), (2, 62)]:
    place(bell(note, 6), 60 + offset, .14, -.12 + offset * .1)

fade_in = np.minimum(np.arange(len(mix)) / (RATE * 1.4), 1)
fade_out = np.minimum((len(mix) - np.arange(len(mix))) / (RATE * 3.2), 1)
mix *= (fade_in * fade_out)[:, None]
mix *= .78 / max(float(np.max(np.abs(mix))), .001)
path = Path(sys.argv[1] if len(sys.argv) > 1 else 'score-unmastered.wav')
path.parent.mkdir(parents=True, exist_ok=True)
with wave.open(str(path), 'wb') as output:
    output.setparams((2, 2, RATE, 0, 'NONE', 'not compressed'))
    output.writeframes((mix * 32767).astype('<i2').tobytes())
print(path)
