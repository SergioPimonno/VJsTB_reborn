"""Build a portable local Windows agent artifact (not a host-addon installer manifest)."""
import argparse
import json
from pathlib import Path
import zipfile
from build_device_engine import ROOT, encoded, sha

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--output', type=Path, required=True)
args = parser.parse_args()
args.output.mkdir(parents=True, exist_ok=True)
if any(args.output.iterdir()):
    raise FileExistsError('Use a fresh output directory')
module = ROOT / 'native/server-agent'
files = {'ave_tb_server_agent.exe': (module/'build/ave_tb_server_agent.exe').read_bytes(),
         'provision.ps1': (module/'provision.ps1').read_bytes(),
         'remove-identity.ps1': (module/'remove-identity.ps1').read_bytes(),
         'README.md': (module/'README.md').read_bytes(),
         'LICENSE.txt': (ROOT/'addons/device-engine/LOCAL_USE.txt').read_bytes()}
if files['ave_tb_server_agent.exe'][:2] != b'MZ':
    raise ValueError('Native executable is missing')
archive = args.output/'ave-server-agent-0.0.0-windows-x64.zip'
with zipfile.ZipFile(archive, 'w', compression=zipfile.ZIP_DEFLATED) as target:
    for name, data in files.items():
        info = zipfile.ZipInfo(name, (2026, 12, 4, 0, 0, 0))
        info.compress_type = zipfile.ZIP_DEFLATED
        target.writestr(info, data)
host = ROOT/'testbuild/device-engine/led-scheme-test.jar'
measurement = {'artifactType': 'standalone-local-development-tool', 'version': '0.0.0', 'protocol': 1,
               'platform': 'windows-x64', 'autoInstall': False, 'nativeSdkBundled': False,
               'archive': {'file': archive.name, 'bytes': archive.stat().st_size, 'sha256': sha(archive.read_bytes())},
               'unpackedBytes': sum(map(len, files.values())),
               'inventory': [{'path': name, 'bytes': len(data), 'sha256': sha(data)} for name, data in files.items()],
               'hostBytes': host.stat().st_size, 'hostSha256': sha(host.read_bytes()), 'baseJarDeltaBytes': 0}
(args.output/'measurements.json').write_bytes(encoded(measurement))
print(json.dumps(measurement))
