"""Read-only, bounded observer of a running local AVE_ToolBox API.

Reads only GET capabilities/journal; never invokes operations or changes app configuration.
Pass the existing token in AVE_MONITOR_TOKEN (never on the command line or in files).
Creates events.jsonl, observations.md and state.json under --output; stop with stop.request.
"""
import argparse
from collections import Counter, deque
from datetime import datetime, timedelta, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import time
import urllib.error
import urllib.parse
import urllib.request

MOSCOW = timezone(timedelta(hours=3))


def now():
    return datetime.now(timezone.utc).isoformat()


def clean(value):
    return re.sub(r"ave_[A-Za-z0-9_-]{20,}", "[REDACTED]", str(value))


def write_json(path, value):
    temporary = path.with_suffix(path.suffix + ".tmp")
    temporary.write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")
    temporary.replace(path)


def run(args):
    token = os.environ.get("AVE_MONITOR_TOKEN", "").strip()
    if not token:
        raise SystemExit("AVE_MONITOR_TOKEN is required")
    output = Path(args.output).resolve()
    output.mkdir(parents=True, exist_ok=True)
    started = time.monotonic()
    state = {"pid": os.getpid(), "startedAt": now(), "status": "starting", "readOnly": True,
             "durationSeconds": args.duration_seconds, "intervalSeconds": args.interval}
    seen, order = set(), deque()
    counts, statuses, maxima = Counter(), Counter(), {}
    issues = deque(maxlen=60)
    previous_pid = None
    capabilities = None
    event_count = 0
    previous_error = None

    def get(base, name):
        # Endpoint is read from the app's file, but never trust it to redirect credentials outside loopback.
        parts = urllib.parse.urlparse(base)
        if parts.scheme != "http" or parts.hostname != "127.0.0.1" or parts.path != "/api/v1/" or parts.username:
            raise ValueError("Unexpected local API endpoint")
        req = urllib.request.Request(base + name, headers={"Authorization": "Bearer " + token}, method="GET")
        # API does not redirect. Refuse redirects before forwarding the authorization header.
        class NoRedirect(urllib.request.HTTPRedirectHandler):
            def redirect_request(self, *unused):
                return None
        safe_client = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
        with safe_client.open(req, timeout=5) as response:
            return json.load(response)

    def report():
        lines = ["# Наблюдения фонового монитора API", "",
                 "Только чтение журнала; автоматические отметки требуют проверки и не являются диагнозом.", "",
                 f"Обновлено: {datetime.now(MOSCOW).isoformat(timespec='seconds')} (Москва)",
                 f"Записано вызовов: {event_count}. HTTP-статусы: {dict(statuses)}.", "",
                 "| Операция | Вызовы | Максимум, мс |", "|---|---:|---:|"]
        for op, count in counts.most_common():
            lines.append(f"| {op} | {count} | {maxima.get(op, 0)} |")
        lines += ["", "## Требует внимания", ""]
        lines += ["- " + clean(item).replace("\n", " ") for item in issues] or ["Новых отметок нет."]
        lines += ["", "Журнал API не содержит запросы до авторизации, полные параметры и результаты, начало/прогресс.",
                  "Возможность копирования проекта проверяется по capabilities; отсутствие project.duplicate уже занесено в план."]
        temporary = output / "observations.md.tmp"
        temporary.write_text("\n".join(lines) + "\n", encoding="utf-8")
        temporary.replace(output / "observations.md")

    write_json(output / "state.json", state)
    try:
        while time.monotonic() - started < args.duration_seconds and not (output / "stop.request").exists():
            changed = False
            try:
                endpoint = json.loads(Path(args.endpoint).read_text(encoding="utf-8-sig"))
                pid = endpoint.get("pid")
                if pid != previous_pid:
                    capabilities = get(endpoint["url"], "capabilities")
                    write_json(output / "capabilities.json", capabilities)
                    names = {op["name"] for op in capabilities.get("operations", [])}
                    if "project.duplicate" not in names:
                        issues.append(f"{now()}: project.duplicate отсутствует; полная копия проекта через API недоступна.")
                    if previous_pid is not None:
                        issues.append(f"{now()}: приложение сменило PID; журнал нового процесса наблюдается отдельно.")
                    previous_pid = pid
                    changed = True
                journal = get(endpoint["url"], "journal")
                entries = journal.get("result", [])
                if len(entries) == 200 and event_count and all(
                    hashlib.sha256((str(pid) + json.dumps(e, sort_keys=True)).encode()).hexdigest() not in seen for e in entries
                ):
                    issues.append(f"{now()}: журнал заполнен, возможен пропуск вызовов между опросами.")
                    changed = True
                with (output / "events.jsonl").open("a", encoding="utf-8") as stream:
                    for entry in reversed(entries):
                        key = hashlib.sha256((str(pid) + json.dumps(entry, sort_keys=True)).encode()).hexdigest()
                        if key in seen:
                            continue
                        seen.add(key)
                        order.append(key)
                        if len(order) > 2000:
                            seen.discard(order.popleft())
                        safe = json.loads(clean(json.dumps(entry, ensure_ascii=False)))
                        stream.write(json.dumps({"observedAt": now(), "appPid": pid, **safe}, ensure_ascii=False) + "\n")
                        op, status, millis = entry.get("operation", "?"), int(entry.get("status", 0)), int(entry.get("millis", 0))
                        counts[op] += 1
                        statuses[str(status)] += 1
                        maxima[op] = max(maxima.get(op, 0), millis)
                        event_count += 1
                        if status >= 400:
                            issues.append(f"{entry.get('at')}: {op}, HTTP {status}, {millis} мс — {entry.get('message', '')}")
                        elif millis >= 1000:
                            issues.append(f"{entry.get('at')}: {op} завершён успешно за {millis} мс; оценить задержку по контексту.")
                        changed = True
                state.update(status="observing", lastSuccessAt=now(), appPid=pid,
                             revision=journal.get("revision"), events=event_count)
                state.pop("lastError", None)
                previous_error = None
            except (OSError, ValueError, KeyError, urllib.error.URLError) as error:
                message = clean(type(error).__name__ + ": " + str(error))
                if message != previous_error:
                    issues.append(f"{now()}: наблюдение временно недоступно — {message}")
                    changed = True
                previous_error = message
                state.update(status="waiting", lastError=message)
            state["checkedAt"] = now()
            write_json(output / "state.json", state)
            if changed:
                report()
            time.sleep(max(5, args.interval))
    finally:
        state.update(status="stopped", stoppedAt=now(), events=event_count)
        write_json(output / "state.json", state)
        report()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--endpoint", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--interval", type=int, default=10)
    parser.add_argument("--duration-seconds", type=int, default=14400)
    run(parser.parse_args())
