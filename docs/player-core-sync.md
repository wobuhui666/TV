# Playback core integration

Base: `2dc4576fe` on `ui/apple-tv-redesign`.
Upstream reference: FongMi/TV `c616c0aa3613e87529791587a9f71b78c278c991`.
Media3 source: `release-1.11.0-fongmi`, `3c2cbe8ac742c2fe15eff52f03eeb3b1b648848d`.

## Changes

- Proxy redirects retain the originating routing policy for CDN/IP hops, honor explicit target rules, drop stale proxy credentials and preserve no-redirect clients. Proxy authentication uses the route's policy. Adapted from the pinned public upstream; OkHttp and MockWebServer move together to 5.5.0.
- Chaquopy receives the ABI actually selected from the packaged Python libraries.
- Exo hardware video selection promotes the primary platform hardware decoder when it functionally supports the format's profile and declares matching size, frame-rate, and bitrate capabilities while only underreporting the codec level (`HardwareVideoCompatibility`), keeping Rockchip device overrides ahead and HDR10 PQ trials separate. Audio and video software decode switches (`audio_prefer` / `video_prefer`) apply independently per track; format and behind-live-window retries are bounded; capability probes (`PreCache` / `DefaultPreloadManager`) avoid side effects on AI subtitle sessions; and pure-HEVC CMG TS segments stream directly after PAT/PMT inspection without full-segment buffering.
- Exo prepares one next episode in the last 45 seconds before the end/credit-skip boundary. Source lookup is cancellable and isolated from the active native extractor. Parsed, DRM and non-HTTP sources are excluded. Results expire after 60 seconds; failures have a 15-second retry cooldown. Media3 yields while the current video buffers and transfers the prepared source at handoff. Each item owns its request headers and embedded font set.
- Settings → Preload on TV and mobile offers a next-episode switch (on by default), buffer capacity (16–256 MiB in 16 MiB steps, default 64 MiB), and duration (5–120 seconds in 5-second steps, default 10 seconds). These limits apply to the next episode's in-memory buffer independently of current-video pre-cache settings. The duration is a target, bounded by capacity, available resources and source length. Changing either limit restarts any pending next-episode buffer without rebuilding the foreground player. The 45-second preparation window is unchanged.
- Exo renders original ASS styles/animation with real libass, including Matroska font attachments and external ASS files. Primary and secondary text streams are independently selected; turning off the primary leaves the secondary active. Advanced subtitle settings offer native Material controls and SAF font import. MPV uses its native secondary-sid, style and font controls. Existing primary track preferences, subtitle offsets and AI overlays remain in place.
- Audio track settings expose off/dialogue/night/music/custom profiles, five EQ bands, multichannel center gain, loudness normalization and a limiter. Exo processes PCM after the AI tap; enabling effects disables encoded passthrough for that sink, and disabling restores the configured behavior. MPV applies a named lavfi filter chain, preserving other filters and its previous passthrough setting. Settings changes preserve pause and position.

## Playback recovery and repeat

Exo keeps the platform's secure decoders available when a protected track requires
one, even with a saved software preference. Clear tracks retain that preference.
For Dolby Vision, MPV uses `gpu-next` on explicit FFmpeg playback and software
retries unless video output recovery has already selected a compatible backend.

Timeout and missing-audio recovery share one automatic MPV attempt per playback
request. If MPV creation falls back to Exo, that attempt remains spent when the
same item is prepared or rebuilt again. An explicit engine choice clears the
automatic target and takes priority for the remainder of that request. Audio
reselection clears only the saved audio choice. DRM media and SMB or content
URIs require Exo. If a timeshift URL changes to one of these sources, the
automatic MPV fallback ends.

Switching engines or rebuilding the player preserves the VOD position, pause
state, speed, repeat mode and signed audio and subtitle delays. Starting a new
item resets the delays and recovery budget. MPV decoder reloads use the
source's prepare timeout. Pausing suspends that timer. If a timeshift lookup
fails during automatic fallback, the original Exo prepare retains timeout
protection.

Seekable clips with a known duration support seeking even below one minute.
When Exo retries an untyped URL as HLS, it waits for a seekable, static VOD
timeline before restoring an explicit resume position. A user seek during
that wait takes priority. Switching engines on a live stream uses the new
engine's default position. Provider-backed timeshift resolves the current
program position, including when playback was paused behind the live edge.

