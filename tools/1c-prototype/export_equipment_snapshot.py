"""Export a complete equipment snapshot from the running *demo* 1C test stand.

This compatibility tool reads the first stand's catalog and availability API.
It never starts 1C and never writes reservations. Reads are sequential, not a
transactionally isolated corporate snapshot. The fixed demo project has no own
allocations, so its current availability can cover its full new demand.
Corporate deployments must export their own authoritative project availability;
this tool deliberately refuses other bases and non-demo responses.
"""
from __future__ import annotations

import argparse
import copy
from datetime import datetime, timezone
import json
from pathlib import Path
import sys
import tempfile
from urllib.error import HTTPError, URLError
from urllib.parse import urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener
from uuid import UUID, uuid4

from runtime import PROJECT_ROOT

DEMO_BASE_ID = "8c7e3620-9f65-4b85-b4c7-13977550c211"
DEMO_PROJECT = {"externalId": "5e17f701-7cb3-451c-b291-b5602ef6b101",
                "name": "Учебный форум — главный зал"}
DEMO_PERIOD = {"from": "2026-12-01T06:00:00Z", "to": "2026-12-03T15:00:00Z"}
BATCH_SIZE = 200
MAX_RESPONSE_BYTES = 16 * 1024 * 1024
QUANTITY_FIELDS = ("stockQuantity", "unavailableQuantity", "peakBusyQuantity",
                   "availableQuantity", "toPickQuantity", "shortageQuantity")


class SnapshotExportError(ValueError):
    """An incomplete/untrusted read must not replace a previous snapshot."""


def require(condition, message):
    if not condition:
        raise SnapshotExportError(message)


def valid_uuid(value, label):
    require(isinstance(value, str) and len(value) == 36, f"{label}: нужен UUID")
    try:
        parsed = UUID(value)
    except ValueError as exc:
        raise SnapshotExportError(f"{label}: неверный UUID") from exc
    require(str(parsed) == value.lower(), f"{label}: неверный UUID")
    return str(parsed)


def nonempty(value):
    return isinstance(value, str) and bool(value.strip())


def valid_time(value):
    require(isinstance(value, str) and len(value) == 20 and value.endswith("Z"),
            "Неверное время ответа 1С")
    try:
        datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ")
    except ValueError as exc:
        raise SnapshotExportError("Неверное время ответа 1С") from exc


def target_key(item):
    item_id = valid_uuid(item.get("itemId"), "itemId")
    characteristic = item.get("characteristicId")
    return item_id, None if characteristic is None else valid_uuid(characteristic, "characteristicId")


def validate_header(response):
    require(isinstance(response, dict), "Ожидался объект ответа 1С")
    require(response.get("apiVersion") == "1.0", "Неизвестная версия API 1С")
    require(response.get("demoData") is True, "Экспорт разрешён только из учебного стенда")
    require(valid_uuid(response.get("baseId"), "baseId") == DEMO_BASE_ID,
            "Это не база учебного стенда AVE_TB")
    valid_time(response.get("snapshotAt"))


def validate_catalog(catalog):
    validate_header(catalog)
    require(isinstance(catalog.get("warehouses"), list) and isinstance(catalog.get("items"), list),
            "В каталоге нет полных списков складов/оборудования")
    warehouse_ids = set()
    for warehouse in catalog["warehouses"]:
        require(isinstance(warehouse, dict), "Неверная строка склада")
        identifier = valid_uuid(warehouse.get("warehouseId"), "warehouseId")
        require(identifier not in warehouse_ids, "Склад повторяется в каталоге")
        warehouse_ids.add(identifier)
        require(nonempty(warehouse.get("name")) and type(warehouse.get("active")) is bool,
                "Неполные данные склада")
    targets = set()
    for item in catalog["items"]:
        require(isinstance(item, dict), "Неверная строка оборудования")
        key = target_key(item)
        require(key not in targets, "Позиция повторяется в каталоге")
        targets.add(key)
        require(nonempty(item.get("name")) and item.get("unit") == "pcs"
                and type(item.get("active")) is bool, "Неполные данные позиции")
        require(item.get("variantName") is None or isinstance(item["variantName"], str),
                "Неверное имя варианта")


