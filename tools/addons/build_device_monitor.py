"""Package the optional Monitor using the existing package schema and installer."""
import argparse
import json
from pathlib import Path
import zipfile
from build_device_engine import ROOT, check_jar, encoded, sha


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host-jar', type=Path, default=ROOT / 'testbuild/device-engine/led-scheme-test.jar')
    parser.add_argument('--host-label', default='3.0')
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    host = args.host_jar.resolve()
    check_jar(host, 'com/vjstb/ledscheme/addon/AddonServices.class',
              ['com/vjstb/ledscheme/devicemonitor/', 'com/vjstb/ledscheme/deviceengine/'])
    module = ROOT / 'addons/device-engine-monitor'
    jar = module / 'target/device-monitor.jar'
    check_jar(jar, 'com/vjstb/ledscheme/devicemonitor/DeviceMonitorAddon.class',
              ['com/vjstb/ledscheme/addon/', 'com/vjstb/ledscheme/deviceengine/', 'com/fasterxml/', 'org/junit/'])
    args.output.mkdir(parents=True, exist_ok=True)
    target = args.output / 'device-monitor-0.0.0-any-any.zip'
    if any(args.output.iterdir()):
        raise FileExistsError('Use a fresh output directory')
    platform = {'os': 'any', 'arch': 'any'}
    descriptor = {'schemaVersion': 1, 'id': 'device-monitor', 'version': '0.0.0', 'kind': 'addon',
                  'host': {'addonApi': {'minInclusive': 1, 'maxExclusive': 2}, 'javaRelease': 21,
                           'requiredCapabilities': ['packages.v1', 'addon-read-services.v1', 'addon-resource-leases.v1', 'project-context.v1', 'project-devices.v1', 'project-signal-topology.v1', 'project-diagrams.v1'],
                           'applicationLabels': [args.host_label], 'products': ['ave', 'custom']},
                  'platforms': [platform], 'entry': {'interface': 'ave-addon-v1',
                      'className': 'com.vjstb.ledscheme.devicemonitor.DeviceMonitorAddon', 'jar': 'device-monitor.jar',
                      'classpath': [], 'uiEntry': True},
                  'dependencies': [{'id': 'device-engine', 'range': {'minInclusive': '0.0.0', 'maxExclusive': '0.0.1'}, 'optional': False},
                                   {'id': 'device-manager', 'range': {'minInclusive': '0.0.0', 'maxExclusive': '0.0.1'}, 'optional': True}],
                  'conflicts': [], 'permissions': ['host.services.read', 'host.project.read']}
    files = {'package.json': encoded(descriptor), 'device-monitor.jar': jar.read_bytes(),
             'README.md': (module / 'README.md').read_bytes(), 'GUIDE.md': (module / 'GUIDE.md').read_bytes(),
             'LICENSE.txt': (ROOT / 'addons/device-engine/LOCAL_USE.txt').read_bytes()}
    inventory = [{'path': name, 'bytes': len(data), 'sha256': sha(data)} for name, data in files.items()]
    with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
        for name, data in files.items():
            info = zipfile.ZipInfo(name, (2026, 12, 3, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    archive = {'file': target.name, 'sha256': sha(target.read_bytes()), 'downloadBytes': target.stat().st_size,
               'unpackedBytes': sum(f['bytes'] for f in inventory), 'urls': []}
    asset = {'schemaVersion': 1, 'packageId': 'device-monitor', 'version': '0.0.0', 'platform': platform,
             'archive': archive, 'inventory': inventory,
             'licenses': [{'name': 'Project-owned local R&D; no public redistribution', 'path': 'LICENSE.txt', 'redistribution': 'verified'}]}
    (args.output / 'device-monitor.asset.json').write_bytes(encoded(asset))
    measurements = {'host': str(host), 'hostSha256': sha(host.read_bytes()), 'hostBytes': host.stat().st_size,
                    'applicationLabel': args.host_label, 'localDevelopmentOnly': True, 'archive': archive, 'inventory': inventory}
    (args.output / 'measurements.json').write_bytes(encoded(measurements))
    print(json.dumps(measurements, ensure_ascii=False))


if __name__ == '__main__':
    main()
