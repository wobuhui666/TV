# apple-like-waves rendering and PCM analysis

Upstream: <https://github.com/kmgcc/apple-like-waves>

Pinned commit: `a9599c679a7e29429a1fcc556285d9e80b4f77a1`.
Copyright (c) 2026 apple-like-waves contributors, [MIT](LICENSE).

`AlwaveAnalyzer.kt` ports the fixed six-band 2048-sample Hann FFT, magnitude
scaling, band layout, calibration and attack response from the upstream core.
Exo feeds it PCM captured at the output, aligned to the playout clock, at up to
20 Hz. The unmodified core sources are included under `reference/`.

`AlwaveCapsules.kt` ports `CapsuleMetrics`, the closed-form spring solver and
the spring follower. `PlaybackSpectrumView` draws the capsules natively.
The upstream defaults are retained: width 4, spacing 3, height ratio 0.9,
width expansion 0.145, play duration/damping 0.325/0.83, pause 0.60/1.0,
frame clamp 1/30 s, substeps 1/120 s. The 44 × 36 logical reference rectangle
is uniformly scaled and centered inside the control bar's 28 × 24 dp view,
preserving capsule proportions and leaving an 8 dp gap before the title.
The app uses the title's theme foreground at 217/255 (about 85%) opacity: soft
white in dark mode and dark gray in light mode, updated when the theme changes.
This is an intentional presentation adjustment from upstream's fully opaque
white; geometry and spring parameters retain the defaults above.

Unmodified reference sources and their hashes are listed in [source.json](source.json).
`tools/testing/generate-alwave-reference.mjs` compiles these TypeScript sources
and emits independent reference vectors for `AlwaveCapsulesTest` and
`AlwaveAnalyzerTest`. Analyzer vectors contain the exact Float32 input samples,
cover five rates (8/44.1/48/96/192 kHz), six tones, transients, silence, resets and
varying step intervals; the JVM comparison tolerance is 2e-6 per band.

This is rendering equivalence for the same band targets, frame deltas and
logical bounds. MPV still supplies its six measured band energies, not the
upstream PCM FFT analyzer. Different audio inputs/analysis and Android/browser
antialiasing can produce different frames; this is not a claim of complete
end-to-end or pixel-identical equivalence. Cover artwork mode is not enabled.
