"""Package the tested offline EDID UI and reader without changing the host or installing it."""
import argparse
import json
from pathlib import Path
import zipfile
from build_device_engine import ROOT, check_jar, encoded, sha


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host-jar', type=Path, default=ROOT / 'testbuild/device-engine/led-scheme-test.jar')
    parser.add_argument('--host-label', default='3.0', help='Exact local host label; preflight verifies it at installation')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    host = args.host_jar.resolve()
    check_jar(host, 'com/vjstb/ledscheme/addon/ManagedPackageSet.class',
              ['com/vjstb/ledscheme/edidui/', 'com/vjstb/ledscheme/deviceedid/'])
    ui = ROOT / 'addons/device-engine-edid-ui/target/edid-manager.jar'
    reader = ROOT / 'addons/device-engine-edid/target/edid-reader.jar'
    check_jar(ui, 'com/vjstb/ledscheme/edidui/EdidManagerAddon.class',
              ['com/vjstb/ledscheme/addon/', 'com/vjstb/ledscheme/deviceedid/', 'org/junit/'])
    check_jar(reader, 'com/vjstb/ledscheme/deviceedid/EdidReader.class',
              ['com/vjstb/ledscheme/edidui/', 'com/vjstb/ledscheme/addon/', 'org/junit/'])
    args.output.mkdir(parents=True, exist_ok=True)
    target = args.output / 'edid-manager-0.0.0-any-any.zip'
    if target.exists() or (args.output / 'measurements.json').exists():
        raise FileExistsError('Use a fresh output directory')
    platform = {'os': 'any', 'arch': 'any'}
    descriptor = {'schemaVersion': 1, 'id': 'edid-manager', 'version': '0.0.0', 'kind': 'addon',
                  'host': {'addonApi': {'minInclusive': 1, 'maxExclusive': 2}, 'javaRelease': 21,
                           'requiredCapabilities': ['packages.v1'], 'applicationLabels': [args.host_label],
                           'products': ['ave', 'custom']},
                  'platforms': [platform], 'entry': {'interface': 'ave-addon-v1',
                      'className': 'com.vjstb.ledscheme.edidui.EdidManagerAddon', 'jar': 'edid-manager.jar',
                      'classpath': ['edid-reader.jar'], 'uiEntry': True},
                  'dependencies': [], 'conflicts': [], 'permissions': []}
    files = {'package.json': encoded(descriptor), 'edid-manager.jar': ui.read_bytes(),
             'edid-reader.jar': reader.read_bytes(),
             'README.md': (ROOT / 'addons/device-engine-edid-ui/README.md').read_bytes(),
             'TEMPLATE_FORMAT.md': (ROOT / 'addons/device-engine-edid-ui/TEMPLATE_FORMAT.md').read_bytes(),
             'LICENSE.txt': (ROOT / 'addons/device-engine/LOCAL_USE.txt').read_bytes()}
    inventory = [{'path': name, 'bytes': len(data), 'sha256': sha(data)} for name, data in files.items()]
    with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
        for name, data in files.items():
            info = zipfile.ZipInfo(name, (2026, 12, 2, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    archive = {'file': target.name, 'sha256': sha(target.read_bytes()), 'downloadBytes': target.stat().st_size,
               'unpackedBytes': sum(f['bytes'] for f in inventory), 'urls': []}
    asset = {'schemaVersion': 1, 'packageId': 'edid-manager', 'version': '0.0.0', 'platform': platform,
             'archive': archive, 'inventory': inventory,
             'licenses': [{'name': 'Project-owned local R&D; no public redistribution',
                           'path': 'LICENSE.txt', 'redistribution': 'verified'}]}
    (args.output / 'edid-manager.asset.json').write_bytes(encoded(asset))
    measurements = {'host': str(host), 'hostSha256': sha(host.read_bytes()), 'hostBytes': host.stat().st_size,
                    'applicationLabel': args.host_label, 'localDevelopmentOnly': True,
                    'archive': archive, 'inventory': inventory}
    (args.output / 'measurements.json').write_bytes(encoded(measurements))
    print(json.dumps(measurements, ensure_ascii=False))


if __name__ == '__main__':
    main()
