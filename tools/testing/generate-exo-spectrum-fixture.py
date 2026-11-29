#!/usr/bin/env python3
"""Create the deterministic lossless fixture for ExoSpectrumAndroidTest (requires FFmpeg)."""
import array
import math
from pathlib import Path
import subprocess
import sys
import tempfile
import wave


def main():
    destination = Path(sys.argv[1])
    destination.parent.mkdir(parents=True, exist_ok=True)
    rate = 48000
    frequencies = [45, 120, 300, 900, 2500, 6500, 0]
    with tempfile.TemporaryDirectory(prefix="exo-spectrum-") as directory:
        pcm = Path(directory) / "tones.wav"
        with wave.open(str(pcm), "wb") as output:
            output.setparams((1, 2, rate, 0, "NONE", "not compressed"))
            for second in range(90):
                frequency = frequencies[(second // 6) % len(frequencies)]
                samples = array.array("h", (int(6000 * math.sin(2 * math.pi * frequency * i / rate)) for i in range(rate)))
                if sys.byteorder != "little":
                    samples.byteswap()
                output.writeframes(samples.tobytes())
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-i", str(pcm), "-c:a", "flac", str(destination)], check=True)
    print(destination)


if __name__ == "__main__":
    main()
