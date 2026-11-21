"""Run the real 1C platform against this prototype's own file database.

The adapter has no inventory rules: catalogue and availability come from BSL.
Windows profile variables are intentionally preserved. Run from a normal user
session if the execution host cannot initialise the platform's user profile.
"""
from __future__ import annotations

import json
import os
from pathlib import Path
import subprocess
import threading
import uuid

PROJECT_ROOT = Path(__file__).resolve().parents[2]
DEFAULT_PLATFORM = Path(r"C:\1C\8.3.25.1257\bin\1cv8t.exe")
DEFAULT_RUNTIME = PROJECT_ROOT / "testbuild" / "ave_tb-1c"
MARKER_KIND = "AVE_TB_1C_PROTOTYPE"
MAX_RESPONSE_BYTES = 16 * 1024 * 1024


class NativeError(RuntimeError):
    """A real platform invocation failed; this is never a zero-stock result."""


def read_json(path: Path):
    return json.loads(path.read_text(encoding="utf-8-sig"))


def write_json(path: Path, value):
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = path.with_name(path.name + ".tmp")
    temp.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")
    temp.replace(path)


class OneCRuntime:
    def __init__(self, platform=DEFAULT_PLATFORM, runtime_dir=DEFAULT_RUNTIME, timeout=90):
        self.platform = Path(platform).resolve()
        self.root = Path(runtime_dir).resolve()
        self.database = self.root / "infobase"
        self.marker = self.root / "prototype.json"
        self.timeout = timeout
        self._lock = threading.Lock()
        # The connection string is supplied as one argument, never shell code.
        if any(c in str(self.database) for c in ['"', ';', '\n', '\r']):
            raise NativeError("Путь тестовой базы содержит недопустимый символ.")

    def ensure_owned(self, allow_new=False):
        """Refuse to load our configuration into an unmarked existing database."""
        if self.marker.exists():
            try:
                marker = read_json(self.marker)
                valid = (marker.get("kind") == MARKER_KIND
                         and marker.get("version") == 1
                         and Path(marker["database"]).resolve() == self.database)
            except (ValueError, OSError, KeyError, TypeError, AttributeError):
                valid = False
            if not valid:
                raise NativeError(f"Некорректная метка тестовой базы: {self.marker}")
            return marker
        if not allow_new or (self.database / "1Cv8.1CD").exists():
            raise NativeError(
                f"База не помечена как принадлежащая прототипу: {self.database}. "
                "Автоматическое подключение существующей базы запрещено.")
        self.root.mkdir(parents=True, exist_ok=True)
        marker = {"kind": MARKER_KIND, "version": 1,
                  "database": str(self.database), "configured": False}
        write_json(self.marker, marker)
        return marker

    def mark_configured(self):
        marker = self.ensure_owned()
        marker["configured"] = True
        write_json(self.marker, marker)

    def log_tail(self, log: Path):
        if not log.exists():
            return "Журнал платформы не создан."
        raw = log.read_bytes()
        try:
            value = raw.decode("utf-8-sig")
        except UnicodeDecodeError:
            value = raw.decode("cp1251", errors="replace")
        return value[-6000:].strip() or "Журнал платформы пуст."

    def run_platform(self, mode, args, log_name):
        self.ensure_owned()
        if not self.platform.is_file():
            raise NativeError(f"Не найден исполняемый файл 1С: {self.platform}")
        log_dir = self.root / "logs"
        log_dir.mkdir(parents=True, exist_ok=True)
        log = log_dir / (log_name + "-" + uuid.uuid4().hex + ".log")
        temp_dir = self.root / "temp"
        temp_dir.mkdir(parents=True, exist_ok=True)
        env = os.environ.copy()
        env["TEMP"] = env["TMP"] = str(temp_dir)
        command = [str(self.platform), mode, *map(str, args), "/Out", str(log),
                   "/DisableStartupMessages", "/DisableStartupDialogs"]
        options = {"env": env, "stdout": subprocess.DEVNULL,
                   "stderr": subprocess.DEVNULL, "stdin": subprocess.DEVNULL}
        if os.name == "nt":
            startup = subprocess.STARTUPINFO()
            startup.dwFlags |= subprocess.STARTF_USESHOWWINDOW
            startup.wShowWindow = 0
            options["startupinfo"] = startup
        try:
            process = subprocess.Popen(command, **options)
        except OSError as exc:
            raise NativeError(f"Не удалось запустить 1С: {exc}") from exc
        try:
            exit_code = process.wait(timeout=self.timeout)
        except subprocess.TimeoutExpired as exc:
            # Only the process created by this call is stopped. No process-name
            # scans, foreign 1C sessions or application windows are touched.
            process.terminate()
            try:
                process.wait(timeout=5)
            except subprocess.TimeoutExpired:
                process.kill()
                process.wait(timeout=5)
            raise NativeError(f"1С не завершила операцию за {self.timeout} с. Журнал: {log}") from exc
        if exit_code != 0:
            raise NativeError(f"1С завершилась с кодом {exit_code}.\n{self.log_tail(log)}\nЖурнал: {log}")
        return log

    def designer(self, args, log_name):
        return self.run_platform("DESIGNER", ["/F", self.database, *args], log_name)

    def call(self, method, path, body=None, *, seed=False):
        if (method, path) not in {("GET", "/v1/catalog"), ("POST", "/v1/availability")}:
            raise NativeError("Неподдерживаемая операция адаптера.")
        with self._lock:
            self.ensure_owned()
            if not (self.database / "1Cv8.1CD").is_file():
                raise NativeError("Сначала соберите отдельную тестовую базу скриптом build.py.")
            exchange = self.root / "exchange"
            exchange.mkdir(parents=True, exist_ok=True)
            identifier = uuid.uuid4().hex
            request_path = exchange / (identifier + "-request.json")
            response_path = exchange / (identifier + "-response.json")
            request = {"method": method, "path": path, "body": body,
                       "responsePath": str(response_path)}
            if seed:
                request["seed"] = True
            write_json(request_path, request)
            self.run_platform("ENTERPRISE", ["/F", self.database, "/C",
                              "ave_tb-command=" + str(request_path)], "request")
            if not response_path.is_file():
                raise NativeError("1С завершилась без JSON-ответа. Проверьте модуль запуска и журнал.")
            if response_path.stat().st_size > MAX_RESPONSE_BYTES:
                raise NativeError("Ответ 1С превышает допустимый размер.")
            try:
                response = read_json(response_path)
                status = response["status"]
                valid = (type(status) is int and 100 <= status <= 599
                         and isinstance(response["body"], dict))
            except (ValueError, OSError, KeyError, TypeError):
                valid = False
            if not valid:
                raise NativeError("1С вернула некорректный JSON-конверт ответа.")
            return response


def runtime_arguments(parser):
    parser.add_argument("--platform", type=Path,
                        default=Path(os.environ.get("AVE_ONEC_EXE", str(DEFAULT_PLATFORM))))
    parser.add_argument("--runtime-dir", type=Path, default=DEFAULT_RUNTIME)
    parser.add_argument("--timeout", type=int, default=90)


def from_arguments(args):
    if args.timeout < 1:
        raise NativeError("Тайм-аут должен быть положительным.")
    return OneCRuntime(args.platform, args.runtime_dir, args.timeout)
