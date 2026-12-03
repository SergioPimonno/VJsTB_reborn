"""Package the optional offline Signal Inspector UI, preserving the host and old bundles."""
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
    check_jar(host, 'com/vjstb/ledscheme/addon/ManagedPackageSet.class',
              ['com/vjstb/ledscheme/signalui/', 'com/vjstb/ledscheme/devicesignal/'])
    check_jar(host, 'com/vjstb/ledscheme/addon/ProjectReadView$SignalTopology.class', [])
    ui = ROOT / 'addons/device-engine-signal-ui/target/signal-inspector-ui.jar'
    core = ROOT / 'addons/device-engine-signal/target/signal-inspector.jar'
    check_jar(ui, 'com/vjstb/ledscheme/signalui/SignalInspectorAddon.class',
              ['com/vjstb/ledscheme/addon/', 'com/vjstb/ledscheme/devicesignal/', 'org/junit/'])
    check_jar(core, 'com/vjstb/ledscheme/devicesignal/CapabilityProfileJson.class',
              ['com/vjstb/ledscheme/addon/', 'com/vjstb/ledscheme/signalui/', 'org/junit/'])
    args.output.mkdir(parents=True, exist_ok=True)
    target = args.output / 'signal-inspector-0.0.0-any-any.zip'
    if target.exists() or (args.output / 'measurements.json').exists():
        raise FileExistsError('Use a fresh output directory')
    platform = {'os': 'any', 'arch': 'any'}
    descriptor = {'schemaVersion': 1, 'id': 'signal-inspector', 'version': '0.0.0', 'kind': 'addon',
                  'host': {'addonApi': {'minInclusive': 1, 'maxExclusive': 2}, 'javaRelease': 21,
                           'requiredCapabilities': ['packages.v1', 'project-context.v1', 'project-signal-topology.v1'], 'applicationLabels': [args.host_label],
                           'products': ['ave', 'custom']},
                  'platforms': [platform], 'entry': {'interface': 'ave-addon-v1',
                      'className': 'com.vjstb.ledscheme.signalui.SignalInspectorAddon', 'jar': 'signal-inspector-ui.jar',
                      'classpath': ['signal-inspector.jar'], 'uiEntry': True},
                  'dependencies': [], 'conflicts': [], 'permissions': []}
    files = {'package.json': encoded(descriptor), 'signal-inspector-ui.jar': ui.read_bytes(),
             'signal-inspector.jar': core.read_bytes(),
             'README.md': (ROOT / 'addons/device-engine-signal-ui/README.md').read_bytes(),
             'PROFILE_FORMAT.md': (ROOT / 'addons/device-engine-signal/README.md').read_bytes(),
             'LICENSE.txt': (ROOT / 'addons/device-engine/LOCAL_USE.txt').read_bytes()}
    inventory = [{'path': name, 'bytes': len(data), 'sha256': sha(data)} for name, data in files.items()]
    with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
        for name, data in files.items():
            info = zipfile.ZipInfo(name, (2026, 12, 3, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    archive = {'file': target.name, 'sha256': sha(target.read_bytes()), 'downloadBytes': target.stat().st_size,
               'unpackedBytes': sum(f['bytes'] for f in inventory), 'urls': []}
    asset = {'schemaVersion': 1, 'packageId': 'signal-inspector', 'version': '0.0.0', 'platform': platform,
             'archive': archive, 'inventory': inventory,
             'licenses': [{'name': 'Project-owned local R&D; no public redistribution',
                           'path': 'LICENSE.txt', 'redistribution': 'verified'}]}
    (args.output / 'signal-inspector.asset.json').write_bytes(encoded(asset))
    measurements = {'host': str(host), 'hostSha256': sha(host.read_bytes()), 'hostBytes': host.stat().st_size,
                    'applicationLabel': args.host_label, 'localDevelopmentOnly': True, 'archive': archive, 'inventory': inventory}
    (args.output / 'measurements.json').write_bytes(encoded(measurements))
    print(json.dumps(measurements, ensure_ascii=False))


if __name__ == '__main__':
    main()
