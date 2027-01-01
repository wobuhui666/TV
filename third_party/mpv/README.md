# FongMi MPV native bundle

## Optional modern MPV runtime

`mpv-android-fongmi-52555150091.zip` is retained byte-for-byte from the public
FongMi/mpv-android workflow run 52555150091. Its SHA-256, source revisions and
license are recorded in `mpv-android-fongmi-52555150091.json`. The build contains
MPV 0.42 development code and FFmpeg 9.1 with Dolby Vision Profile 7 FEL,
Dolby Vision to HDR10+ metadata conversion, and Android MediaCodec direct-output
options.

The application keeps the existing split FFmpeg and extended JNI bridge as its
compatibility runtime. A small loader in the `mpv` module forwards the stable
libmpv client ABI to the new runtime when direct output is enabled or a selected
decoder needs its options. Automatic mode and FFmpeg video alone retain the
compatibility runtime, including the HiSilicon NV21 and Mali workarounds.
Preferences that require a runtime change take effect when MPV is reopened.
The two runtimes share the newer libc++ but keep their FFmpeg objects separate.

The Exo renderer also opens the bundled `libffmpeg.so` independently for its
`dovi_rpu` bitstream filter. It converts dynamic metadata only on clear PQ
streams with a compatible base layer (P7, P8.1 or P10.1), an HDR10+ display
and an HDR10+ hardware decoder. MediaCodec still decodes the pictures. A
failed filter leaves the input intact. A native DV decoder error can retry
the hardware base layer, and an HDR10+ decoder error can retry plain HDR10
before the existing per-track software fallback. The P7 HEVC switch applies
only to Profile 7.

### Exo Profile 7 FEL reconstruction

Exo prefers a supported native Dolby Vision decoder and display. When Media3
selects a hardware HEVC decoder instead, automatic video mode on Android 13+
can reconstruct a clear Profile 7 full enhancement layer (FEL). Tunneling,
forced P7 HEVC fallback and manual video decoder selection bypass this path.

The app supplies its own Media3 adapter and JNI bridge. The stream must carry
both HEVC layers and an RPU in each access unit, with enhancement parameter
sets at startup. The adapter accepts type 63 wrapped NAL units and Media3
BDMV pairs with two ordered HEVC parameter-set groups in the MPEG-TS format.
Two instances of the same hardware Main 10 decoder must
provide P010 images. Exo pairs them by presentation timestamp. FongMi FFmpeg
parses the RPU, and the pinned Media3 renderer SDK's libplacebo applies
reshaping and the decoded residual on GLES 3. The result goes to a 10-bit
BT.2020 PQ surface when available, or is tone mapped to SDR. This path
does not send native Dolby Vision metadata to the display.

A minimal enhancement layer (MEL), unusable metadata, missing output images
or a failed GPU pass cause a retry on the hardware base layer. The usual
HDR10+ and per-track fallback rules still apply. FEL never requests a
software video decoder. In playback diagnostics, `FEL hardware trial`
records initialization. `FEL GPU first frame` confirms the first submitted
composition and `FEL GPU rendered=` reports the count at teardown.

