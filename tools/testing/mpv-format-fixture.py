#!/usr/bin/env python3
"""Generate synthetic MPV format cases or serve them on loopback for adb reverse."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import mimetypes
from pathlib import Path
import re
import subprocess
from urllib.parse import urlsplit


def generate(root):
    root.mkdir(parents=True, exist_ok=True)
    commands = []

    def ff(output, *args):
        destination = root / output
        destination.parent.mkdir(parents=True, exist_ok=True)
        command = ['ffmpeg', '-hide_banner', '-loglevel', 'error', '-y', *map(str, args), str(destination)]
        commands.append(command)
        if not destination.exists():
            print('Generate', output, flush=True)
            subprocess.run(command, check=True)

    ff('avc.mp4', '-f', 'lavfi', '-i', 'testsrc2=size=1280x720:rate=24',
       '-f', 'lavfi', '-i', 'sine=frequency=440:sample_rate=48000', '-t', '18',
       '-c:v', 'libx264', '-threads', '2', '-preset', 'ultrafast', '-crf', '27',
       '-g', '48', '-keyint_min', '48', '-sc_threshold', '0', '-c:a', 'aac', '-ac', '2', '-movflags', '+faststart')
    base = root / 'avc.mp4'
    ff('hevc.mp4', '-i', base, '-c:v', 'libx265', '-preset', 'ultrafast', '-crf', '30',
       '-x265-params', 'pools=1:frame-threads=1:log-level=error:keyint=48:min-keyint=48:scenecut=0',
       '-c:a', 'copy', '-tag:v', 'hvc1', '-movflags', '+faststart')
    ff('hevc10.mkv', '-i', base, '-c:v', 'libx265', '-pix_fmt', 'yuv420p10le', '-preset', 'ultrafast', '-crf', '30',
       '-x265-params', 'pools=1:frame-threads=1:log-level=error:keyint=48', '-c:a', 'flac')
    for output, options in [
        ('fragmented.mp4', ['-movflags', 'frag_keyframe+empty_moov+default_base_moof']),
        ('avc.mov', []), ('avc.mkv', []), ('avc.ts', ['-f', 'mpegts']), ('avc.flv', ['-f', 'flv'])]:
        ff(output, '-i', base, '-c', 'copy', *options)
    ff('mpeg4.avi', '-i', base, '-vf', 'scale=640:360', '-c:v', 'mpeg4', '-q:v', '5', '-threads', '2', '-c:a', 'libmp3lame')
    ff('mpeg2.mpg', '-i', base, '-vf', 'scale=640:360', '-c:v', 'mpeg2video', '-q:v', '5', '-threads', '2', '-c:a', 'mp2', '-f', 'mpeg')
    ff('vp9.webm', '-i', base, '-vf', 'scale=640:360', '-c:v', 'libvpx-vp9', '-deadline', 'realtime', '-cpu-used', '8', '-threads', '2', '-b:v', '500k', '-c:a', 'libopus')
    ff('vp8.webm', '-i', base, '-vf', 'scale=640:360', '-c:v', 'libvpx', '-deadline', 'realtime', '-cpu-used', '8', '-threads', '2', '-b:v', '500k', '-c:a', 'libvorbis')
    ff('av1.mp4', '-i', base, '-vf', 'scale=640:360', '-c:v', 'libaom-av1', '-cpu-used', '8', '-threads', '2', '-row-mt', '1', '-crf', '40', '-c:a', 'copy', '-movflags', '+faststart')
    for codec in ['ac3', 'eac3', 'libopus']:
        ff(codec + '.mkv', '-i', base, '-c:v', 'copy', '-c:a', codec)
    (root / 'test.srt').write_text('1\n00:00:00,000 --> 00:00:18,000\nMPV format fixture\n')
    ff('subtitle-srt.mkv', '-i', base, '-i', root / 'test.srt', '-c', 'copy')
    ff('subtitle-ass.mkv', '-i', base, '-i', root / 'test.srt', '-c:v', 'copy', '-c:a', 'copy', '-c:s', 'ass')
    ff('low.mp4', '-i', base, '-vf', 'scale=640:360', '-c:v', 'libx264', '-preset', 'ultrafast', '-threads', '2',
       '-crf', '32', '-g', '48', '-keyint_min', '48', '-sc_threshold', '0', '-c:a', 'copy', '-movflags', '+faststart')
    for folder, media in [('hls', base), ('hls-low', root / 'low.mp4')]:
        ff(folder + '/index.m3u8', '-i', media, '-c', 'copy', '-f', 'hls', '-hls_time', '2', '-hls_list_size', '0')
    ff('hls-fmp4/index.m3u8', '-i', base, '-c', 'copy', '-f', 'hls', '-hls_time', '2', '-hls_list_size', '0', '-hls_segment_type', 'fmp4')
    (root / 'hls-key').mkdir(exist_ok=True)
    (root / 'hls-key/key.bin').write_bytes(bytes(range(16)))
    (root / 'key-info').write_text('/hls-key/key.bin\n' + str((root / 'hls-key/key.bin').resolve()) + '\n00112233445566778899aabbccddeeff\n')
    ff('hls-key/index.m3u8', '-i', base, '-c', 'copy', '-f', 'hls', '-hls_time', '2', '-hls_list_size', '0', '-hls_key_info_file', root / 'key-info')
    # Absolute fixture segment paths let aliases and redirects share identical bytes.
    for folder in ['hls', 'hls-low', 'hls-fmp4', 'hls-key']:
        p = root / folder / 'index.m3u8'
        text = p.read_text()
        text = re.sub(r'URI="(?!/)([^"]+)"', lambda m: 'URI="/' + folder + '/' + m[1] + '"', text)
        p.write_text('\n'.join('/' + folder + '/' + line if line and not line.startswith(('#', '/')) else line for line in text.splitlines()) + '\n')
    (root / 'master.m3u8').write_text('#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=500000,RESOLUTION=640x360\n/hls-low/index.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=3000000,RESOLUTION=1280x720\n/hls/index.m3u8\n')
    (root / 'image-segments.m3u8').write_text((root / 'hls/index.m3u8').read_text().replace('/hls/', '/image-segments/').replace('.ts', '.jpg'))
    ff('dash/index.mpd', '-i', root / 'low.mp4', '-i', base, '-map', '0:v', '-map', '1:v', '-map', '1:a',
       '-c', 'copy', '-f', 'dash', '-seg_duration', '2', '-adaptation_sets', 'id=0,streams=v id=1,streams=a')
    p = root / 'dash/index.mpd'
    text = p.read_text()
    if '<BaseURL>' not in text:
        text = text.replace('<Period id="0" start="PT0.0S">', '<Period id="0" start="PT0.0S">\n<BaseURL>/dash/</BaseURL>')
        p.write_text(text)
    ff('image.png', '-i', base, '-frames:v', '1', '-update', '1')
    (root / 'error.html').write_text('<html><body>Fixture login required</body></html>')

    cases = []
    def case(name, path, mime=None, expected='play', size=(1280, 720), audio=True, seek=True):
        cases.append(dict(id=name, path=path, mime=mime or '', expected=expected,
                          width=size[0], height=size[1], audio=audio, seek=seek))
    for name, path in [('mp4-avc-aac','avc.mp4'), ('mp4-hevc-aac','hevc.mp4'), ('fragmented-mp4','fragmented.mp4'),
                       ('mov-avc','avc.mov'), ('mkv-avc','avc.mkv'), ('mkv-hevc10-flac','hevc10.mkv'),
                       ('ts-avc-aac','avc.ts'), ('flv-avc-aac','avc.flv')]:
        case(name, '/' + path)
    for name, path in [('avi-mpeg4-mp3','mpeg4.avi'), ('mpegps-mpeg2-mp2','mpeg2.mpg'),
                       ('webm-vp9-opus','vp9.webm'), ('webm-vp8-vorbis','vp8.webm'), ('mp4-av1-aac','av1.mp4')]:
        case(name, '/' + path, size=(640, 360))
    for name in ['ac3', 'eac3', 'libopus', 'subtitle-srt', 'subtitle-ass']:
        case('mkv-' + name, '/' + name + '.mkv')
    for name, path in [('hls-ts','/hls/index.m3u8'), ('hls-fmp4','/hls-fmp4/index.m3u8'),
                       ('hls-aes128','/hls-key/index.m3u8'), ('hls-master','/master.m3u8'), ('dash-auto','/dash/index.mpd')]:
        case(name, path)
    case('hls-php-correct-mime', '/hls-correct.php')
    case('hls-php-image-hint', '/hls-wrong.php', 'application/x-mpegURL')
    case('hls-php-text-hint', '/hls-text.php', 'application/vnd.apple.mpegurl')
    case('dash-php-image-hint', '/dash-wrong.php', 'application/dash+xml')
    case('mp4-no-extension', '/extensionless')
    case('mkv-php-octet', '/container.php')
    case('mp4-image-mime', '/mp4-image.php')
    case('hls-redirect', '/redirect-hls', 'application/x-mpegURL')
    case('dash-redirect', '/redirect-dash', 'application/dash+xml')
    case('hls-image-path-hint', '/playlist.png', 'application/x-mpegURL')
    case('hls-image-segments', '/image-segments.m3u8', 'application/x-mpegURL')
    case('hls-image-mime-no-hint', '/hls-wrong.php', expected='play')
    case('hls-text-mime-no-hint', '/hls-text.php', expected='play')
    case('mp4-mistaken-hls-hint', '/avc.mp4', 'application/x-mpegURL')
    case('actual-image-hls-hint', '/image.png', 'application/x-mpegURL', 'reject', audio=False, seek=False)
    case('html-hls-hint', '/error.html', 'application/x-mpegURL', 'reject', audio=False, seek=False)
    case('actual-image', '/image.png', 'image/png', 'reject', audio=False, seek=False)
    case('html-status-200', '/error.html', expected='reject', audio=False, seek=False)
    case('http-404', '/missing', expected='reject', audio=False, seek=False)
    case('mp4-after-errors', '/avc.mp4')
    (root / 'cases.json').write_text(json.dumps(cases, indent=2) + '\n')
    manifest = {'commands': commands, 'files': {str(p.relative_to(root)): hashlib.sha256(p.read_bytes()).hexdigest()
                for p in sorted(root.rglob('*')) if p.is_file() and p.name != 'fixture-provenance.json'}}
    (root / 'fixture-provenance.json').write_text(json.dumps(manifest, indent=2) + '\n')
    print('Cases:', len(cases))


def serve(root, port):
    mimetypes.add_type('video/mp2t', '.ts')
    aliases = {'/hls-correct.php': ('hls/index.m3u8', 'application/vnd.apple.mpegurl'),
               '/hls-wrong.php': ('hls/index.m3u8', 'image/png'), '/hls-text.php': ('hls/index.m3u8', 'text/plain'),
               '/dash-wrong.php': ('dash/index.mpd', 'image/png'), '/extensionless': ('avc.mp4', 'application/octet-stream'),
               '/container.php': ('avc.mkv', 'application/octet-stream'), '/mp4-image.php': ('avc.mp4', 'image/png'),
               '/playlist.png': ('hls/index.m3u8', 'image/png')}
    class Handler(BaseHTTPRequestHandler):
        def do_HEAD(self): self.send_file(False)
        def do_GET(self): self.send_file(True)
        def send_file(self, body):
            path = urlsplit(self.path).path
            if path in ('/redirect-hls', '/redirect-dash'):
                self.send_response(302)
                self.send_header('Location', '/hls-wrong.php' if path.endswith('hls') else '/dash-wrong.php')
                self.send_header('Content-Length', '0')
                self.end_headers()
                return
            if path.startswith('/image-segments/'):
                filename, mime = 'hls/' + path.rsplit('/', 1)[-1].replace('.jpg', '.ts'), 'image/jpeg'
            else:
                filename, mime = aliases.get(path, (path.lstrip('/'), mimetypes.guess_type(path)[0] or 'application/octet-stream'))
            file = (root / filename).resolve()
            if not file.is_relative_to(root.resolve()) or not file.is_file(): self.send_error(404); return
            size = file.stat().st_size
            start, end, status = 0, size - 1, 200
            value = self.headers.get('Range')
            if value:
                match = re.fullmatch(r'bytes=(\d+)-(\d*)', value)
                if not match: self.send_error(416); return
                start = int(match[1]); end = min(int(match[2]) if match[2] else size - 1, size - 1); status = 206
                if start > end: self.send_error(416); return
            self.send_response(status)
            self.send_header('Content-Type', mime)
            self.send_header('Accept-Ranges', 'bytes')
            self.send_header('Content-Length', str(end - start + 1))
            if status == 206: self.send_header('Content-Range', f'bytes {start}-{end}/{size}')
            self.end_headers()
            if body:
                try:
                    with file.open('rb') as stream:
                        stream.seek(start); remaining = end - start + 1
                        while remaining:
                            data = stream.read(min(65536, remaining))
                            if not data: break
                            self.wfile.write(data); remaining -= len(data)
                except (BrokenPipeError, ConnectionResetError): pass
    ThreadingHTTPServer(('127.0.0.1', port), Handler).serve_forever()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('mode', choices=['generate', 'serve'])
    parser.add_argument('--root', type=Path, required=True)
    parser.add_argument('--port', type=int, default=19985)
    args = parser.parse_args()
    generate(args.root) if args.mode == 'generate' else serve(args.root, args.port)