def validate_availability(response, request):
    validate_header(response)
    for name in ("requestId", "project", "warehouseId", "period"):
        require(response.get(name) == request[name], f"Ответ 1С относится к другому {name}")
    require(response.get("resultStatus") in ("complete", "needs_attention"), "Нет результата расчёта 1С")
    rows = response.get("lines")
    require(isinstance(rows, list) and len(rows) == len(request["lines"]), "1С вернула неполный состав")
    requested = {row["lineId"]: row for row in request["lines"]}
    checked = {}
    for row in rows:
        require(isinstance(row, dict), "Неверная строка результата 1С")
        line_id = row.get("lineId")
        require(isinstance(line_id, str) and line_id in requested and line_id not in checked,
                "1С вернула неизвестную или повторную строку")
        original = requested[line_id]
        require(target_key(row) == target_key(original) and row.get("requested") == 1
                and type(row.get("requested")) is int and row.get("unit") == "pcs"
                and row.get("sourceIds") == original["sourceIds"], "1С изменила идентичность строки")
        status = row.get("status")
        require(status in ("ok", "shortage", "invalid"), "Неизвестный статус строки 1С")
        if status == "invalid":
            require(all(name in row and row[name] is None for name in QUANTITY_FIELDS),
                    "Ошибка строки 1С содержит фиктивные количества")
            require(isinstance(row.get("errors"), list) and bool(row["errors"]),
                    "Нет причины неизвестного остатка")
        else:
            require(all(type(row.get(name)) is int and 0 <= row[name] <= 2147483647
                        for name in QUANTITY_FIELDS), "Неверные количества в ответе 1С")
            available = row["stockQuantity"] - row["unavailableQuantity"] - row["peakBusyQuantity"]
            require(available == row["availableQuantity"]
                    and row["toPickQuantity"] == min(1, available)
                    and row["shortageQuantity"] == 1 - row["toPickQuantity"],
                    "Противоречивые количества в ответе 1С")
            require((status == "shortage") == (row["shortageQuantity"] > 0),
                    "Статус строки противоречит количествам")
        checked[line_id] = row
    has_invalid = any(row["status"] == "invalid" for row in checked.values())
    require((response["resultStatus"] == "needs_attention") == has_invalid,
            "Полнота расчёта противоречит строкам 1С")
    return checked


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class GatewayClient:
    def __init__(self, endpoint):
        address = urlsplit(endpoint)
        require(address.scheme == "http" and address.hostname == "127.0.0.1"
                and address.port and address.username is None and address.password is None
                and not address.query and not address.fragment and address.path in ("", "/"),
                "Укажите работающий локальный стенд, например http://127.0.0.1:8766")
        self.endpoint = endpoint.rstrip("/")
        self.opener = build_opener(NoRedirect())

    def __call__(self, method, path, body=None):
        data = None if body is None else json.dumps(body, ensure_ascii=False).encode("utf-8")
        request = Request(self.endpoint + path, data=data, method=method,
                          headers={"Content-Type": "application/json", "Accept": "application/json"})
        try:
            with self.opener.open(request, timeout=120) as response:
                require(response.status == 200, f"1С вернула HTTP {response.status}")
                raw = response.read(MAX_RESPONSE_BYTES + 1)
                require(len(raw) <= MAX_RESPONSE_BYTES, "Ответ 1С превышает допустимый размер")
                return json.loads(raw.decode("utf-8-sig"))
        except HTTPError as exc:
            exc.close()
            raise SnapshotExportError(f"1С вернула HTTP {exc.code}; предыдущий снимок сохранён") from exc
        except (URLError, TimeoutError, UnicodeError, json.JSONDecodeError) as exc:
            raise SnapshotExportError(f"Не удалось полностью прочитать ответ 1С: {exc}") from exc


