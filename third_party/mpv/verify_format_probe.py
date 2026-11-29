#!/usr/bin/env python3
"""Exercise the actual patched HLS sniffing block with bounded input buffers."""
import argparse
import hashlib
from pathlib import Path
import shutil
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parent
SOURCE_SHA = "ac2be9efd82c8c426f42e2ae4e9b6d545b0f8fabbd58507c9827a941e97b30b2"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mpv-source", type=Path, required=True)
    args = parser.parse_args()
    original = args.mpv_source / "demux/demux_lavf.c"
    if hashlib.sha256(original.read_bytes()).hexdigest() != SOURCE_SHA:
        raise SystemExit("Expected the pinned, unmodified mpv source")
    with tempfile.TemporaryDirectory() as folder:
        work = Path(folder)
        for name in ["demux/demux_lavf.c", "video/out/opengl/ra_gl.c"]:
            target = work / name
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(args.mpv_source / name, target)
        subprocess.run(["git", "apply", str(ROOT / "patches/mpv-format-compat.patch")], cwd=work, check=True)
        source = (work / "demux/demux_lavf.c").read_text()
        start = source.index("            bstr content = {avpd.buf, avpd.buf_size};")
        end = source.index("            priv->avif = av_probe_input_format2", start)
        block = source[start:end]
        # Tiny bounded-string adapters; the detection code itself is extracted
        # from the patched production source above, never reimplemented here.
        harness = r'''
#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
typedef struct {const unsigned char *start; size_t len;} bstr;
static bool bstr_startswith0(bstr b, const char *s) {
    size_t n = strlen(s); return b.len >= n && !memcmp(b.start, s, n);
}
static int bstr_find0(bstr b, const char *s) {
    size_t n = strlen(s);
    for (size_t i = 0; i + n <= b.len; i++) if (!memcmp(b.start + i, s, n)) return i;
    return -1;
}
static bool sniff(const char *text, size_t size) {
    unsigned char *bytes = malloc(size ? size : 1);
    memcpy(bytes, text, size); // No terminator: ASan checks every boundary.
    struct {const unsigned char *buf; size_t buf_size; const char *mime_type;} avpd = {bytes, size, "image/png"};
BLOCK
    bool result = strcmp(avpd.mime_type, "image/png") != 0;
    free(bytes); return result;
}
int main(void) {
    const char *valid[] = {
        "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXTINF:6,\na.ts\n",
        "#EXTM3U\r\n#EXT-X-STREAM-INF:BANDWIDTH=1000\r\nmain.m3u8\r\n",
        "#EXTM3U\n#EXT-X-MEDIA-SEQUENCE:12\n"
    };
    for (size_t n = 0; n < 3; n++) assert(sniff(valid[n], strlen(valid[n])));
    const char *invalid[] = {"", "#EXTM3U", "#EXTM3U\nfile.mp3\n", "#EXTM3Uevil\n#EXT-X-TARGETDURATION:1\n",
        "<html>#EXTM3U\n#EXT-X-TARGETDURATION:1</html>",
        "#EXTM3U\nhttps://host/#EXT-X-TARGETDURATION:1\n",
        "#EXTM3U\n#EXTINF:1, title #EXT-X-TARGETDURATION:1\nfile.ts\n",
        "\x89PNG\r\n\x1a\n", "\x00\x00\x00\x18" "ftypisom"};
    for (size_t n = 0; n < sizeof(invalid)/sizeof(*invalid); n++) assert(!sniff(invalid[n], strlen(invalid[n])));
    const char *prefix = "#EXTM3U\n#EXT-X-TARGETDURATION:1\n";
    for (size_t n = 0; n < strlen(prefix); n++) sniff(prefix, n);
    puts("HLS content sniff: valid manifests, false markers and all truncated prefixes passed");
}
'''.replace("BLOCK", block)
        (work / "test.c").write_text(harness)
        subprocess.run(["cc", "-g", "-O1", "-fsanitize=address,undefined", "-fno-omit-frame-pointer",
                        str(work / "test.c"), "-o", str(work / "test")], check=True)
        subprocess.run([str(work / "test")], check=True)


if __name__ == "__main__":
    main()
