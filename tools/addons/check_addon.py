"""Exercise an installed addon through host SDK handlers, using an isolated data directory.

The plugin JAR is deliberately absent from javac/java classpaths. AddonManager
must discover it in the per-run installation directory. No 1C or network access.
"""
from pathlib import Path
import argparse
from datetime import datetime, timezone
import hashlib
import os
import shutil
import subprocess
import sys
import uuid
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def check(host: Path, addon: Path, snapshot: Path, java_home: Path) -> Path:
    host, addon, snapshot = host.resolve(), addon.resolve(), snapshot.resolve()
    with zipfile.ZipFile(host) as archive:
        names = set(archive.namelist())
        if "com/vjstb/ledscheme/addon/AddonManager.class" not in names:
            raise ValueError("Host JAR has no addon SDK; build it first.")
        if any(name.startswith(("com/vjstb/ledscheme/equipment/", "com/vjstb/ledscheme/service/onec/")) for name in names):
            raise ValueError("Host JAR still contains optional company equipment classes.")
    with zipfile.ZipFile(addon) as archive:
        names = set(archive.namelist())
        if "META-INF/services/com.vjstb.ledscheme.addon.AveAddon" not in names:
            raise ValueError("Addon JAR has no ServiceLoader provider declaration.")
        if "com/vjstb/ledscheme/addon/AveAddon.class" in names:
            raise ValueError("Addon must share the host SDK, not bundle its own copy.")
    if not snapshot.is_file():
        raise ValueError(f"Snapshot is missing: {snapshot}")
    stamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")
    run = ROOT / "testbuild" / "company-equipment-smoke" / f"{stamp}-{uuid.uuid4().hex[:8]}"
    classes = run / "classes"
    installation = run / "addons"
    classes.mkdir(parents=True)
    installation.mkdir()
    shutil.copy2(addon, installation / "company-equipment.jar")
    java = java_home / "bin" / ("java.exe" if os.name == "nt" else "java")
    javac = java_home / "bin" / ("javac.exe" if os.name == "nt" else "javac")
    subprocess.run([str(javac), "-encoding", "UTF-8", "-cp", str(host), "-d", str(classes),
                    str(Path(__file__).with_name("AddonSmokeProbe.java"))], check=True, timeout=60)
    log_path = run / "addon-smoke.log"
    print(f"Package acceptance log: {log_path}", flush=True)
    with log_path.open("w", encoding="utf-8") as log:
        log.write(f"Started UTC: {datetime.now(timezone.utc).isoformat()}\n")
        for label, path in (("Host", host), ("Addon", addon), ("Snapshot", snapshot)):
            log.write(f"{label}: {path}\n{label} SHA256: {hashlib.sha256(path.read_bytes()).hexdigest()}\n")
        log.flush()
        result = subprocess.run([str(java), "-Dfile.encoding=UTF-8", "-Djava.awt.headless=true", "-cp",
                                 os.pathsep.join((str(host), str(classes))), "AddonSmokeProbe",
                                 str(installation), str(snapshot), str(run)],
                                stdout=log, stderr=subprocess.STDOUT, timeout=120)
        log.write(f"Finished UTC: {datetime.now(timezone.utc).isoformat()}\nExit code: {result.returncode}\n")
    print(log_path.read_text(encoding="utf-8"), end="", flush=True)
    result.check_returncode()
    return run


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host-jar", type=Path, default=ROOT / "testbuild/led-scheme-test.jar")
    parser.add_argument("--addon-jar", type=Path, default=ROOT / "testbuild/addons/company-equipment.jar")
    parser.add_argument("--snapshot", type=Path, default=ROOT / "testbuild/ave_tb-1c/equipment-snapshot.json")
    parser.add_argument("--java-home", type=Path, default=Path("C:/Program Files/Java/jdk-21.0.10"))
    args = parser.parse_args()
    try:
        run = check(args.host_jar, args.addon_jar, args.snapshot, args.java_home)
    except (OSError, ValueError, zipfile.BadZipFile, subprocess.SubprocessError) as error:
        print(f"Addon package acceptance failed: {error}", file=sys.stderr)
        return 1
    print(f"Addon package acceptance passed. Evidence: {run}", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
