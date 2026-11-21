"""Exercise the built Java client over loopback HTTP using FIXED JSON fixtures.

This is NOT a native 1C test. The actual gateway handler and Java HTTP client
are used, but the database callable is deliberately replaced with fixed
synthetic responses. No 1C process is launched and no stock is calculated here.
"""
from __future__ import annotations

import argparse
import copy
from http.server import ThreadingHTTPServer
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import threading
import zipfile

from gateway import Dispatcher, handler_for
from runtime import NativeError, PROJECT_ROOT


def java_tool(name: str, java_home: Path | None) -> str:
    suffix = ".exe" if os.name == "nt" else ""
    if java_home:
        candidate = java_home / "bin" / (name + suffix)
        if candidate.is_file():
            return str(candidate)
        raise ValueError(f"Не найден {candidate}")
    found = shutil.which(name)
    if found:
        return found
    raise ValueError(f"Не найден {name}. Укажите --java-home с каталогом JDK 21.")


def client_classpath(jar: Path) -> str:
    """Legacy protocol now lives only in the separately installed equipment package."""
    with zipfile.ZipFile(jar) as archive:
        if "com/vjstb/ledscheme/service/onec/OneCClient.class" in archive.namelist():
            return str(jar)
    addon = PROJECT_ROOT / "testbuild" / "addons" / "company-equipment.jar"
    with zipfile.ZipFile(addon) as archive:
        if "com/vjstb/ledscheme/service/onec/OneCClient.class" not in archive.namelist():
            raise ValueError("В пакете надстройки нет совместимости с первым стендом 1С.")
    return os.pathsep.join([str(jar), str(addon)])


def check(jar: Path, java_home: Path | None) -> Path:
    jar = jar.resolve()
    classpath = client_classpath(jar)
    fixtures = PROJECT_ROOT / "addons" / "company-equipment" / "src" / "test" / "resources" / "onec"
    catalog = json.loads((fixtures / "catalog-response.json").read_text(encoding="utf-8"))
    request = json.loads((fixtures / "availability-request.json").read_text(encoding="utf-8"))
    response = json.loads((fixtures / "availability-response.json").read_text(encoding="utf-8"))
    calls = []
    problems = []
    post_count = 0

    def fixed_response(method, path, body):
        nonlocal post_count
        calls.append((method, path))
        if (method, path) == ("GET", "/v1/catalog"):
            return {"status": 200, "body": copy.deepcopy(catalog)}
        if (method, path) != ("POST", "/v1/availability") or body != request:
            problems.append("Java sent a different request than the pinned JSON fixture")
            raise NativeError("Transport fixture mismatch")
        post_count += 1
        if post_count == 2:
            raise NativeError("Intentional test failure: fixed transport fixture, not native 1C")
        result = copy.deepcopy(response)
        if post_count == 3:
            # A deliberately inconsistent server answer must never become a
            # valid kit list. There is intentionally no stock algorithm here.
            result["lines"][0]["toPickQuantity"] = 4
        return {"status": 200, "body": result}

    output = PROJECT_ROOT / "testbuild" / "ave_tb-1c" / "transport-check"
    classes = output / "classes"
    classes.mkdir(parents=True, exist_ok=True)
    helper = Path(__file__).with_name("ClientTransportProbe.java")
    subprocess.run([java_tool("javac", java_home), "-encoding", "UTF-8", "-cp", classpath,
                    "-d", str(classes), str(helper)], check=True, timeout=60)
    server = ThreadingHTTPServer(("127.0.0.1", 0), handler_for(Dispatcher(fixed_response)))
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    report = output / "fixed-fixture-lists.xlsx"
    try:
        endpoint = f"http://127.0.0.1:{server.server_port}"
        subprocess.run([java_tool("java", java_home), "-Dfile.encoding=UTF-8", "-cp",
                        os.pathsep.join([classpath, str(classes)]), "ClientTransportProbe",
                        endpoint, str(fixtures / "availability-request.json"), str(report)],
                       check=True, timeout=90)
        expected = [("GET", "/v1/catalog")] + [("POST", "/v1/availability")] * 3
        if calls != expected or problems:
            raise ValueError(f"Неожиданный HTTP-обмен: {calls}; {problems}")
    finally:
        server.shutdown()
        server.server_close()
        thread.join(timeout=5)
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path, default=PROJECT_ROOT / "testbuild" / "led-scheme-test.jar")
    default_home = os.environ.get("JAVA_HOME")
    parser.add_argument("--java-home", type=Path, default=Path(default_home) if default_home else None)
    args = parser.parse_args()
    print("Проверка транспорта с фиксированными JSON-примерами. Настоящая 1С НЕ запускается.", flush=True)
    try:
        report = check(args.jar, args.java_home)
    except (OSError, ValueError, zipfile.BadZipFile, subprocess.SubprocessError) as exc:
        print(f"Проверка транспорта не пройдена: {exc}", file=sys.stderr)
        return 1
    print(f"HTTP и Excel проверены на фиксированных ответах. Отчёт: {report}", flush=True)
    print("Этот результат НЕ подтверждает компиляцию или работу нативной конфигурации 1С.", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
