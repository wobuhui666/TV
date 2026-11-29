#!/usr/bin/env python3
"""Exercise the compiled production filter graph against FFmpeg-generated PCM.

Run after :app:compileLeanbackArm64_v8aDebugKotlin. Requires JDK 21 and ffmpeg.
Pass --classes and --stdlib if the build output / Gradle cache is elsewhere.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile


def run(command):
    result = subprocess.run(command, capture_output=True, check=True)
    return result.stdout, result.stderr.decode()


def main():
    root = Path(__file__).resolve().parents[2]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--classes", type=Path)
    parser.add_argument("--stdlib", type=Path)
    args = parser.parse_args()
    classes = args.classes
    if classes is None:
        matches = list((root / "app/build").rglob("MpvSpectrumFilter.class"))
        matches = [p for p in matches if "leanbackArm64_v8aDebug" in str(p)]
        if not matches:
            raise SystemExit("Compile the TV ARM64 debug Kotlin classes first.")
        classes = matches[0].parents[6]
    stdlib = args.stdlib
    if stdlib is None:
        cache = Path(os.environ.get("GRADLE_USER_HOME", str(Path.home() / ".gradle")))
        matches = sorted((cache / "caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib").glob("*/*/*.jar"))
        if not matches:
            raise SystemExit("Pass --stdlib with the kotlin-stdlib JAR used by the build.")
        stdlib = matches[-1]
    results = {"pcm": [], "tones": []}
    with tempfile.TemporaryDirectory(prefix="mpv-spectrum-") as directory:
        work = Path(directory)
        source = work / "SpectrumGraph.java"
        source.write_text("""import com.fongmi.android.tv.player.mpv.MpvSpectrumFilter;
public class SpectrumGraph {
    public static void main(String[] args) {
        System.out.print(MpvSpectrumFilter.INSTANCE.graph(args[0], Integer.parseInt(args[1]), args[2]));
    }
}
""")
        classpath = os.pathsep.join(map(str, (classes, stdlib, work)))
        run(["javac", "-cp", classpath, str(source)])

        def graph(layout, rate, sample_format="double"):
            output, _ = run(["java", "-Xmx64m", "-cp", classpath, "SpectrumGraph", layout, str(rate), sample_format])
            return output.decode().replace("[in]", "[0:a]")

        def render(audio, filter_graph, codec):
            return run(["ffmpeg", "-hide_banner", "-nostdin", "-filter_complex_threads", "1", "-f", "lavfi", "-i", audio,
                        "-filter_complex", filter_graph, "-map", "[out]", "-c:a", "pcm_" + codec,
                        "-f", codec, "-"])

        for layout, count in (("mono", 1), ("stereo", 2), ("5.1", 6), ("5.1(side)", 6), ("7.1", 8)):
            expression = "|".join(f"0.45*sin({channel + 1}*2*PI*397*t)" for channel in range(count))
            audio = f"aevalsrc={expression}:s=48000:d=0.4:c={layout}"
            for codec in ("s16le", "s32le", "f32le", "f64le"):
                # Quantize before both branches to exercise the actual input sample precision.
                sample_format = {"s16le": "s16", "s32le": "s32", "f32le": "flt", "f64le": "dbl"}[codec]
                mpv_format = {"s16le": "s16", "s32le": "s32", "f32le": "float", "f64le": "double"}[codec]
                filter_graph = graph(layout, 48000, mpv_format)
                input_audio = audio + ",aformat=sample_fmts=" + sample_format
                baseline, _ = render(input_audio, "[0:a]anull[out]", codec)
                filtered, _ = render(input_audio, filter_graph, codec)
                assert filtered == baseline, f"PCM changed: {layout} / {codec}"
                results["pcm"].append({"layout": layout, "format": codec, "bytes": len(filtered),
                                       "sha256": hashlib.sha256(filtered).hexdigest(), "identical": True})
        for index, frequency in enumerate((80, 200, 500, 1250, 3150, 8000, 0)):
            audio = f"sine=frequency={frequency}:sample_rate=48000:duration=0.4"
            filter_graph = graph("mono", 48000).replace("[out]", ",ametadata=print[out]")
            _, log = render(audio, filter_graph, "s16le")
            values = {}
            for band, level in re.findall(r"lavfi\.astats\.([1-6])\.RMS_level=([-+\w.]+)", log):
                values[int(band) - 1] = float(level)
            assert len(values) == 6, "Missing band metadata"
            if frequency:
                assert max(values, key=values.get) == index, (frequency, values)
            else:
                assert all(level < -100 for level in values.values()), values
            results["tones"].append({"frequencyHz": frequency,
                                      "levelsDb": [v if v != float("-inf") else "-inf" for v in values.values()]})
    print(json.dumps(results, indent=2, allow_nan=False))


if __name__ == "__main__":
    main()
