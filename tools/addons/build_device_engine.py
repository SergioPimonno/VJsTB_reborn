"""Build two local optional packages; never install, publish or change the product version.

The host must be assembled separately by snapshot-and-build.sh. Package 0.0.0 is a
local development coordinate. Rebuilt bytes belong in a fresh test installation.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def sha(data):
    return hashlib.sha256(data).hexdigest()


def encoded(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + '\n').encode('utf-8')


def check_jar(path, required, forbidden):
    with zipfile.ZipFile(path) as archive:
        names = archive.namelist()
        if required not in names or any(n.startswith(prefix) for n in names for prefix in forbidden):
            raise ValueError(f'Classpath separation failed: {path}')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host-jar', type=Path, default=ROOT / 'testbuild/device-engine/led-scheme-test.jar')
    parser.add_argument('--output', type=Path, required=True)
    parser.add_argument('--java-home', type=Path, default=Path('C:/Program Files/Java/jdk-21.0.10'))
    candidates = sorted(Path('C:/Program Files/JetBrains').glob('IntelliJ*/plugins/maven/lib/maven3/bin/mvn.cmd'))
    parser.add_argument('--maven', type=Path, default=candidates[-1] if candidates else None)
    parser.add_argument('--skip-build', action='store_true', help='Package already tested JARs')
    args = parser.parse_args()
    host = args.host_jar.resolve()
    check_jar(host, 'com/vjstb/ledscheme/addon/ManagedPackageSet.class',
              ['com/vjstb/ledscheme/deviceengine/', 'com/vjstb/ledscheme/devicefixture/'])
    env = dict(os.environ, JAVA_HOME=str(args.java_home))
    if not args.skip_build:
        if not args.maven:
            parser.error('Specify --maven')
        for module in ('device-engine', 'device-engine-fixture'):
            subprocess.run([str(args.maven), '-B', '-ntp', f'-Dave.host.jar={host}',
                            '-DargLine=-Djava.awt.headless=true', 'verify'],
                           cwd=ROOT / 'addons' / module, env=env, check=True)
    label = re.search(r'VERSION\s*=\s*"([^"]+)"',
                      (ROOT / 'core/src/main/java/com/vjstb/ledscheme/AppInfo.java').read_text('utf-8')).group(1)
    platform = {'os': 'any', 'arch': 'any'}
    packages = [
        ('device-engine', 'device-engine', 'addon', 'device-engine.jar',
         'com.vjstb.ledscheme.deviceengine.DeviceEngineAddon', 'ave-addon-v1', []),
        ('fixture-adapter', 'device-engine-fixture', 'adapter', 'fixture-adapter.jar',
         'com.vjstb.ledscheme.devicefixture.FixtureAdapterFactory', 'device-adapter-v1',
         [{'id': 'device-engine', 'range': {'minInclusive': '0.0.0', 'maxExclusive': '0.0.1'}, 'optional': False}])]
    args.output.mkdir(parents=True, exist_ok=True)
    results = []
    for package_id, module, kind, jar_name, provider, interface, dependencies in packages:
        jar = ROOT / 'addons' / module / 'target' / jar_name
        forbidden = ['com/vjstb/ledscheme/addon/', 'com/fasterxml/', 'org/junit/']
        forbidden += ['com/vjstb/ledscheme/devicefixture/'] if kind == 'addon' else ['com/vjstb/ledscheme/deviceengine/']
        check_jar(jar, provider.replace('.', '/') + '.class', forbidden)
        descriptor = {'schemaVersion': 1, 'id': package_id, 'version': '0.0.0', 'kind': kind,
                      'host': {'addonApi': {'minInclusive': 1, 'maxExclusive': 2}, 'javaRelease': 21,
                               'requiredCapabilities': ['packages.v1', 'addon-read-services.v1', 'addon-resource-leases.v1'] if kind == 'addon' else ['packages.v1'], 'applicationLabels': [label],
                               'products': ['ave', 'custom']},
                      'platforms': [platform], 'entry': {'interface': interface, 'className': provider,
                                                        'jar': jar_name, 'classpath': [], 'uiEntry': kind == 'addon'},
                      'dependencies': dependencies, 'conflicts': [], 'permissions': []}
        files = {'package.json': encoded(descriptor), jar_name: jar.read_bytes(),
                 'LICENSE.txt': (ROOT / 'addons/device-engine/LOCAL_USE.txt').read_bytes(),
                 'README.md': (ROOT / 'addons/device-engine/README.md').read_bytes()}
        inventory = [{'path': name, 'bytes': len(data), 'sha256': sha(data)} for name, data in files.items()]
        filename = f'{package_id}-0.0.0-any-any.zip'
        target = args.output / filename
        if target.exists():
            raise FileExistsError(f'Use a fresh output directory: {target}')
        with zipfile.ZipFile(target, 'w', compression=zipfile.ZIP_DEFLATED) as archive:
            for name, data in files.items():
                info = zipfile.ZipInfo(name, (2026, 12, 2, 0, 0, 0)); info.compress_type = zipfile.ZIP_DEFLATED
                archive.writestr(info, data)
        data = target.read_bytes()
        asset = {'schemaVersion': 1, 'packageId': package_id, 'version': '0.0.0', 'platform': platform,
                 'archive': {'file': filename, 'sha256': sha(data), 'downloadBytes': len(data),
                             'unpackedBytes': sum(f['bytes'] for f in inventory), 'urls': []},
                 'inventory': inventory,
                 'licenses': [{'name': 'Project-owned local development fixtures; no public redistribution',
                               'path': 'LICENSE.txt', 'redistribution': 'verified'}]}
        (args.output / f'{package_id}.asset.json').write_bytes(encoded(asset))
        results.append({'id': package_id, 'archive': str(target.resolve()), 'jarBytes': jar.stat().st_size, **asset['archive']})
    manifest = {'localDevelopmentOnly': True, 'host': str(host), 'hostSha256': sha(host.read_bytes()),
                'hostBytes': host.stat().st_size, 'applicationLabel': label,
                'packages': results, 'firstInstallPackageBytes': sum(p['downloadBytes'] for p in results),
                'firstInstallPayloadBytes': sum(p['unpackedBytes'] for p in results)}
    (args.output / 'measurements.json').write_bytes(encoded(manifest))
    print(json.dumps(manifest, ensure_ascii=False))


if __name__ == '__main__':
    main()
