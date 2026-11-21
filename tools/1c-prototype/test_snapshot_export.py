"""The full snapshot must survive batching and never publish a partial native read.

These tests use fixed catalog data and an in-memory protocol responder, not a
real 1C process or network. Unknown/repair quantities must not become zero.
"""
import copy
import json
from pathlib import Path
import tempfile
import unittest
from urllib.error import HTTPError
from uuid import UUID, uuid4

from export_equipment_snapshot import (DEMO_BASE_ID, GatewayClient, SnapshotExportError,
                                       collect_snapshot, export_snapshot)


EXAMPLES = Path(__file__).resolve().parents[2] / "docs" / "1c-integration" / "examples"


def catalog_fixture():
    return json.loads((EXAMPLES / "catalog-response.json").read_text(encoding="utf-8"))


class ProtocolResponder:
    def __init__(self, catalog=None):
        self.catalog = copy.deepcopy(catalog if catalog is not None else catalog_fixture())
        self.calls = []
        self.response_edit = None

    def __call__(self, method, path, body=None):
        self.calls.append((method, path, copy.deepcopy(body)))
        if method == "GET":
            return copy.deepcopy(self.catalog)
        self.assert_request(path, body)
        response = {"apiVersion": "1.0", "baseId": DEMO_BASE_ID, "demoData": True,
                    "snapshotAt": "2026-11-17T12:01:00Z", "resultStatus": "complete"}
        response.update({key: copy.deepcopy(body[key]) for key in ("requestId", "project", "warehouseId", "period")})
        response["lines"] = []
        for demand in body["lines"]:
            row = copy.deepcopy(demand)
            del row["quantity"]
            row.update({"requested": 1, "stockQuantity": 10, "unavailableQuantity": 2,
                        "peakBusyQuantity": 3, "availableQuantity": 5, "toPickQuantity": 1,
                        "shortageQuantity": 0, "status": "ok", "errors": []})
            response["lines"].append(row)
        if self.response_edit:
            self.response_edit(response)
        return response

    @staticmethod
    def assert_request(path, body):
        assert path == "/v1/availability"
        assert 1 <= len(body["lines"]) <= 200
        assert all(row["quantity"] == 1 for row in body["lines"])