`mpv-android-ffmpeg9-native.zip` starts from `FongMi/mpv-android` workflow run
`31346106984` at commit `99a60ad214` and retains its libc++ runtime.
MPV is rebuilt from the same `cca559b41` revision with the format and Mali
rendering corrections described below; the JNI bridge is packaged separately.
Its seven FFmpeg libraries were rebuilt for issue #134 in
[GHA run 46163185605](https://github.com/wobuhui666/TV/actions/runs/46163185605),
using the original producer recipes and exact FFmpeg commit recorded by Media3.

- FFmpeg commit: `04482c8d13ac27b2a9fe93f5d388929eef8af5f4` (`release-9.0-fongmi`)
- Architectures: `arm64-v8a`, `armeabi-v7a`
- Archive SHA-256: `d93e4f9239c100166208fc0709dc8308d1c33ed6cabe277a62831cba632e9785`
- Original archive SHA-256: `d3f22c64ab90a1476b489c2b4f06de8296672497f2998161efb4d906f9a4a66c`
- The app keeps `classes.jar` and assets from
  `app/libs/mpv-android-lib-v0.0.3.aar`.
- The extended JNI bridge is rebuilt for FFmpeg 9, as described below.
- Source archives, patch and per-library hashes: [native-hisi-provenance.json](native-hisi-provenance.json).

The `mpv` Gradle module assembles these inputs without committing another
large derived AAR.

## Extended JNI bridge

The original AAR's `libplayer.so` imports FFmpeg 8 symbols such as
`av_jni_set_java_vm@LIBAVCODEC_62`. The FFmpeg 9 bundle exports
`av_jni_set_java_vm@LIBAVCODEC_63`, so mixing these binaries fails during
`MPVLib` initialization on Android. Rewriting symbol versions is insufficient:
the fast thumbnail code also accesses FFmpeg structures whose ABI changes
between major versions.

`mpv-android-ffmpeg9-bridge.zip` contains only the rebuilt `libplayer.so` for
`arm64-v8a` and `armeabi-v7a`. It preserves all 23 original JNI entry points,
including node properties, node commands, fast thumbnails, and thumbnail cache
management. The stock bridge in the runtime archive lacks several of these
APIs and is excluded by `mpv/build.gradle`.

- Bridge source: [Aryan447/mpvlibAndroid v0.0.3](https://github.com/Aryan447/mpvlibAndroid/tree/5d658fe77b607db7f6e4141770fe7861c888b1e0/app/src/main/jni),
  commit `5d658fe77b607db7f6e4141770fe7861c888b1e0`.
  The local bridge adds four teardown phase messages in `main.cpp`, forwarded
  directly to a process-wide log observer after the player observer is removed.
  The release order and native ownership guard are retained. Other imported
  code only has trailing whitespace normalization; the local Android makefiles
  link it against the bundled runtime. See `bridge/LICENSE` (MIT).
- FFmpeg 9 public headers: `FongMi/FFmpeg` commit
  `03d9533176e98bb9fbf569c1f34968e73e948dd9` on `release-9.0-fongmi`,
  preceding the runtime build; libavcodec/libavformat 63, libavutil 61,
  libswscale 10.
- MPV public header: `FongMi/mpv` commit
  `cca559b41ceb0bb7731cf6ef2e1f33276cd30c42`, matching the runtime's embedded
  `v0.41.0-dev-gcca559b41` version.
- Toolchain: official Android NDK r29 (`29.0.14206865`), Android API 24,
  shared libc++, with 16 KiB page alignment for arm64.
- Bridge archive SHA-256:
  `5be68fb11ba3b22df1f2804f0da88bc4887a5945b5bea5a6f80836618951a87c`.

Rebuild on Linux with Python 3, Make, tar, and NDK r29:

```bash
python3 third_party/mpv/build_bridge.py --ndk /path/to/android-ndk-r29
python3 third_party/mpv/verify_bridge.py
```

The build script verifies the downloaded header sources with SHA-256,
configures headers for each target ABI, and compiles only the JNI bridge.
Intermediate files go under `mpv/build/native-bridge/`. The normal Gradle build
uses the checked-in bridge archive. It compiles the separate loader and Exo JNI libraries from source.

`verify_bridge.py` checks both architectures against the original AAR's JNI
exports and the bundled runtime's versioned media symbols. As a regression
check, the original AAR bridge is rejected with its unresolved FFmpeg 8 imports.
These ELF checks complement the Android playback and thumbnail smoke tests;
they do not replace device testing.

## HiSilicon colour-format fix

[patches/ffmpeg-hisi-nv21.patch](patches/ffmpeg-hisi-nv21.patch) targets the
pinned FFmpeg runtime source above. HiSilicon's public OMX implementation reports
`0x7fa30c00` for NV21 (VU), whereas FFmpeg maps the shared vendor value to NV12
(UV). The patch selects NV21 only for `OMX.hisi.video.decoder.*` with that
specific format and without a Surface. It retains the byte-preserving copy
and leaves format selection for standard NV12, other vendors and Surface decoding unchanged.

The semi-planar copy also fixes the vertical chroma crop offset (half the luma
row count for 4:2:0) and avoids full-stride copies after a left crop. Both
original cases reproduce out-of-bounds reads under AddressSanitizer; the
patched source passes the two crop cases and the existing mapping/copy tests.

The patch is compiled into both bundled ARM ABIs. The codec logs its original
layout and an explicit `HiSilicon NV21 workaround applied` line when it matches.
The 2026-11-29 V55i log confirms the raw format and NV21 branch on H.264
720p in the later playback report, with normal colours reported by the user.
The original 4K HEVC validation remains pending. The correction does not fix direct MediaCodec initialization or promise
to remove 4K copy-decoding stutter.

`settings.gradle` runs [sync_media3_runtime.py](sync_media3_runtime.py) for the
pinned Media3 composite. It validates the existing and replacement hashes
before synchronizing its shared FFmpeg copies, so packaging cannot choose the
old codec through `pickFirsts`. Recorded earlier patch hashes can be upgraded;
unknown local binary edits cause a failure before any library is replaced.
The original metadata is retained with a separate TV overlay and new hashes.

Rebuild the exact FFmpeg revision with NDK r29, Python 3.12, Meson 1.10.1,
Ninja, CMake and pkg-config (use an empty work directory for each ABI):

```bash
python3 third_party/mpv/build_hisi_ffmpeg.py --ndk /path/to/android-ndk-r29 \
  --abi arm64-v8a --work /tmp/mpv-hisi-arm64 --output /tmp/mpv-hisi-output
```

The [native workflow](../../.github/workflows/mpv-native-hisi.yml) builds both
ABIs. [verify_hisi_runtime.py](verify_hisi_runtime.py) compares exports with
the original archive, resolves all versioned media imports and verifies the
compiled patch marker. The [test APK workflow](../../.github/workflows/mpv-hisi-test.yml)
also checks hashes of all seven libraries inside each signed coexist APK.

Merge downloaded native artifacts with `package_hisi_runtime.py INPUT --run-id ID`.
When replacing an already patched runtime, also provide `--original PATH` to
the archive matching the original SHA-256 listed above. The script verifies the existing
archive before carrying forward its hashes for Media3 upgrade compatibility.

Run the source regression with Python 3, Git and a C compiler with address and
undefined-behaviour sanitizers:

```bash
python3 third_party/mpv/verify_hisi_nv21.py
# Or use an existing, unmodified checkout of the pinned FFmpeg source:
python3 third_party/mpv/verify_hisi_nv21.py --source-dir /path/to/FFmpeg
```

The script checks source hashes, extracts the actual mapping and semi-planar
copy functions, and compares the original and patched results. It is a host
regression, not a MediaCodec or complete FFmpeg build. Source links, photo
comparison and device coverage are in the [#134 investigation](../../docs/testing/reports/2026-11-28-mpv-hisi-color/README.md).

## MPV format detection and Mali rendering

[patches/mpv-format-compat.patch](patches/mpv-format-compat.patch) targets the
same MPV commit as the original runtime. It changes two paths:

- FFmpeg 9's HLS probe requires a matching extension or MIME even when the
  bytes contain HLS tags. The lavf probe derives an HLS MIME hint from a bounded
  `#EXTM3U` header and a line beginning with an HLS playlist tag. It still probes
  the actual bytes; an incorrect source HLS declaration no longer forces MP4
  through the HLS demuxer. Explicit HLS/DASH declarations can pass the app's
  image-extension guard, while MPV rejects standalone image tracks after loading.
  Audio with cover art remains allowed.
- On Mali GLES, pending offscreen raster passes are submitted with `glFlush`
  before the default framebuffer consumes them. X20's Mali-G52 r21 driver
  produced black pixels and `GL_OUT_OF_MEMORY` in this transition even though
  the intermediate pixels were correct. The flush submits work without waiting
  for GPU completion. The default `gpu` renderer, decoded pixel depth and
  single-pass path are retained.

The build retains libplacebo 7.375.0 at
`b694a21bf2dc176c1e98b8a13c6421a0de5f3da5`, including raw external YUV
sampling used by the existing AImageReader path. Packaging rejects a build
with different MPV, libplacebo or libass source revisions.

Rebuild with NDK r29, Python 3.12, Meson 1.11.1 and the tools installed by the
[compatibility workflow](../../.github/workflows/mpv-native-compat.yml):

```bash
python3 third_party/mpv/build_compat_mpv.py --ndk /path/to/android-ndk-r29 \
  --abi arm64-v8a --work /tmp/mpv-compat-arm64 --output /tmp/mpv-compat/arm64
# Repeat with armeabi-v7a and a fresh work/output directory.
python3 third_party/mpv/package_compat_mpv.py /tmp/mpv-compat --run-id BUILD_ID
python3 third_party/mpv/verify_hisi_runtime.py --original /path/to/original-native.zip
python3 third_party/mpv/verify_bridge.py
```

The package step replaces only the two `libmpv.so` files, retaining the already
verified FFmpeg colour/crop fixes. The provenance records source revisions,
source tree and patch hashes, and each output library hash. Build failures are
propagated through dependency scripts and the workflow's logging pipe.

The host HLS boundary check uses AddressSanitizer/UBSan:

```bash
python3 third_party/mpv/verify_format_probe.py --mpv-source /path/to/unmodified-mpv
```

[mpv-gles-submission.c](../../tools/testing/mpv-gles-submission.c) reproduces
the framebuffer defect with actual libmpv and EGL on X20. It checks the final
pixel and GL error, with an optional diagnostic flush for comparison against
the original library. Device results and limitations belong to the
[format compatibility report](../../docs/testing/reports/2026-11-29-mpv-format-compatibility/README.md).
