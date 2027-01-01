"""Generate four lossless raw VP9 Profile 2 key frames for the test APK."""

from pathlib import Path
import struct
import subprocess


def key_frame(size: int, y: int) -> bytes:
    pixels = size * size
    # Planar 10-bit input uses the low bits. The decoder must left-align P010.
    raw = struct.pack("<H", y) * pixels + struct.pack("<H", 512) * (pixels // 2)
    result = subprocess.run(
        [
            "ffmpeg", "-hide_banner", "-loglevel", "error", "-nostdin",
            "-f", "rawvideo", "-pixel_format", "yuv420p10le",
            "-video_size", f"{size}x{size}", "-framerate", "25", "-i", "pipe:0",
            "-frames:v", "1", "-c:v", "libvpx-vp9", "-pix_fmt", "yuv420p10le",
            "-profile:v", "2", "-lossless", "1", "-lag-in-frames", "0",
            "-threads", "1", "-f", "ivf", "pipe:1",
        ],
        input=raw, stdout=subprocess.PIPE, check=True, timeout=30,
    )
    ivf = result.stdout
    signature, version, header, fourcc, width, height = struct.unpack_from("<4sHH4sHH", ivf)
    if (signature, version, header, fourcc, width, height) != (b"DKIF", 0, 32, b"VP90", size, size):
        raise ValueError("Unexpected IVF stream header")
    length, timestamp = struct.unpack_from("<IQ", ivf, header)
    payload = ivf[header + 12:]
    if length != len(payload) or timestamp != 0 or length < 5:
        raise ValueError("Expected one complete IVF frame")
    # Frame marker, profile 2, visible key frame, sync code and 10-bit depth.
    if (payload[0] & 0xfe) != 0x92 or payload[1:4] != b"\x49\x83\x42" or payload[4] & 0x80:
        raise ValueError("Expected a 10-bit VP9 Profile 2 key frame")
    return payload


def main() -> None:
    output = Path("app/src/androidTest/assets/fel-p010")
    output.mkdir(parents=True, exist_ok=True)
    for size, y in [(128, 401), (64, 385), (64, 512), (64, 639)]:
        target = output / f"{size}-{y}.vp9"
        data = key_frame(size, y)
        target.write_bytes(data)
        print(f"{target} ({len(data)} bytes)")


if __name__ == "__main__":
    main()