Repeat-one restarts the current episode at a configured credit boundary or at
the natural end. Each repetition resets credit and community-skip state and
applies the configured opening skip. Seeking before credits allows another
natural crossing. Seeks into credits retain the guard. For an idle or empty
VOD player, the controller requests a fresh link even if the stopped player
still has its old URL. Replay ignores the source's suggested resume position
and starts at zero when opening and credit boundaries overlap. A prepared
player seeks directly. Timeshift keeps its live-edge behavior. Manual
navigation selects the requested episode. TV and mobile use the shared VOD
controller for these decisions.

The [2026-12-20 verification report](testing/reports/2026-12-20-playback-recovery/README.md)
records the tested source, builds, regression checks and native playback limits.
The [X20 follow-up](testing/reports/2026-12-22-playback-ota/README.md) compares
native MPV and Exo on the same continuous local file.
The [X20 recovery tests](testing/reports/2026-12-23-exo-mpv-recovery/README.md)
cover live switches, failed lookups, decoder reloads and VOD resume.

<a id="mpv-control-bar-spectrum"></a>

## Control-bar spectrum

The TV Exo and MPV controls show six capsules at 85% opacity beside the title, using the
geometry and spring equations ported from [apple-like-waves](https://github.com/kmgcc/apple-like-waves)
at `a9599c679a7e29429a1fcc556285d9e80b4f77a1`. Capsule width/spacing are 4/3 logical units;
height reaches 90% of the 36-unit reference height and width expands by up to 14.5%. Playback
uses duration/damping 0.325/0.83, pause collapse 0.60/1.0, matching upstream.
The 44 × 36 reference shape scales uniformly into a 28 × 24 dp view with an 8 dp
gap before the title. It uses display frame callbacks, with upstream's 1/30 s delta
clamp and 120 Hz physics substeps. Their color follows the title's theme foreground:
soft white in dark mode, dark gray in light mode, updated on theme changes.
Paint applies the opacity directly without adding a compositing layer.
Cover artwork mode is not enabled.
Settings → Playback → Playback spectrum turns the feature on or off (default on).
The saved setting applies to Exo and MPV in VOD, live and cast controls. Turning
it off removes the capsules and title gap and stops analysis without restarting
playback; turning it on resumes while the controls are visible.

Source, license and reference fixture provenance: [apple-like-waves](../third_party/apple-like-waves/NOTICE.md).

The local engine supplies the spectrum separately from the `MediaController`
used for transport controls. Each player generation owns its source; rebinding
releases the previous source. Analysis runs only while playback and the visible
control view are active. It requires no microphone or recording permission.

Exo observes PCM bytes accepted by the existing `AudioOutput`, after audio
processing. Buffer contents, positions and output configuration are preserved.
A bounded mono ring keeps the output buffer plus one second of history (at most
12 seconds, about 2.2 MiB at 48 kHz). A background worker analyses a 2048-sample
Hann FFT at most 20 times per second, using the pinned upstream band calibration
and attack response. Windows end at the AudioTrack playout position, including
when AI subtitles queue future PCM. When controls are first shown, analysis
waits for newly captured PCM to reach that position; a large AI lookahead buffer
can delay its first response. The FFT never runs on the audio or UI thread, and
audio writes skip capture rather than wait for the ring reader.

Exo accepts 8/16/24/32-bit integer and 32-bit float PCM, 1–8 channels, at
8–192 kHz. Encoded passthrough, offload, tunneling and unsupported configurations
remain untouched and yield idle capsules. Enabling the visualization never
forces PCM decoding or disables those output modes. Hiding the view releases
its history and scheduled work; the worker thread exits after its idle timeout.
Seeking or replacing the output clears old analysis. This applies to TV VOD,
cast and live controls; mobile has no spectrum view.

MPV's existing FFmpeg runtime splits a mono analysis branch into six band-pass
filters, exports RMS metadata through `af-metadata/tv-spectrum`, and routes the
original channels back to the output. No PCM is copied across JNI. The worker
reads metadata at most 20 times per second; only the small capsule view redraws
at the display refresh rate. Pausing, hiding the controls, stopping the
activity or releasing the player removes this named filter and stops polling.
Other user filters are retained.

MPV analysis is disabled whenever `audio-spdif` is configured, the output is encoded,
the channel layout is unknown, a custom audio filter is present, or the native
filter is unavailable. The app's built-in audio effects remain compatible. It does not
change passthrough preferences. Supported inputs include mono, stereo and common
surround layouts up to 7.1, at 8–192 kHz. The analysis branch mixes channels to
mono; opposing channel phases can cancel. Filter metadata describes decoded
audio, so output buffering and device latency can make the display lead the
audible signal. X20 tests measured a 585–594 ms lead relative to the player clock.
This is a playback visualization, not a sample-synchronized meter. Build, sample
and device evidence is in the [spectrum verification report](testing/reports/2026-11-29-mpv-spectrum/README.md).

Identical band inputs and frame times reproduce the upstream geometry and motion
within floating-point tolerance. Exo ports the upstream PCM analyzer; MPV uses
six band RMS measurements. Their
frequency boundaries and audio timing differ, so the same song can move
differently across engines. Both mix channels to mono, allowing phase cancellation.
The worker cadence and output processing also affect the animated targets.
Android and browser antialiasing may also differ. Full pixel or end-to-end identity
is not claimed.

## Native runtime and bounds

`subtitle-ass` reproducibly resolves `io.github.peerless2012:ass-kt:0.5.1`, verifies SHA-256 and retains the existing MPV C++ runtime. JNI classes have explicit R8 keep rules. Attribution and source links are in `third_party/libass`.

libass runs on renderer worker threads, at most 30 fps and 1080p-equivalent area. UI frame delivery is coalesced. Font imports/attachments are capped at 24 MiB each and 32 MiB per font set, ASS sidecars at 16 MiB, queued/event data at 32 MiB, and retained ASS replay history at 16 MiB / 32,000 events per source. History evicts old packets without stopping later subtitles; native event storage is periodically rebuilt from that bounded history. Seeks and track changes invalidate stale frame work; pause/rebinding preserves the current frame.

## Verification

Verified on 2026-10-04:

- 267 app JUnit tests and 14 proxy tests passed.
- TV ARM64 and ARMv7 debug APKs built; mobile ARM64 Java/Kotlin compilation passed.
- TV lint completed with 0 errors (311 warnings remain).
- Device instrumentation: **all 12 scenarios passed**. Cases cover SUP/PGS, 1920×1080 VobSub, DVB paused forward/backward seeks and clear pages, complex ASS, WebVTT/TTML, plus two SRT tracks with DSP and pause/rebuild; external ASS animation and seek; embedded ASS plus independent secondary selection/disable and paused rebind; prepared-source handoff with header isolation and cancellation.
- Native logs confirm Matroska attachment selection (`DejaVu Sans → DejaVuSans`) and external-subtitle fallback (`DejaVu Sans → Roboto-Regular`). Both APKs contain exactly one libass, JNI bridge and C++ runtime per ABI.
- FFmpeg accepted the EQ/loudness/limiter chain and the center-gain filter retaining the `5.1(side)` layout.
- ARM64 Android validation subsequently passed **all 15 instrumentation scenarios**, including the 12 playback cases plus production Python native extensions, MPV playback/audio/node/thumbnail APIs and independent native dual subtitles. This run used the complete ARM APK, without the emulator's Python bypass. See the ARM validation section below.

The original generated fixtures contain SRT, embedded/external ASS, a Matroska font attachment, multi-region WebVTT and TTML. Complex ASS combines karaoke, motion, rotation/transforms, clipping, vector drawing, Unicode bidirectional shaping and overlapping events. Tests compare the exact paused frame before and after a backward seek and check that empty intervals are actually transparent.

`tools/player-core-sample-fixtures.py` downloads public FFmpeg regression samples with pinned SHA-256 hashes. It remuxes their subtitle streams onto generated video without re-encoding the captions:

| Input | Exercised behavior |
| --- | --- |
| `PGS/supsample.mkv` | Embedded PGS and exported external `.SUP`, clear display set, backwards seek, exchange PGS/ASS primary and secondary |
| `BluRay/title03_track2.sup` | Complete ~36 MiB Blu-ray SUP with 4,113 display sets; first/later cue, empty interval and backwards seek |
| `largeres_vobsub.mkv` | 1920×1080 VobSub plane embedded in MKV, palette/bitmap decoding, stop timing and seek |
| `dvbsub/dvbsubtest.ts` | DVB initial display, paused forward seek into an active page, two-region composition, clear interval and exact bitmap restoration after backward seek |

Source base: https://samples.ffmpeg.org/sub/. Downloaded media is not committed. The older IDX/SUB pair `VOB/X.The.Movie.DVDivX-SChiZO` was inspected but lacks its palette without DVD context; the short Channel 4 DVB cut lacks an acquisition page. These incomplete samples were replaced with the complete inputs above. VobSub coverage is for the remuxed MKV track; it does not establish direct loading of external IDX+SUB pairs. `BluRay/Subpictures_20.sup` was also inspected, but its `SP` header identifies an older DVD SUP format, not the `PG` PGS format supported by the `.sup` MIME mapping.

The expanded tests exposed and fixed two seek regressions beyond overlap replay: external ASS advertised an unseekable map, causing a merged-period seek exception; the default lazy sidecar path lost the last cue's end time and could return EOS when seeking into that cue. The custom sidecar extractor now publishes its own seek map and exact final dialogue/cue end. Full SUP stress testing also exposed whole-file decoding stalls on repeated seeking. SUP now streams bounded display sets through Media3’s PGS parser and indexes acquisition/epoch boundaries, retaining palette/object state across normal display sets and resetting it on seek. A display set is capped at 4 MiB and the seek index at 64,000 boundaries.

```bash
CORE_REAL_SAMPLES=1 bash tools/player-core-fixtures.sh /tmp/tv-core-fixtures
python3 tools/player-core-fixture-server.py /tmp/tv-core-fixtures
./gradlew :catvod:testDebugUnitTest :app:testLeanbackArm64_v8aDebugUnitTest
./gradlew :app:assembleLeanbackArm64_v8aDebug :app:assembleLeanbackArmeabi_v7aDebug
./gradlew :app:compileMobileArm64_v8aDebugJavaWithJavac :app:lintLeanbackArm64_v8aDebug
./gradlew :app:assembleLeanbackArm64_v8aDebugAndroidTest
adb shell am instrument -w -r -e core_base http://10.0.2.2:9980/ \
  -e class com.fongmi.android.tv.test.PlayerCoreTest,com.fongmi.android.tv.player.exo.NextMediaPreloadTest \
  com.fongmi.android.tv.test/androidx.test.runner.AndroidJUnitRunner
```

The DVB regression is fixed in `PlayerCoreTest.broadcastDvbBitmapRendersAndSurvivesSeek`. Instrumented tracing established the precise failure: a seek to 16.734 seconds made the TS binary seeker resume at the next subtitle update (16.940 seconds), skipping the page still active at the requested time. The renderer correctly remained empty while paused; this was not evidence that the subsequent packet failed decoding. The TS subtitle extractor now indexes DVB acquisition pages and seeks back far enough to rebuild the active page, including preceding display-definition and ancillary CLUT/object dependencies. It resets subtitle parsers and incomplete PES data on seek and bypasses the TS binary seek that would otherwise skip the indexed acquisition again. Complete PES delivery also avoids nonzero byte offsets into Media3's DVB parser.

The original failing forward-seek assertion remains. The extended test checks that the paused page stays visible, a later page has two regions, real clear intervals are transparent, and the backward-seek bitmap exactly matches its reference. Eight unit tests cover acquisition versus normal pages, ancillary dependencies, multiple tracks, incomplete segments, format changes, unvisited targets and index thinning. The index holds at most 4,096 entries per track, and one DVB PES is capped at 4 MiB. An unvisited target reuses the latest known acquisition; before any known acquisition it starts at the beginning. Long unindexed intervals can therefore require additional preroll. TS streams without DVB retain their normal seek map and binary seeking.

Final validation used the pinned Media3 sources with the temporary diagnostic logging removed. The complete device run finished with `OK (12 tests)` in 71.248 seconds; its output is retained in [instrumentation.txt](player-core-validation/instrumentation.txt).

Screenshots from playback validation:

- [ASS at 5 and 14 seconds](player-core-validation/ass-validation.png): karaoke, rotation, clipping, drawing and bidi text.
- [WebVTT and TTML regions](player-core-validation/region-validation.png): independently positioned overlapping text.
- [DVB after paused seeks](player-core-validation/dvb-validation.png): the restored page at 16.5 seconds and the two-region page at 20 seconds (public FFmpeg regression sample).

The fixture server rejects media requests whose per-item header does not match the requested file, including range requests. The debug-only test activity is absent from release builds.

## Test environment and limits

The dedicated Codespace uses an Android 7.0 (API 24) x86_64 emulator, confirmed from the running device's system properties. Its disposable test APK contains the published x86_64 libass and UI dependencies, with the unused Python loader bypassed; ARM deliverables remain unchanged. This emulator run covers Exo/ASS/audio/preload behavior. Next-media buffering is an Exo feature; MPV retains its existing current-stream demux cache.

## ARM64 installation and native validation

The requested Tailscale device reports model `SM-F900F`, Android 13 and `arm64-v8a`, but its hardware property is `redroid`. Results therefore establish behavior on an ARM64 Android node, not Samsung physical hardware, hardware decoding or HDMI passthrough. End-to-end AI recognition and real-source preload benefits remain outside this controlled fixture run.

The existing `com.fongmi.android.tv.preview` installation was upgraded with its original signing key. The older `com.fongmi.android.tv` package and its data were preserved. The final complete preview APK has SHA-256 `46bb082b3596339ae972c0569adf07dafe0a233186b573aab5c4daab5b4a727a`; it contains the actual ARM Python, MPV and libass libraries. Application preferences were backed up before testing and restored with file-content hash verification afterward.

The native run exposed and fixed two defects:

- The extended MPV JNI bridge from the original AAR imported `av_jni_set_java_vm@LIBAVCODEC_62`, whereas the bundled FFmpeg 9 runtime exports `LIBAVCODEC_63`. The bridge was rebuilt from its pinned original source against the bundled runtime for both ARM ABIs, preserving all 23 JNI entry points. The included ELF regression check rejects the old bridge and resolves all 47 media imports in each rebuilt bridge. The packaged C++ imports were also checked against the bundled libc++ and Android API 24 libc. Source, license and reproducible build details are in [third_party/mpv](../third_party/mpv/README.md).
- Applying initial ASS overrides at `FILE_LOADED` rebuilt already populated native subtitle tracks. A long dialogue could disappear when a shorter overlapping event had the same start time. Initial style application now happens synchronously before `loadfile`; explicit runtime style controls retain their existing entry point. The regression requires the long dialogue to be present before seeking and verifies both subtitle texts, independent visible changes when disabling each track, and restoration after seeking backward.

The final run passed **15/15 tests in 52.171 seconds**. Native-specific checks execute Python SSL, SQLite, ujson, lxml and an AES known-answer vector; decode and render H.264 through MPV; exercise forward/backward seeking and pause; verify native EQ, normalization and limiting with active AudioTrack output; read node properties and node commands; and generate a real 160×90 thumbnail at five seconds. Output is retained in [arm64-instrumentation.txt](player-core-validation/arm64-instrumentation.txt) and [arm64-native-summary.txt](player-core-validation/arm64-native-summary.txt). Audio checks establish working filters and output, not subjective listening quality.

Network-transferred fixtures initially caused timeouts through the ADB tunnel and on a distant SUP seek. The final run uses the same fixtures from application storage through an optional loopback HTTP server. This preserves HTTP Range and per-item header assertions while removing WAN latency. The server is enabled only by the test argument, is confined to `files/core-fixtures`, and stops after each test class.

```bash
# Install the preview-signed app and matching instrumentation APK first.
adb -s "$DEVICE_SERIAL" push core-fixtures.tar.gz /data/local/tmp/core-fixtures.tar.gz
adb -s "$DEVICE_SERIAL" shell 'run-as com.fongmi.android.tv.preview mkdir -p files/core-fixtures'
adb -s "$DEVICE_SERIAL" shell 'cat /data/local/tmp/core-fixtures.tar.gz | run-as com.fongmi.android.tv.preview tar -xz -C files/core-fixtures'
adb -s "$DEVICE_SERIAL" shell am instrument -w -r -e core_fixture_root core-fixtures \
  -e class com.fongmi.android.tv.test.PlayerCoreTest,com.fongmi.android.tv.player.exo.NextMediaPreloadTest,com.fongmi.android.tv.test.ArmNativeSmokeTest \
  com.fongmi.android.tv.preview.test/androidx.test.runner.AndroidJUnitRunner
```

The archive's root contains the fixture files (including `sources/bluray.sup`), without an extra enclosing directory. Back up existing application preferences before the suite: the older playback cases change test settings. The ARM native cases also restore their own temporary settings in cleanup.
