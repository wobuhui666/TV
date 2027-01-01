"""Generate synthetic single-track BL and BL+EL+RPU MP4s. Usage: python3 h3s_samples.py OUT"""

import json
from pathlib import Path
import re
import struct
import subprocess
import sys


FRAMES = 8 * 24
# FelNativeTest.kt, fel, without the three-byte Annex B start code.
RPU = bytes.fromhex(
    "7c011908090840613650af003ff801ffc00ffc001fffa000001000000d000003008000006800"
    "00040000030200400000200800200400200400000302008002004002004000002008002004"
    "00392b300001af512b37cfe758e12b32265000000800000300400000030040000003"
    "00e1b112180c3052f1847028a000000d31f2d4ccd1efd8072000a8e5a38103ee700aa0"
    "de853be780"
)
# Version 1.0, dvhe.07.03 (1080p24), RPU + EL + BL, compatibility ID 6.
DVCC = struct.pack(">I4s", 32, b"dvcC") + bytes.fromhex("01 00 0e 1f 60") + bytes(19)


def encode(base):
    common = [
        "ffmpeg", "-y", "-nostdin", "-hide_banner", "-loglevel", "error",
        "-filter_threads", "2", "-f", "lavfi", "-i",
    ]
    encoder = [
        "-map", "0:v:0", "-an", "-frames:v", str(FRAMES),
        "-c:v", "libx265", "-preset", "ultrafast", "-profile:v", "main10",
        "-pix_fmt", "yuv420p10le", "-color_range", "tv", "-colorspace", "bt2020nc",
        "-color_primaries", "bt2020", "-color_trc", "smpte2084", "-bf", "0",
        "-crf", "28", "-x265-params",
        "log-level=error:pools=2:frame-threads=2:keyint=48:min-keyint=48:"
        "scenecut=0:open-gop=0:bframes=0:slices=1:info=0:colorprim=9:transfer=16:colormatrix=9:range=limited",
    ]
    subprocess.run(common + ["testsrc2=size=1920x1080:rate=24"] + encoder + [
        "-vf", "format=yuv420p10le,setparams=color_primaries=bt2020:color_trc=smpte2084:colorspace=bt2020nc:range=limited", "-maxrate", "1800k", "-bufsize", "3600k", "-tag:v", "hvc1", str(base),
    ], check=True)
    # Keep the synthetic residual near the neutral 10-bit code value of 512.
    raw = subprocess.check_output(common + ["testsrc2=size=960x540:rate=24"] +
        encoder[:-1] + [encoder[-1] + ":repeat-headers=1", "-vf",
        "format=yuv420p10le,lutyuv=y=448+val/8:u=448+val/8:v=448+val/8",
        "-maxrate", "500k", "-bufsize", "1000k", "-f", "hevc", "pipe:1"])
    return raw


def packet(nal):
    return struct.pack(">I", len(nal)) + nal


def enhancements(raw):
    headers = []
    for nal in re.split(rb"\x00{2,}\x01", raw)[1:]:
        kind = (nal[0] >> 1) & 63
        if kind in (32, 33, 34):
            headers.append(nal)
        elif kind < 32:
            key = 16 <= kind <= 23
            expected = [32, 33, 34] if key else []
            if [n[0] >> 1 for n in headers] != expected or not (nal[2] & 0x80):
                raise ValueError("Expected one EL slice and VPS/SPS/PPS on each IDR")
            yield key, b"".join(packet(b"\x7e\x01" + n) for n in headers + [nal]) + packet(RPU)
            headers = []


def mux(base, raw):
    data = bytearray(base.read_bytes())

    def read(pos):
        return struct.unpack_from(">I", data, pos)[0]

    def write(pos, value):
        struct.pack_into(">I", data, pos, value)

    def box(kind, parent=None, skip=8):
        pos, end = (0, len(data)) if parent is None else (parent + skip, parent + read(parent))
        while pos + 8 <= end:
            size = read(pos)
            if size < 8 or pos + size > end:
                raise ValueError("Unsupported box size")
            if data[pos + 4:pos + 8] == kind:
                return pos
            pos += size
        raise ValueError(f"Missing box {kind!r}")

    mdat = box(b"mdat")
    parents = [box(b"moov")]
    for name in (b"trak", b"mdia", b"minf", b"stbl", b"stsd"):
        parents.append(box(name, parents[-1]))
    stbl, stsd = parents[-2:]
    hvc1 = box(b"hvc1", stsd, 16)
    hvcc = box(b"hvcC", hvc1, 86)
    stsz, stco, stss = (box(name, stbl) for name in (b"stsz", b"stco", b"stss"))
    if (mdat + read(mdat) > parents[0] or data[hvcc + 8 + 21] & 3 != 3 or
            read(stsd + 12) != 1 or read(stsz + 12) or read(stsz + 16) != FRAMES):
        raise ValueError("Expected unfragmented hvc1 MP4 with moov after mdat")
    keys = {read(stss + 16 + 4*i) for i in range(read(stss + 12))}
    pos = mdat + 8
    media = bytearray()
    offsets = {}
    for i, (key, extra) in enumerate(enhancements(raw)):
        if i >= FRAMES or key != (i + 1 in keys):
            raise ValueError(f"BL/EL sync mismatch at frame {i}")
        offsets[pos] = mdat + 8 + len(media)
        slot = stsz + 20 + 4*i
        size = read(slot)
        media.extend(data[pos:pos + size])
        media.extend(extra)
        write(slot, size + len(extra))
        pos += size
    if len(offsets) != FRAMES or pos != mdat + read(mdat):
        raise ValueError("Expected 192 matched samples filling mdat")
    for i in range(read(stco + 12)):
        slot = stco + 16 + 4*i
        write(slot, offsets[read(slot)])
    # Update all original offsets before inserting into moov and finally expanding mdat.
    insert = hvcc + read(hvcc)
    for parent in parents + [hvc1]:
        write(parent, read(parent) + len(DVCC))
    data[insert:insert] = DVCC
    write(mdat, 8 + len(media))
    data[mdat + 8:pos] = media
    return data


def probe(path, fel):
    result = json.loads(subprocess.check_output([
        "ffprobe", "-v", "error", "-count_packets", "-show_streams", "-of", "json", str(path),
    ]))
    stream, = result["streams"]
    expected = dict(codec_name="hevc", codec_tag_string="hvc1", profile="Main 10",
                    width=1920, height=1080, pix_fmt="yuv420p10le", has_b_frames=0,
                    color_transfer="smpte2084", color_primaries="bt2020", avg_frame_rate="24/1",
                    nb_read_packets=str(FRAMES))
    records = [s for s in stream.get("side_data_list", []) if "dv_profile" in s]
    dv = dict(dv_profile=7, dv_level=3, rpu_present_flag=1, el_present_flag=1,
              bl_present_flag=1, dv_bl_signal_compatibility_id=6)
    if (any(stream.get(k) != v for k, v in expected.items()) or len(records) != int(fel)
            or (fel and any(records[0].get(k) != v for k, v in dv.items()))):
        raise ValueError(f"Unexpected ffprobe stream: {stream}")
    print(f"{path} ({path.stat().st_size} bytes) 192 frames, Main 10 PQ 1080p24, DV={records}")


def main():
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    base, fel = out / "base.mp4", out / "fel.mp4"
    raw = encode(base)
    import os
    (Path(os.environ["RUNNER_TEMP"]) / "reference.hevc").write_bytes(raw)
    fel.write_bytes(mux(base, raw))
    probe(base, False)
    probe(fel, True)


if __name__ == "__main__":
    main()
