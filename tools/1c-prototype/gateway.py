"""Local HTTP transport to real 1C. Contains no inventory or booking logic."""
from __future__ import annotations

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import sys
import threading
from urllib.parse import urlsplit

from runtime import NativeError, from_arguments, runtime_arguments

MAX_REQUEST_BYTES = 1024 * 1024


def error(status, code, message):
    return status, {"apiVersion": "1.0", "error": {"code": code, "message": message}, "details": []}


class Dispatcher:
    def __init__(self, native_call):
        self.native_call = native_call
        self.lock = threading.Lock()

    def dispatch(self, method, path, payload=b""):
        if len(payload) > MAX_REQUEST_BYTES:
            return error(413, "REQUEST_TOO_LARGE", "Слишком большой запрос.")
        if (method, path) not in {("GET", "/v1/catalog"), ("POST", "/v1/availability")}:
            return error(404, "NOT_FOUND", "Метод прототипа не найден.")
        body = None
        if method == "POST":
            try:
                body = json.loads(payload.decode("utf-8-sig"), parse_constant=lambda _: (_ for _ in ()).throw(ValueError()))
            except (UnicodeError, ValueError):
                return error(400, "INVALID_JSON", "Не удалось прочитать JSON запроса.")
        try:
            # The training platform permits one concurrent session. Never start
            # two database processes for concurrent HTTP clients.
            with self.lock:
                result = self.native_call(method, path, body)
            return result["status"], result["body"]
        except NativeError as exc:
            print(str(exc), file=sys.stderr, flush=True)
            return error(503, "DATA_UNAVAILABLE", "1С недоступна. Подробности в окне адаптера и журнале.")


def handler_for(dispatcher):
    class Handler(BaseHTTPRequestHandler):
        server_version = "AVE1CPrototype/1.0"

        def _handle(self):
            origin = self.headers.get("Origin")
            if origin and origin != f"http://127.0.0.1:{self.server.server_port}":
                return self._send(*error(403, "ORIGIN_NOT_ALLOWED", "Запрос разрешён только локальному клиенту."))
            if self.headers.get("Transfer-Encoding"):
                return self._send(*error(400, "INVALID_REQUEST", "Нужен Content-Length."))
            try:
                length = int(self.headers.get("Content-Length", "0"))
            except ValueError:
                return self._send(*error(400, "INVALID_REQUEST", "Некорректный Content-Length."))
            if length < 0 or length > MAX_REQUEST_BYTES:
                return self._send(*error(413, "REQUEST_TOO_LARGE", "Слишком большой запрос."))
            if self.command == "POST" and self.headers.get_content_type() != "application/json":
                return self._send(*error(415, "UNSUPPORTED_MEDIA_TYPE", "Нужен application/json."))
            parts = urlsplit(self.path)
            if parts.query or parts.fragment or parts.scheme or parts.netloc:
                return self._send(*error(400, "INVALID_REQUEST", "Параметры адреса не поддерживаются."))
            self.connection.settimeout(15)
            try:
                payload = self.rfile.read(length)
            except (TimeoutError, OSError):
                return self._send(*error(408, "REQUEST_TIMEOUT", "Не удалось прочитать запрос."))
            if len(payload) != length:
                return self._send(*error(400, "INVALID_REQUEST", "Неполное тело запроса."))
            return self._send(*dispatcher.dispatch(self.command, parts.path, payload))

        def _send(self, status, body):
            encoded = json.dumps(body, ensure_ascii=False, allow_nan=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(encoded)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            self.end_headers()
            try:
                self.wfile.write(encoded)
            except (BrokenPipeError, ConnectionResetError):
                pass

        do_GET = _handle
        do_POST = _handle

        def log_message(self, format, *args):
            # Avoid logging request bodies or any future authentication headers.
            print(f"HTTP {self.command} {urlsplit(self.path).path}", flush=True)

    return Handler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    runtime_arguments(parser)
    parser.add_argument("--port", type=int, default=8766)
    args = parser.parse_args()
    if not 1 <= args.port <= 65535:
        parser.error("Порт должен быть от 1 до 65535.")
    try:
        native = from_arguments(args)
        ready = native.call("GET", "/v1/catalog")
        if ready["status"] != 200:
            raise NativeError("Проверка каталога не пройдена: " + str(ready["body"]))
        server = ThreadingHTTPServer(("127.0.0.1", args.port), handler_for(Dispatcher(native.call)))
        server.daemon_threads = True
        print(f"Тестовая 1С доступна: http://127.0.0.1:{args.port}", flush=True)
        print("Расчёты выполняет 1С. Закройте окно или нажмите Ctrl+C для остановки адаптера.", flush=True)
        try:
            server.serve_forever()
        finally:
            server.server_close()
    except KeyboardInterrupt:
        return 0
    except (NativeError, OSError) as exc:
        print(f"Адаптер не запущен: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
