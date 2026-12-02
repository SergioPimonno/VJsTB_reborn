"""Read-only byte/hash inventory for optional packages and their matching host.

Measures artifacts supplied explicitly; it does not install software or infer
that a directory is a clean installation. Use the same command for before/after.
"""
import argparse
import hashlib
import json
from datetime import datetime, timezone
from pathlib import Path
import zipfile


def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def measure(path):
    path = path.resolve(strict=True)
    if path.is_file():
        result = {'path': str(path), 'bytes': path.stat().st_size, 'sha256': digest(path)}
        if zipfile.is_zipfile(path):
            with zipfile.ZipFile(path) as archive:
                entries = [e for e in archive.infolist() if not e.is_dir()]
                result['archive_file_count'] = len(entries)
                result['archive_unpacked_bytes'] = sum(e.file_size for e in entries)
                result['device_engine_entries'] = [e.filename for e in entries
                    if 'deviceengine' in e.filename.lower() or '/device/engine/' in e.filename.lower()]
        return result
    entries = []
    for file in sorted(path.rglob('*')):
        if file.is_symlink():
            raise ValueError(f'Cannot inventory a link as package bytes: {file}')
        if file.is_file():
            entries.append({'path': file.relative_to(path).as_posix(),
                            'bytes': file.stat().st_size, 'sha256': digest(file)})
    result = {'path': str(path), 'bytes': sum(f['bytes'] for f in entries),
              'file_count': len(entries), 'files': entries}
    runtime = path / 'runtime' / 'release'
    if runtime.is_file():
        result['runtime_release'] = runtime.read_text(encoding='utf-8').strip().splitlines()
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--artifact', action='append', required=True, metavar='LABEL=PATH')
    parser.add_argument('--identity', required=True, help='Build/profile identity; do not infer from a filename')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    artifacts = {}
    for spec in args.artifact:
        label, value = spec.split('=', 1)
        if not label or label in artifacts:
            raise ValueError('Artifact labels must be unique and non-empty')
        artifacts[label] = measure(Path(value))
    report = {'schemaVersion': 1, 'measuredAt': datetime.now(timezone.utc).isoformat(),
              'identity': args.identity, 'method': 'file bytes, SHA-256; no install or runtime inference',
              'artifacts': artifacts}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(json.dumps({label: {k: v for k, v in data.items() if k not in ('files', 'runtime_release')}
                      for label, data in artifacts.items()}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
