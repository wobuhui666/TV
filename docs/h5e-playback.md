# H5E and CMG playback compatibility

Some HLS sources return TS segments using the H5E payload format. The manifests do not declare standard HLS sample encryption, so passing those bytes directly to the decoder causes damaged H264 frames. FongMi 5.8.7's published APK contains a separate H5E data source for those paths; it is absent from the public Media3 source used by this application.

The application now applies a small pure Java H5E transform in the Exo data source. Segment URL paths must match the provider-specific transport-stream pattern; the transform additionally requires the marked H264 SPS in that video PID. Normal segments and other PIDs remain unchanged. The adapter fetches at most 16 MiB, processes complete PES/NAL units, preserves audio, transport continuity and PCR, and provides requested read ranges over the transformed result. It wraps the cache so cached original bytes receive the same processing. Closing a pending request cancels the upstream load.

This implementation was reconstructed as a narrow source-level interoperability adapter, using the behavior of the official APK (SHA256 `cda5776ba2ee6f7dfdcd3d7c1a13095ba8672b9892d6fb9e1ba38f993ad66f3a`) as reference. The legacy adapter does not load obfuscated APK classes. CMG streams use the separate session adapter described below. Python source URLs and production configuration are unchanged. Use the ExoPlayer engine for this entry; MPV does not pass through this adapter.

## Verification

Pure Java tests cover payload conversion, multi-packet/PID structure, input immutability, plain TS, PCR/audio preservation, malformed input and unsupported schemes. Data source tests cover narrow URI matching, ordinary pass-through, full/ranged reads, bounded allocations, EOF and actual OkHttp cancellation.

`tools/testing/generate_h5e_fixture.py` creates a four-second H264/AAC test pattern, applies an independent forward H5E transform, and checks that the production reverse transform recovers byte-identical TS and video/audio frame hashes. These synthetic assets are generated during CI; no captured broadcast media is committed.

With `h5e_playback=true`, `build-validation.yml` runs the isolated `h5e-verification` Android module. That module compiles the production H5E/CMG adapter source files with the fixed Media3 dependency. Tests perform HTTP byte/range verification and actual ExoPlayer surface rendering, advance playback, then switch to ordinary HLS. TV ARM64/ARMv7 and mobile ARM64 packages use the normal application build.

On 2026-11-08, two captured H5E segments decoded with zero FFmpeg errors after transformation, versus 39 and 93 error lines beforehand. Each produced 100 H264 720p frames and 188 AAC frames. This is media-level evidence, not physical-device playback. Channel 403/access restrictions and changing provider schemes remain outside this compatibility fix.

## CMG sessions

Some Yangshipin streams use a different marked H264 payload. The application creates a per-item CMG session for `cmg=1` source URLs (including opaque `proxy://` parameters) or HLS URLs on `ysp.cctv.cn` and its subdomains. It derives `https://www.yangshipin.cn/tv/home` with the numeric channel PID as the runtime location. Using the proxy or CDN URL as the location can report native success while leaving damaged video.

For these sessions, TS segments pass through the API 2 native runtime before extraction. Each video PID keeps its own SPS state. A process-wide lock and ownership check restore that state after another item's preload uses the runtime. Clear segments remain byte-identical. The adapter shares the legacy PES repacker and cancelable, range-aware data source; cached bytes remain original. CMG segments are bounded at 64 MiB to accommodate quality-priority UHD segments, while legacy H5E retains its 16 MiB limit. Clear HEVC transport streams remain byte-identical. Native errors fail the segment load rather than publishing partially converted video.

The bundled unmodified ARM64 and ARMv7 libraries come from the public FongMi/Release 5.9.1 APKs. [Provenance and packaging](../third_party/cmg/README.md) records asset and binary hashes and the limits of the supplied native material. The runtime ABI is checked when loading, and packaging verifies the archive and individual libraries.

The [CCTV4K X20 report](testing/reports/2026-12-10-cctv4k-exo/README.md) records the actual quality-priority source and verification. Correct-location native processing recovered the captured 1080p sample with 125 frames and zero video decode errors. This preserves the original source request. A later TV-source prefix was confirmed as 3840×2160, 10-bit HEVC HLG at 50 fps; device rendering results and their limits are recorded separately in the report. MPV and SM4 media remain outside this adapter.
