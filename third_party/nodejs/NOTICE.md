# Embedded Node.js runtime (`libnode.so`)

The `:nodejs` module packages prebuilt Android `libnode.so` binaries for `arm64-v8a` and
`armeabi-v7a` directly inside the application (`nodejs/src/main/jniLibs/`), along with the
small C++ JNI bridge (`nodejs/src/main/cpp/node_bridge.cpp`) compiled with NDK `29.0.14206865`.

## Provenance and hashes

- Upstream integration reference: `FongMi/TV` (`fongmi` branch)
- `nodejs/src/main/jniLibs/arm64-v8a/libnode.so`
  - Size: 48,803,656 bytes (~47 MiB)
  - SHA-256: `2c591838e691f3d0f18f4c5e4232a75f467a08cea33d8637aa6ea5a8d47bc416`
- `nodejs/src/main/jniLibs/armeabi-v7a/libnode.so`
  - Size: 42,630,016 bytes (~41 MiB)
  - SHA-256: `e9a2f2e6489398fb8968134f75ed385e27563ff2c56ec614b224d354e298511b`

Both ELF shared objects use 16 KB page alignment (`0x4000`) and link against `libc++_shared.so`,
which `:app` already bundles from NDK r29.

## License

Node.js is distributed under the MIT License (incorporating OpenSSL, V8, libuv, and related
open-source components with their own permissive licenses). The CatVod Open runtime integration
wrapper (`:nodejs` Java, JS bootstrap, and JNI bridge) follows `FongMi/TV` / this repository's
GPLv3-compatible licensing terms.
