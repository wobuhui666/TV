#!/usr/bin/env node
// Use the pinned, unmodified TypeScript implementation to generate the Kotlin port's oracle.
import { readFileSync, writeFileSync, mkdirSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';
import { pathToFileURL } from 'node:url';

const root = resolve(new URL('../..', import.meta.url).pathname);
const reference = join(root, 'third_party/apple-like-waves');
const provenance = JSON.parse(readFileSync(join(reference, 'source.json')));
for (const [path, entry] of Object.entries(provenance.files)) {
    const hash = createHash('sha256').update(readFileSync(join(reference, path))).digest('hex');
    if (hash !== entry.sha256) throw new Error(`Upstream source changed: ${path}`);
}
const work = mkdtempSync(join(tmpdir(), 'alwave-reference-'));
try {
    execFileSync(process.env.ALWAVE_TSC || 'tsc', ['--target', 'es2020', '--module', 'es2020',
        '--outDir', work, join(reference, 'reference/spring.ts'), join(reference, 'reference/geometry.ts'),
        join(reference, 'reference/renderer.ts'), join(reference, 'reference/analyzer.ts')]);
    writeFileSync(join(work, 'package.json'), '{"type":"module"}\n');
    const { CapsuleSpringFollower, CapsuleSpringSolver } = await import(pathToFileURL(join(work, 'spring.js')));
    const { CapsuleMetrics } = await import(pathToFileURL(join(work, 'geometry.js')));
    const { AlwaveCanvasRenderer } = await import(pathToFileURL(join(work, 'renderer.js')));
    const { SpectrumAnalyzer } = await import(pathToFileURL(join(work, 'analyzer.js')));
    const result = { upstreamCommit: provenance.commit, trajectories: [], geometry: [], solvers: [] };
    for (const fps of [30, 60, 120]) {
        const follower = new CapsuleSpringFollower(6);
        const frames = [];
        for (let i = 0; i < 180; i++) {
            const playing = i < 70 || i >= 130;
            const dt = i === 43 ? 0.8 : i === 44 ? 0 : i === 45 ? -0.1 : 1 / fps;
            const targets = i < 35 ? [1, 0.25, 0.8, 0.45, 0.1, 0.65] :
                [0.1, 0.9, 0.2, 1, 0.35, 0.7];
            follower.solver = CapsuleSpringSolver.fromDuration(playing ? 0.325 : 0.60, playing ? 0.83 : 1.0);
            const effective = playing ? targets : new Array(6).fill(0);
            follower.step(effective, dt);
            frames.push({ dt, playing, targets, positions: [...follower.positions], settled: follower.isSettled(effective) });
        }
        result.trajectories.push({ fps, frames });
    }
    for (const [width, height, count] of [[44, 36, 6], [300, 100, 6], [600, 144, 36]]) {
        const metrics = CapsuleMetrics.centered(width, height, count);
        for (let i = 0; i < count; i++) for (const value of [-0.1, 0, 0.25, 0.7, 1, 1.05]) {
            result.geometry.push({ boundsWidth: width, boundsHeight: height, count, index: i, value, ...metrics.frame(i, value) });
        }
    }
    for (const zeta of [0, 0.83, 0.99995, 1, 1.00005, 1.5, 2]) {
        for (const dt of [0, 1 / 120, 1 / 60, 0.1]) {
            const input = { position: 0.3, velocity: -0.2, target: 0.8, omega: 27, zeta, dt };
            result.solvers.push({ ...input, ...Object.fromEntries(Object.entries(
                CapsuleSpringSolver.step(...Object.values(input))).map(([key, value]) => [`expected${key}`, value])) });
        }
    }
    // Browser oracle assets: exact renderer frames for native visual comparison, no album assets.
    const ctx = { save() {}, restore() {}, scale() {}, clearRect() {}, beginPath() {}, fill() {},
        roundRect(x, y, width, height, radius) { this.rects.push([x, y, width, height, radius]); }, rects: [] };
    const canvas = { getContext: () => ctx, clientWidth: 44, clientHeight: 36, width: 44, height: 36 };
    const renderer = new AlwaveCanvasRenderer(canvas, { dpr: 1 });
    const targets = [0.9, 0.2, 1, 0.75, 0.45, 0.1];
    const visual = [];
    for (let i = 0; i <= 120; i++) {
        ctx.rects = [];
        renderer.render(targets, 1 / 60, i < 60);
        if ([0, 5, 12, 59, 65, 72, 120].includes(i)) visual.push({ frame: i, color: ctx.fillStyle, rects: ctx.rects });
    }
    result.visual = visual;
    const destination = process.argv[2] || join(root, 'app/src/test/resources/alwave/render-vectors.json');
    mkdirSync(resolve(destination, '..'), { recursive: true });
    writeFileSync(destination, JSON.stringify(result) + '\n');
    console.log(`Generated ${result.trajectories.length * 180} motion frames, ${result.geometry.length} rectangles, ${result.solvers.length} solver cases.`);
    // Store PCM explicitly so the JVM port consumes exactly the same rounded input as upstream.
    const analysis = { upstreamCommit: provenance.commit, cases: [] };
    for (const sampleRate of [8000, 44100, 48000, 96000, 192000]) {
        const analyzer = new SpectrumAnalyzer({ sampleRate });
        const frames = [];
        for (let step = 0; step < 24; step++) {
            const frequency = [45, 120, 300, 900, 2500, 6500][Math.floor(step / 3) % 6];
            const pcm = Float32Array.from({ length: 800 }, (_, i) => {
                const t = (step * 800 + i) / sampleRate;
                return step >= 20 ? 0 : step === 19 ? (i === 0 ? 1 : 0) :
                    0.07 * Math.sin(2 * Math.PI * frequency * t) + 0.01 * Math.sin(2 * Math.PI * 1733 * t);
            });
            const dt = step === 12 ? 0.8 : step % 2 === 0 ? 0.05 : 1 / 60;
            if (step === 10) analyzer.reset();
            analyzer.pushSamples(pcm);
            frames.push({ reset: step === 10, dt, pcm: [...pcm], output: [...analyzer.step(dt)] });
        }
        analysis.cases.push({ sampleRate, frames });
    }
    writeFileSync(join(resolve(destination, '..'), 'analysis-vectors.json'), JSON.stringify(analysis) + '\n');
    console.log(`Generated ${analysis.cases.length * 24} upstream FFT/attack frames across five sample rates.`);
} finally { rmSync(work, { recursive: true, force: true }); }
