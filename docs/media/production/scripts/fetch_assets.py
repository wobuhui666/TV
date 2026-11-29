"""Fetch the content-addressed capture pack listed in assets.json."""
from pathlib import Path
from urllib.request import Request, urlopen
import hashlib
import json
import tarfile
import tempfile

root = Path(__file__).resolve().parents[1]
manifest = json.loads((root / 'assets.json').read_text())
with tempfile.TemporaryDirectory() as work:
    archive = Path(work) / 'assets.tar'
    request = Request(manifest['url'], headers={'User-Agent': 'Mozilla/5.0'})
    digest = hashlib.sha256()
    with urlopen(request, timeout=120) as response, archive.open('wb') as out:
        while block := response.read(1024 * 1024):
            out.write(block)
            digest.update(block)
    if digest.hexdigest() != manifest['sha256']:
        raise RuntimeError('Capture pack checksum mismatch')
    with tarfile.open(archive) as source:
        source.extractall(root, filter='data')
print('Verified capture pack ready')
