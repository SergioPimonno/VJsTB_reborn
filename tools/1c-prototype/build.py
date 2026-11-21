"""Generate, load and check the native prototype in the user's 1C session."""
from __future__ import annotations

import argparse
from datetime import datetime, timezone
import importlib.util
from pathlib import Path
import sys
import uuid

from runtime import NativeError, from_arguments, runtime_arguments


def profile_access_failure(error):
    """Give profile advice only for profile access errors, not Designer syntax errors."""
    message = str(error).casefold()
    profile_path = any(part in message for part in (
        "ibases.v8i", "1cestart", "application data", "appdata\\roaming\\1c",
        "appdata/roaming/1c"))
    access_error = any(part in message for part in (
        "отказано в доступе", "ошибка доступа", "access is denied", "access denied", "permission denied"))
    return profile_path and access_error


def build(runtime):
    marker = runtime.ensure_owned(allow_new=True)
    here = Path(__file__).resolve().parent
    spec = importlib.util.spec_from_file_location("ave_onec_source", here / "generate_source.py")
    generator = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(generator)
    source = runtime.root / "source"
    generator.generate(source)
    print(f"Исходники конфигурации: {source}", flush=True)
    database_exists = (runtime.database / "1Cv8.1CD").exists()
    if not database_exists:
        runtime.database.mkdir(parents=True, exist_ok=True)
        runtime.run_platform("CREATEINFOBASE", [f"File={runtime.database};"], "create")
    elif marker.get("configured"):
        backup_dir = runtime.root / "backups"
        backup_dir.mkdir(parents=True, exist_ok=True)
        stamp = datetime.now(timezone.utc).strftime("%Y%m%d-%H%M%S")
        backup = backup_dir / f"ave-prototype-{stamp}-{uuid.uuid4().hex[:8]}.dt"
        runtime.designer(["/DumpIB", backup], "backup")
        if not backup.is_file() or not backup.stat().st_size:
            raise NativeError("1С не создала резервную выгрузку; обновление остановлено.")
        print(f"Предыдущая база сохранена: {backup}", flush=True)
    runtime.designer(["/LoadConfigFromFiles", source], "load")
    # Mark as configured immediately after loading: if the next step fails,
    # another build will back up the current database before further changes.
    runtime.mark_configured()
    runtime.designer(["/CheckConfig", "-Server", "-ThinClient", "-ThickClientManagedApplication"], "check")
    runtime.designer(["/UpdateDBCfg"], "update")
    response = runtime.call("GET", "/v1/catalog", seed=True)
    if response["status"] != 200:
        raise NativeError("Инициализация 1С не завершена: " + str(response["body"]))
    print(f"Тестовая база собрана: {runtime.database}", flush=True)
    return response


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    runtime_arguments(parser)
    args = parser.parse_args()
    try:
        build(from_arguments(args))
    except (NativeError, OSError, ValueError) as exc:
        print(f"Сборка остановлена: {exc}", file=sys.stderr)
        if profile_access_failure(exc):
            print("Запускайте из обычного сеанса Windows. Ошибки доступа к профилю не обходятся скриптом.",
                  file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
