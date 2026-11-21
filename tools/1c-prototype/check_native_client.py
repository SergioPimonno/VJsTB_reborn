"""Read-only assembled Java client -> running native 1C gateway -> Excel check.

Start Start-Prototype.cmd in the normal Windows session first. This script
neither starts 1C nor substitutes its responses; --endpoint must explicitly
identify the already running local gateway. Expected data are the demo seed.
"""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import os
from pathlib import Path
import subprocess
import sys
from urllib.parse import urlsplit
import zipfile

from check_client_transport import java_tool, client_classpath
from runtime import PROJECT_ROOT


def check(jar: Path, java_home: Path | None, endpoint: str) -> Path:
    address = urlsplit(endpoint)
    if (address.scheme != "http" or address.hostname != "127.0.0.1" or not address.port
            or address.username is not None or address.password is not None
            or address.query or address.fragment or address.path not in ("", "/")):
        raise ValueError("Укажите локальный адаптер явно, например http://127.0.0.1:8766")
    jar = jar.resolve()
    classpath = client_classpath(jar)
    output = PROJECT_ROOT / "testbuild" / "ave_tb-1c" / "native-client-check"
    classes = output / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    helper = Path(__file__).with_name("ClientNativeProbe.java")
    subprocess.run([java_tool("javac", java_home), "-encoding", "UTF-8", "-cp", classpath,
                    "-d", str(classes), str(helper)], check=True, timeout=60)
    report = output / "native-1c-lists.xlsx"
    log_path = output / "native-client-check.log"
    print(f"Журнал проверки: {log_path}", flush=True)
    with log_path.open("w", encoding="utf-8") as log:
        log.write(f"Started UTC: {datetime.now(timezone.utc).isoformat()}\n")
        log.write(f"Endpoint: {endpoint}\nJAR: {jar}\n")
        log.write(f"JAR SHA256: {hashlib.sha256(jar.read_bytes()).hexdigest()}\n")
        log.flush()
        result = subprocess.run([java_tool("java", java_home), "-Dfile.encoding=UTF-8", "-cp",
                                 os.pathsep.join([classpath, str(classes)]), "ClientNativeProbe", endpoint,
                                 str(PROJECT_ROOT / "docs" / "1c-integration" / "examples"), str(report)],
                                stdout=log, stderr=subprocess.STDOUT, timeout=600)
        log.write(f"Finished UTC: {datetime.now(timezone.utc).isoformat()}\nExit code: {result.returncode}\n")
    print(log_path.read_text(encoding="utf-8"), end="", flush=True)
    result.check_returncode()
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--endpoint", required=True, help="Already running local native gateway, e.g. http://127.0.0.1:8766")
    parser.add_argument("--jar", type=Path, default=PROJECT_ROOT / "testbuild" / "led-scheme-test.jar")
    default_home = os.environ.get("JAVA_HOME")
    parser.add_argument("--java-home", type=Path, default=Path(default_home) if default_home else None)
    args = parser.parse_args()
    print("Проверка через работающую настоящую тестовую 1С. Только чтение и формирование Excel.", flush=True)
    try:
        report = check(args.jar, args.java_home, args.endpoint)
    except (OSError, ValueError, zipfile.BadZipFile, subprocess.SubprocessError) as exc:
        print(f"Сквозная проверка не пройдена: {exc}", file=sys.stderr)
        return 1
    print(f"Сквозная проверка Java → HTTP → 1С → Excel пройдена. Отчёт: {report}", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