class SnapshotExportTests(unittest.TestCase):
    def test_catalog_larger_than_api_limit_reads_every_row_per_active_warehouse(self):
        catalog = catalog_fixture()
        prototype = catalog["items"][0]
        catalog["items"] = [dict(prototype, itemId=str(UUID(int=i + 1)), name=f"Прибор {i + 1}")
                            for i in range(401)]
        catalog["warehouses"].append({"warehouseId": str(uuid4()), "name": "Второй склад", "active": True})
        responder = ProtocolResponder(catalog)
        snapshot = collect_snapshot(responder)
        self.assertEqual([200, 200, 1, 200, 200, 1],
                         [len(body["lines"]) for method, _, body in responder.calls if method == "POST"])
        self.assertEqual(401, len(snapshot["items"]))
        self.assertTrue(snapshot["complete"])
        self.assertEqual(401, len({row["itemId"] for row in snapshot["items"]}))
        for item in snapshot["items"]:
            self.assertEqual([5, 5], [stock["availableQuantity"] for stock in item["stocks"]])

    def test_inactive_and_unknown_rows_remain_in_catalog_without_fake_zero_or_repair_count(self):
        catalog = catalog_fixture()
        catalog["items"][1]["active"] = False
        catalog["warehouses"].append({"warehouseId": str(uuid4()), "name": "Закрытый склад", "active": False})
        responder = ProtocolResponder(catalog)

        def unknown(response):
            response["resultStatus"] = "needs_attention"
            row = response["lines"][0]
            row.update({key: None for key in ("stockQuantity", "unavailableQuantity", "peakBusyQuantity",
                                             "availableQuantity", "toPickQuantity", "shortageQuantity")})
            row.update(status="invalid", errors=[{"code": "STOCK_UNKNOWN", "message": "Нет данных фонда"}])
        responder.response_edit = unknown
        snapshot = collect_snapshot(responder)
        self.assertEqual(4, len(snapshot["items"]))
        self.assertEqual(2, len(snapshot["warehouses"]))
        self.assertEqual(1, sum(method == "POST" for method, _, _ in responder.calls))
        self.assertIsNone(snapshot["items"][0]["stocks"][0]["availableQuantity"])
        self.assertIsNone(snapshot["items"][1]["stocks"][0]["availableQuantity"])
        self.assertEqual(2, snapshot["items"][2]["stocks"][0]["unavailableQuantity"])
        for item in snapshot["items"]:
            for stock in item["stocks"]:
                self.assertIsNone(stock["repairQuantity"])
            self.assertIsNone(item["stocks"][1]["availableQuantity"])

    def test_real_zero_is_preserved_as_zero(self):
        responder = ProtocolResponder()

        def zero(response):
            row = response["lines"][0]
            row.update(stockQuantity=0, unavailableQuantity=0, peakBusyQuantity=0,
                       availableQuantity=0, toPickQuantity=0, shortageQuantity=1, status="shortage")
        responder.response_edit = zero
        snapshot = collect_snapshot(responder)
        self.assertEqual(0, snapshot["items"][0]["stocks"][0]["availableQuantity"])

    def test_response_from_other_context_or_non_demo_base_is_rejected(self):
        changes = {"baseId": str(uuid4()), "demoData": False, "requestId": str(uuid4()),
                   "warehouseId": str(uuid4()), "project": {"externalId": "other", "name": "Другой проект"},
                   "period": {"from": "2026-12-01T00:00:00Z", "to": "2026-12-03T15:00:00Z"}}
        for key, value in changes.items():
            with self.subTest(field=key):
                responder = ProtocolResponder()
                responder.response_edit = lambda response: response.update({key: value})
                with self.assertRaises(SnapshotExportError):
                    collect_snapshot(responder)
        catalog = catalog_fixture()
        catalog["demoData"] = False
        responder = ProtocolResponder(catalog)
        with self.assertRaises(SnapshotExportError):
            collect_snapshot(responder)
        self.assertEqual(1, len(responder.calls))

    def test_partial_duplicate_or_inconsistent_response_is_rejected(self):
        edits = [lambda response: response["lines"].pop(),
                 lambda response: response["lines"].__setitem__(1, copy.deepcopy(response["lines"][0])),
                 lambda response: response["lines"][0].update(availableQuantity=99),
                 lambda response: response["lines"][0].update(stockQuantity=True),
                 lambda response: response["lines"][0].update(sourceIds=["wrong source"])]
        for edit in edits:
            responder = ProtocolResponder()
            responder.response_edit = edit
            with self.subTest(edit=edit), self.assertRaises(SnapshotExportError):
                collect_snapshot(responder)

    def test_failed_later_batch_does_not_overwrite_previous_snapshot(self):
        catalog = catalog_fixture()
        prototype = catalog["items"][0]
        catalog["items"] = [dict(prototype, itemId=str(UUID(int=i + 1))) for i in range(201)]
        responder = ProtocolResponder(catalog)
        with tempfile.TemporaryDirectory() as temporary:
            output = Path(temporary) / "snapshot.json"
            output.write_text("previous complete snapshot", encoding="utf-8")

            def fail_second_batch(method, path, body=None):
                if method == "POST" and len(responder.calls) == 2:
                    raise SnapshotExportError("HTTP 503")
                return responder(method, path, body)
            with self.assertRaises(SnapshotExportError):
                export_snapshot(fail_second_batch, output)
            self.assertEqual("previous complete snapshot", output.read_text(encoding="utf-8"))
            self.assertEqual([output], list(output.parent.iterdir()))

    def test_http_failure_never_publishes_partial_file(self):
        client = GatewayClient("http://127.0.0.1:8766")

        class FailedOpener:
            def open(self, request, timeout):
                raise HTTPError(request.full_url, 503, "Unavailable", {}, None)
        client.opener = FailedOpener()
        with tempfile.TemporaryDirectory() as temporary:
            output = Path(temporary) / "snapshot.json"
            with self.assertRaisesRegex(SnapshotExportError, "HTTP 503"):
                export_snapshot(client, output)
            self.assertFalse(output.exists())

    def test_successful_export_replaces_previous_file_with_utf8_complete_snapshot(self):
        with tempfile.TemporaryDirectory() as temporary:
            output = Path(temporary) / "snapshot.json"
            output.write_text("previous", encoding="utf-8")
            snapshot = export_snapshot(ProtocolResponder(), output)
            self.assertEqual(snapshot, json.loads(output.read_text(encoding="utf-8")))
            self.assertIn("Учебный", output.read_text(encoding="utf-8"))
            self.assertEqual([output], list(output.parent.iterdir()))


if __name__ == "__main__":
    unittest.main()