def collect_snapshot(call):
    """Read every catalog row; the API's 200-line limit applies only per batch."""
    catalog = call("GET", "/v1/catalog")
    validate_catalog(catalog)
    items = []
    for item in catalog["items"]:
        key = target_key(item)
        items.append({"itemId": key[0], "characteristicId": key[1], "code": None,
                      "name": item["name"], "variantName": item.get("variantName"),
                      "unit": item["unit"], "active": item["active"], "stocks": []})
    active_indices = [i for i, item in enumerate(items) if item["active"]]
    for warehouse in catalog["warehouses"]:
        warehouse_id = valid_uuid(warehouse["warehouseId"], "warehouseId")
        rows = {}
        if warehouse["active"]:
            for start in range(0, len(active_indices), BATCH_SIZE):
                indices = active_indices[start:start + BATCH_SIZE]
                request = {"apiVersion": "1.0", "baseId": DEMO_BASE_ID,
                           "requestId": str(uuid4()), "project": copy.deepcopy(DEMO_PROJECT),
                           "warehouseId": warehouse_id, "period": copy.deepcopy(DEMO_PERIOD),
                           "lines": [{"lineId": f"snapshot-{i}", "itemId": items[i]["itemId"],
                                      "characteristicId": items[i]["characteristicId"], "quantity": 1,
                                      "unit": "pcs", "sourceIds": [f"demo-snapshot:item:{i}"]}
                                     for i in indices]}
                rows.update(validate_availability(call("POST", "/v1/availability", request), request))
        for index, item in enumerate(items):
            row = rows.get(f"snapshot-{index}")
            known = row is not None and row["status"] != "invalid"
            item["stocks"].append({"warehouseId": warehouse_id,
                                   "availableQuantity": row["availableQuantity"] if known else None,
                                   "stockQuantity": row["stockQuantity"] if known else None,
                                   "repairQuantity": None,
                                   "unavailableQuantity": row["unavailableQuantity"] if known else None,
                                   "busyQuantity": row["peakBusyQuantity"] if known else None,
                                   "projectAllocatedQuantity": 0 if known else None})
    return {"formatVersion": "1.0", "companyId": "demo-company", "baseId": DEMO_BASE_ID,
            "snapshotId": str(uuid4()),
            "snapshotAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
            "complete": True, "demoData": True,
            "project": {"id": DEMO_PROJECT["externalId"], "name": DEMO_PROJECT["name"]},
            "period": copy.deepcopy(DEMO_PERIOD), "availabilityBasis": "project_period",
            "availabilityMeaning": "available_for_project",
            "warehouses": [{"warehouseId": valid_uuid(row["warehouseId"], "warehouseId"), "name": row["name"]}
                           for row in catalog["warehouses"]], "items": items}


def export_snapshot(call, output):
    """Publish only after all reads and validation succeed; preserve any old file."""
    snapshot = collect_snapshot(call)
    output = Path(output).resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=output.parent,
                                         prefix=output.name + ".", suffix=".tmp", delete=False) as stream:
            temporary = Path(stream.name)
            json.dump(snapshot, stream, ensure_ascii=False, indent=2, allow_nan=False)
            stream.write("\n")
        temporary.replace(output)
    finally:
        if temporary is not None and temporary.exists():
            temporary.unlink()
    return snapshot


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--endpoint", required=True, help="Already running native demo gateway")
    parser.add_argument("--output", type=Path,
                        default=PROJECT_ROOT / "testbuild" / "ave_tb-1c" / "equipment-snapshot.json")
    args = parser.parse_args()
    print("Выгрузка только учебного стенда: последовательное чтение, без бронирования.", flush=True)
    try:
        snapshot = export_snapshot(GatewayClient(args.endpoint), args.output)
    except (SnapshotExportError, OSError, ValueError) as exc:
        print(f"Снимок не обновлён: {exc}", file=sys.stderr)
        return 1
    print(f"Снимок сохранён: {args.output.resolve()}", flush=True)
    print(f"Позиций: {len(snapshot['items'])}; складов: {len(snapshot['warehouses'])}.", flush=True)
    print("Чтение не является транзакционным снимком; ремонт отдельно в этом стенде не известен.", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
