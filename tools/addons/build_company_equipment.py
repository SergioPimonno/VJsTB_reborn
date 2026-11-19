"""Build and package the optional company equipment JAR against an assembled AVE host.

Does not change the installed application or the user's addon directory. The
install/uninstall commands in the resulting ZIP are run by the user explicitly.
"""
from pathlib import Path
import argparse
import os
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def build(host, maven, java_home):
    host = host.resolve()
    with zipfile.ZipFile(host) as archive:
        names = set(archive.namelist())
        if 'com/vjstb/ledscheme/addon/AveAddon.class' not in names:
            raise ValueError('Host has no addon SDK. Rebuild the AVE test host first.')
        if 'com/vjstb/ledscheme/equipment/CompanyEquipmentAddon.class' in names:
            raise ValueError('Company addon must not be bundled in the host.')
    env = dict(os.environ, JAVA_HOME=str(java_home))
    # Generated test fixtures belong to the workspace; resolving Windows profile
    # ancestors can be unavailable to the restricted test runner.
    test_tmp = ROOT / 'testbuild/addon-test-tmp'
    test_tmp.mkdir(parents=True, exist_ok=True)
    env.update(TEMP=str(test_tmp), TMP=str(test_tmp))
    subprocess.run([str(maven), '-o', f'-Dmaven.repo.local={ROOT / "testbuild/maven-repository"}',
                    f'-Dave.host.jar={host}', f'-DargLine=-Djava.io.tmpdir={test_tmp.as_posix()}',
                    '-Djava.awt.headless=false', 'clean', 'verify'],
                   cwd=ROOT / 'addons/company-equipment', env=env, check=True)
    addon = ROOT / 'addons/company-equipment/target/company-equipment.jar'
    with zipfile.ZipFile(addon) as archive:
        names = set(archive.namelist())
        if 'META-INF/services/com.vjstb.ledscheme.addon.AveAddon' not in names:
            raise ValueError('Addon has no provider declaration.')
        if 'com/vjstb/ledscheme/addon/AveAddon.class' in names:
            raise ValueError('Addon must use the host SDK, not bundle another copy.')
    return package_addon(addon)


def package_addon(addon):
    output = ROOT / 'testbuild/company-equipment-package'
    output.mkdir(parents=True, exist_ok=True)
    shutil.copy2(addon, output / addon.name)
    shutil.copy2(ROOT / 'addons/company-equipment/README.md', output / 'README.md')
    shutil.copy2(ROOT / 'addons/company-equipment/AGENT_API.md', output / 'AGENT_API.md')
    shutil.copy2(ROOT / 'docs/1c-integration/examples/equipment-snapshot.json', output / 'demo-snapshot.json')
    for name in ('Install.cmd', 'Uninstall.cmd'):
        shutil.copy2(ROOT / 'tools/addons' / name, output / name)
    installed_test = ROOT / 'testbuild/addons'
    installed_test.mkdir(parents=True, exist_ok=True)
    shutil.copy2(addon, installed_test / addon.name)
    archive_path = ROOT / 'testbuild/company-equipment.zip'
    with zipfile.ZipFile(archive_path, 'w', zipfile.ZIP_DEFLATED) as archive:
        for name in ('company-equipment.jar', 'README.md', 'AGENT_API.md', 'demo-snapshot.json', 'Install.cmd', 'Uninstall.cmd'):
            archive.write(output / name, f'company-equipment/{name}')
    print(f'Optional addon package: {archive_path}', flush=True)
    return archive_path


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--host-jar', type=Path, default=ROOT / 'testbuild/led-scheme-test.jar')
    parser.add_argument('--java-home', type=Path, default=Path('C:/Program Files/Java/jdk-21.0.10'))
    candidates = sorted(Path('C:/Program Files/JetBrains').glob('IntelliJ*/plugins/maven/lib/maven3/bin/mvn.cmd'))
    parser.add_argument('--maven', type=Path, default=candidates[-1] if candidates else None)
    args = parser.parse_args()
    if not args.maven:
        parser.error('Specify --maven')
    build(args.host_jar, args.maven, args.java_home)
