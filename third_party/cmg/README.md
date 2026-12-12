# CMG video runtime

`cmg-native.zip` contains the unmodified `libcmg_decrypt.so` files extracted from
the public FongMi/Release 5.9.1 ARM64 and ARMv7 TV APKs. Exact asset URLs, APK and
library SHA-256 hashes are recorded in [provenance.json](provenance.json).
The app verifies the archive and library hashes before packaging.

The JNI bridge requires API version 2. ARM64 was verified on X20 against an
actual CCTV4K quality-priority segment; ARMv7 packaging is checked separately
and does not imply an ARMv7 device playback test.

These are upstream prebuilt binaries, not native code built from this repository.
No separate native source or library license was supplied by those APK assets;
this provenance record does not assert a separate license grant. The Java and
Kotlin integration follows the repository's license.

Session selection and playback behavior are documented in
[H5E and CMG playback](../../docs/h5e-playback.md).
