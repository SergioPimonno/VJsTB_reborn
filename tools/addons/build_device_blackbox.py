"""Package the local Windows x64 Black Box with OS-specific private SQLite runtime."""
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
              ['com/vjstb/ledscheme/blackbox/', 'org/sqlite/'])
    module = ROOT / 'addons/device-engine-blackbox'
    jar = module / 'target/device-blackbox.jar'
    check_jar(jar, 'com/vjstb/ledscheme/blackbox/DeviceBlackBoxAddon.class',
              ['com/vjstb/ledscheme/addon/', 'com/vjstb/ledscheme/deviceengine/', 'com/fasterxml/', 'org/sqlite/', 'org/junit/'])
    names = ['sqlite-jdbc-3.54.1.0-without-natives.jar', 'sqlite-jdbc-3.54.1.0-natives-windows.jar']
    libs = {f'lib/{name}': (module / 'target/lib' / name).read_bytes() for name in names}
    with zipfile.ZipFile(module / 'target/lib' / names[0]) as driver:
        if any(name.startswith('org/sqlite/native/') for name in driver.namelist()):
            raise ValueError('Core SQLite jar unexpectedly contains native libraries')
        licenses = {f'licenses/sqlite-{name}.txt': driver.read(f'META-INF/maven/org.xerial/sqlite-jdbc/{name}')
                    for name in ['LICENSE', 'LICENSE.zentus']}
    with zipfile.ZipFile(module / 'target/lib' / names[1]) as native:
        if 'org/sqlite/native/Windows/x86_64/sqlitejdbc.dll' not in native.namelist():
            raise ValueError('Windows x64 SQLite runtime missing')
    args.output.mkdir(parents=True, exist_ok=True)
    if any(args.output.iterdir()):
        raise FileExistsError('Use a fresh output directory')
    platform = {'os': 'windows', 'arch': 'x64'}
    descriptor = {'schemaVersion': 1, 'id': 'device-blackbox', 'version': '0.0.0', 'kind': 'addon',
                  'host': {'addonApi': {'minInclusive': 1, 'maxExclusive': 2}, 'javaRelease': 21,
                           'requiredCapabilities': ['packages.v1', 'addon-read-services.v1', 'project-context.v1'],
                           'applicationLabels': [args.host_label], 'products': ['ave', 'custom']},
                  'platforms': [platform], 'entry': {'interface': 'ave-addon-v1',
                      'className': 'com.vjstb.ledscheme.blackbox.DeviceBlackBoxAddon', 'jar': 'device-blackbox.jar',
                      'classpath': list(libs), 'uiEntry': True},
                  'dependencies': [{'id': 'device-engine', 'range': {'minInclusive': '0.0.0', 'maxExclusive': '0.0.1'}, 'optional': False}],
                  'conflicts': [], 'permissions': ['host.services.read', 'host.project.read', 'native.runtime']}
    files = {'package.json': encoded(descriptor), 'device-blackbox.jar': jar.read_bytes(), **libs, **licenses,
             'README.md': (module / 'README.md').read_bytes(), 'GUIDE.md': (module / 'GUIDE.md').read_bytes(),
             'LICENSE.txt': (ROOT / 'addons/device-engine/LOCAL_USE.txt').read_bytes()}
    inventory = [{'path': name, 'bytes': len(data), 'sha256': sha(data)} for name, data in files.items()]
    target = args.output / 'device-blackbox-0.0.0-windows-x64.zip'
    with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
        for name, data in files.items():
            info = zipfile.ZipInfo(name, (2026, 12, 4, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
            archive.writestr(info, data)
    archive = {'file': target.name, 'sha256': sha(target.read_bytes()), 'downloadBytes': target.stat().st_size,
               'unpackedBytes': sum(f['bytes'] for f in inventory), 'urls': []}
    asset = {'schemaVersion': 1, 'packageId': 'device-blackbox', 'version': '0.0.0', 'platform': platform,
             'archive': archive, 'inventory': inventory,
             'licenses': [{'name': 'Project-owned local R&D', 'path': 'LICENSE.txt', 'redistribution': 'verified'},
                          {'name': 'SQLite JDBC Apache-2.0', 'path': 'licenses/sqlite-LICENSE.txt', 'redistribution': 'verified'},
                          {'name': 'SQLite JDBC Zentus license', 'path': 'licenses/sqlite-LICENSE.zentus.txt', 'redistribution': 'verified'}]}
    (args.output / 'device-blackbox.asset.json').write_bytes(encoded(asset))
    measurements = {'host': str(host), 'hostSha256': sha(host.read_bytes()), 'hostBytes': host.stat().st_size,
                    'applicationLabel': args.host_label, 'localDevelopmentOnly': True, 'archive': archive, 'inventory': inventory}
    (args.output / 'measurements.json').write_bytes(encoded(measurements))
    print(json.dumps(measurements, ensure_ascii=False))


if __name__ == '__main__':
    main()
