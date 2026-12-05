#!/usr/bin/env python3
"""Compare X20 native View frames with the pinned upstream HTML Canvas renderer.

Requires TypeScript (ALWAVE_TSC or tsc), Python Playwright/Chromium and Pillow.
Input is files/alwave-frames pulled from AlwaveRenderingAndroidTest's disposable package.
"""
import argparse
from functools import partial
import hashlib
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
import json
import os
from pathlib import Path
import subprocess
import tempfile
import threading

from PIL import Image, ImageChops, ImageDraw, ImageStat
from playwright.sync_api import sync_playwright


class QuietHandler(SimpleHTTPRequestHandler):
    def log_message(self, *_args):
        pass


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("native", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    reference = root / "third_party/apple-like-waves"
    metadata = json.loads((reference / "source.json").read_text())
    for name, entry in metadata["files"].items():
        assert hashlib.sha256((reference / name).read_bytes()).hexdigest() == entry["sha256"], name
    native = json.loads((args.native / "result.json").read_text())
    assert native["passed"]
    args.output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="alwave-browser-") as directory:
        work = Path(directory)
        subprocess.run([os.environ.get("ALWAVE_TSC", "tsc"), "--target", "es2020", "--module", "es2020",
                        "--outDir", str(work), str(reference / "reference/spring.ts"),
                        str(reference / "reference/geometry.ts"), str(reference / "reference/renderer.ts")], check=True)
        (work / "index.html").write_text('<html><body style="margin:0"><canvas id="wave"></canvas></body></html>')
        server = ThreadingHTTPServer(("127.0.0.1", 0), partial(QuietHandler, directory=directory))
        threading.Thread(target=server.serve_forever, daemon=True).start()
        width = native["widthPx"] * native["scale"]
        height = native["heightPx"] * native["scale"]
        comparisons = []
        try:
            with sync_playwright() as playwright:
                with playwright.chromium.launch(headless=True, args=["--no-sandbox"]) as browser:
                    page = browser.new_page(viewport={"width": width, "height": height}, device_scale_factor=1)
                    page.goto(f"http://127.0.0.1:{server.server_port}/index.html")
                    page.evaluate("""async ({widthPx, heightPx, density, scale, paintAlpha = 255,
                        foregroundColor = '#ffffff', backgroundColor = '#000000'}) => {
                        const {AlwaveCanvasRenderer} = await import('./renderer.js');
                        document.body.style.background = backgroundColor;
                        const canvas = document.querySelector('canvas');
                        canvas.style.width = `${widthPx * scale}px`;
                        canvas.style.height = `${heightPx * scale}px`;
                        canvas.width = widthPx * scale;
                        canvas.height = heightPx * scale;
                        const fit = Math.min(widthPx / 44, heightPx / 36) * scale;
                        const ctx = canvas.getContext('2d');
                        const wrapped = new Proxy(ctx, {get(target, key) {
                            if (key === 'scale') return (x, y) => {
                                ctx.translate((canvas.width - 44 * fit) / 2, (canvas.height - 36 * fit) / 2);
                                ctx.scale(x * fit, y * fit);
                            };
                            const value = target[key];
                            return typeof value === 'function' ? value.bind(target) : value;
                        }, set(target, key, value) { target[key] = value; return true; }});
                        const surface = {getContext: () => wrapped, clientWidth: 44, clientHeight: 36};
                        window.renderer = new AlwaveCanvasRenderer(surface,
                            {dpr: 1, color: `${foregroundColor}${paintAlpha.toString(16).padStart(2, '0')}`});
                        renderer.resize(44, 36);
                        window.frame = -1;
                    }""", native)
                    for entry in native["frames"]:
                        index = entry["frame"]
                        page.evaluate("""index => {
                            while (window.frame < index) {
                                window.frame++;
                                renderer.render([0.9, 0.2, 1, 0.75, 0.45, 0.1], 1 / 60, window.frame < 60);
                            }
                        }""", index)
                        expected = args.output / f"upstream-{index}.png"
                        page.locator('canvas').screenshot(path=str(expected))
                        original = Image.open(expected).convert("RGB")
                        actual = Image.open(args.native / f"frame-{index}.png").convert("RGB")
                        assert original.size == actual.size
                        diff = ImageChops.difference(original, actual)
                        histogram = diff.convert('L').histogram()
                        pixels = width * height
                        above_32 = sum(histogram[33:])
                        mismatch = pixels - histogram[0]
                        # Antialiasing differs across Android/Chromium Skia versions; compare shape too.
                        background = Image.new('RGB', original.size, native.get('backgroundColor', '#000000'))
                        a_mask = ImageChops.difference(original, background).convert('L').point(lambda v: 255 if v >= 100 else 0)
                        b_mask = ImageChops.difference(actual, background).convert('L').point(lambda v: 255 if v >= 100 else 0)
                        mask_diff = sum(ImageChops.difference(a_mask, b_mask).histogram()[1:])
                        comparisons.append({"frame": index, "pixels": pixels, "differentPixels": mismatch,
                                            "meanChannelError": sum(ImageStat.Stat(diff).mean) / 3,
                                            "largeErrorPixels": above_32, "silhouetteMismatchPixels": mask_diff})
                        # Errors confined to antialiasing borders, never a different capsule shape.
                        assert mask_diff / pixels < 0.002, comparisons[-1]
                        assert above_32 / pixels < 0.005, comparisons[-1]
                        panel = Image.new("RGB", (width * 3, height + 28), "#161616")
                        panel.paste(original, (0, 28)); panel.paste(actual, (width, 28)); panel.paste(diff, (width * 2, 28))
                        draw = ImageDraw.Draw(panel)
                        for x, label in [(0, f"Upstream (alpha {native.get('paintAlpha', 255)}/255)"), (width, "Android"), (width * 2, "Pixel difference")]:
                            draw.text((x + 10, 7), label, fill="white")
                        panel.save(args.output / f"comparison-{index}.png")
                    version = browser.version
        finally:
            server.shutdown()
            server.server_close()
    report = {"upstreamCommit": metadata["commit"], "chromium": version,
              "nativeDensity": native["density"], "renderScale": native["scale"],
              "paintAlpha": native.get("paintAlpha", 255),
              "foregroundColor": native.get("foregroundColor", "#ffffff"),
              "backgroundColor": native.get("backgroundColor", "#000000"), "frames": comparisons,
              "pixelIdentical": all(row["differentPixels"] == 0 for row in comparisons)}
    (args.output / "comparison.json").write_text(json.dumps(report, indent=2) + "\n")
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
