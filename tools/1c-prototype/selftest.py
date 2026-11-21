"""Run read-only acceptance checks against the real seeded 1C database."""
import argparse
import copy
import json
import sys
import uuid

from runtime import PROJECT_ROOT, NativeError, from_arguments, runtime_arguments


def check(condition, message):
    if not condition:
        raise NativeError("Проверка не пройдена: " + message)


def run_checks(native):
    examples = PROJECT_ROOT / "docs" / "1c-integration" / "examples"
    request = json.loads((examples / "availability-request.json").read_text(encoding="utf-8-sig"))
    expected = json.loads((examples / "availability-response.json").read_text(encoding="utf-8-sig"))
    catalogue = native.call("GET", "/v1/catalog")
    check(catalogue["status"] == 200, "чтение каталога")
    check(catalogue["body"]["baseId"] == request["baseId"], "идентичность тестовой базы")
    check(len(catalogue["body"]["items"]) == 4, "четыре демонстрационные позиции")
    actual = native.call("POST", "/v1/availability", request)
    check(actual["status"] == 200, "расчёт потребности")
    check(actual["body"]["resultStatus"] == "complete", "полнота расчёта")
    for got, wanted in zip(actual["body"]["lines"], expected["lines"]):
        for key in ("lineId", "requested", "availableQuantity", "toPickQuantity", "shortageQuantity", "peakBusyQuantity"):
            check(got[key] == wanted[key], f"демонстрационная строка {wanted['lineId']}: {key}")
    check(len(actual["body"]["lines"]) == len(expected["lines"]), "число строк")
    # Two consecutive reservations already seeded for controllers/cables must
    # reduce by peak occupancy, not by the sum of every overlapping record.
    check(actual["body"]["lines"][0]["peakBusyQuantity"] == 1, "последовательная занятость")
    unknown = copy.deepcopy(request)
    unknown["requestId"] = str(uuid.uuid4())
    unknown["lines"][0]["itemId"] = str(uuid.uuid4())
    result = native.call("POST", "/v1/availability", unknown)
    check(result["status"] == 200 and result["body"]["resultStatus"] == "needs_attention", "неизвестная позиция")
    check(result["body"]["lines"][0]["availableQuantity"] is None, "неизвестный остаток не ноль")
    duplicate = copy.deepcopy(request)
    duplicate["lines"].append(copy.deepcopy(duplicate["lines"][0]))
    duplicate["lines"][-1]["lineId"] = "duplicate-target"
    check(native.call("POST", "/v1/availability", duplicate)["status"] == 422, "повтор целевой номенклатуры")
    invalid = copy.deepcopy(request)
    invalid["lines"][0]["quantity"] = 0
    check(native.call("POST", "/v1/availability", invalid)["status"] == 422, "нулевая потребность")
    wrong_base = copy.deepcopy(request)
    wrong_base["baseId"] = str(uuid.uuid4())
    check(native.call("POST", "/v1/availability", wrong_base)["status"] == 409, "чужая база")
    after = native.call("POST", "/v1/availability", request)
    check(after["status"] == 200 and after["body"]["lines"] == actual["body"]["lines"], "чтение не меняет доступность")
    print("Проверки реальной 1С пройдены: каталог, комплектация/нехватка, периоды, ошибки, отсутствие записи.", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    runtime_arguments(parser)
    args = parser.parse_args()
    try:
        run_checks(from_arguments(args))
    except (NativeError, KeyError, TypeError, ValueError, OSError) as exc:
        print(f"Самопроверка 1С остановлена: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
