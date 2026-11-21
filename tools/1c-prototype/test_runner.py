"""Offline checks for transport and isolation; these do not prove 1C compiles."""
import contextlib
import io
import json
from pathlib import Path
import subprocess
import tempfile
import threading
import time
import unittest
from unittest.mock import Mock, patch

from gateway import Dispatcher, MAX_REQUEST_BYTES
from runtime import MARKER_KIND, NativeError, OneCRuntime, read_json, write_json
import build as prototype_build


class BuildDiagnosticsTest(unittest.TestCase):
    """A real Designer error was misleadingly reported as a Windows profile problem."""

    def failure_output(self, message):
        output = io.StringIO()
        with patch.object(prototype_build, "from_arguments", return_value=object()), \
                patch.object(prototype_build, "build", side_effect=NativeError(message)), \
                patch("sys.argv", ["build.py"]), contextlib.redirect_stderr(output):
            self.assertEqual(1, prototype_build.main())
        return output.getvalue()

    def test_constant_metadata_error_keeps_diagnosis_without_profile_advice(self):
        message = "Constants/BaseId.xml: Ошибка - отсутствует один или более типов объекта Constant."
        output = self.failure_output(message)
        self.assertIn(message, output)
        self.assertNotIn("сеанса Windows", output)

    def test_actual_profile_access_error_includes_session_advice(self):
        for message in (
                r"Ошибка доступа к файлу 'C:\Users\demo\AppData\Roaming\1C\1CEStartt\ibases.v8i'. Отказано в доступе.",
                r"Access is denied: C:\Windows\Application Data"):
            with self.subTest(message=message):
                self.assertIn("сеанса Windows", self.failure_output(message))

    def test_unrelated_access_error_does_not_blame_windows_profile(self):
        output = self.failure_output("Ошибка доступа к файлу C:/test/source/Constants/BaseId.xml")
        self.assertNotIn("сеанса Windows", output)


class RunnerIsolationTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.platform = self.root / "1cv8t.exe"
        self.platform.write_bytes(b"not-executed")
        self.runtime = OneCRuntime(self.platform, self.root / "ave_tb-1c", timeout=1)

    def mark_database(self):
        self.runtime.ensure_owned(allow_new=True)
        self.runtime.database.mkdir()
        (self.runtime.database / "1Cv8.1CD").write_bytes(b"test database")

    def test_existing_unmarked_database_is_never_adopted(self):
        self.runtime.database.mkdir(parents=True)
        database = self.runtime.database / "1Cv8.1CD"
        database.write_bytes(b"existing user database")
        with self.assertRaises(NativeError):
            self.runtime.ensure_owned(allow_new=True)
        self.assertEqual(b"existing user database", database.read_bytes())
        self.assertFalse(self.runtime.marker.exists())

    def test_marker_belongs_to_exact_database_path(self):
        self.runtime.ensure_owned(allow_new=True)
        marker = read_json(self.runtime.marker)
        self.assertEqual(MARKER_KIND, marker["kind"])
        marker["database"] = str(self.root / "another database")
        write_json(self.runtime.marker, marker)
        with self.assertRaises(NativeError):
            self.runtime.ensure_owned()

    def test_invalid_marker_is_not_overwritten(self):
        self.runtime.root.mkdir(parents=True)
        self.runtime.marker.write_text("invalid", encoding="utf-8")
        with self.assertRaises(NativeError):
            self.runtime.ensure_owned(allow_new=True)
        self.assertEqual("invalid", self.runtime.marker.read_text())

    def test_semicolon_in_database_path_is_rejected(self):
        with self.assertRaises(NativeError):
            OneCRuntime(self.platform, self.root / "name;File=foreign")

    def test_response_is_read_from_unique_native_exchange_only(self):
        self.mark_database()
        captured = []

        def create_process(command, **options):
            captured.append((command, options))
            raw = command[command.index("/C") + 1]
            self.assertTrue(raw.startswith("ave_tb-command="))
            request = read_json(Path(raw[len("ave_tb-command="):]))
            self.assertNotIn("seed", request)
            write_json(Path(request["responsePath"]), {"status": 200, "body": {"from1C": True}})
            return Mock(wait=Mock(return_value=0))

        with patch("runtime.subprocess.Popen", side_effect=create_process):
            first = self.runtime.call("GET", "/v1/catalog")
            second = self.runtime.call("GET", "/v1/catalog")
        self.assertEqual({"status": 200, "body": {"from1C": True}}, first)
        self.assertEqual(first, second)
        self.assertNotEqual(captured[0][0][captured[0][0].index("/C") + 1],
                            captured[1][0][captured[1][0].index("/C") + 1])
        self.assertNotIn("shell", captured[0][1])

    def test_no_response_cannot_be_reported_as_success(self):
        self.mark_database()
        with patch("runtime.subprocess.Popen", return_value=Mock(wait=Mock(return_value=0))):
            with self.assertRaisesRegex(NativeError, "без JSON"):
                self.runtime.call("GET", "/v1/catalog")

    def test_only_owned_process_is_terminated_on_timeout(self):
        self.mark_database()
        process = Mock()
        process.wait.side_effect = [subprocess.TimeoutExpired("test", 1), 0]
        with patch("runtime.subprocess.Popen", return_value=process):
            with self.assertRaisesRegex(NativeError, "не завершила"):
                self.runtime.call("GET", "/v1/catalog")
        process.terminate.assert_called_once_with()
        process.kill.assert_not_called()

    def test_invalid_native_envelope_is_rejected(self):
        self.mark_database()

        def create_process(command, **options):
            request = read_json(Path(command[command.index("/C") + 1][15:]))
            write_json(Path(request["responsePath"]), {"status": True, "body": {}})
            return Mock(wait=Mock(return_value=0))

        with patch("runtime.subprocess.Popen", side_effect=create_process):
            with self.assertRaisesRegex(NativeError, "некорректный JSON"):
                self.runtime.call("GET", "/v1/catalog")


class GatewayTransportTest(unittest.TestCase):
    def test_known_json_is_forwarded_without_stock_calculation(self):
        native = Mock(return_value={"status": 200, "body": {"availableQuantity": 7}})
        data = {"lines": [{"quantity": 100}], "seed": True}
        result = Dispatcher(native).dispatch("POST", "/v1/availability", json.dumps(data).encode())
        self.assertEqual((200, {"availableQuantity": 7}), result)
        native.assert_called_once_with("POST", "/v1/availability", data)
        # A JSON body field called seed remains body data. It cannot initialise
        # the native database because the adapter does not pass the seed flag.

    def test_invalid_json_or_nonfinite_numbers_do_not_start_platform(self):
        native = Mock()
        dispatcher = Dispatcher(native)
        for payload in (b"{", b'{"quantity": NaN}', b"\xff"):
            self.assertEqual(400, dispatcher.dispatch("POST", "/v1/availability", payload)[0])
        native.assert_not_called()

    def test_oversize_and_unknown_routes_do_not_start_platform(self):
        native = Mock()
        dispatcher = Dispatcher(native)
        self.assertEqual(413, dispatcher.dispatch("POST", "/v1/availability", b" " * (MAX_REQUEST_BYTES + 1))[0])
        self.assertEqual(404, dispatcher.dispatch("POST", "/v1/reservations", b"{}")[0])
        native.assert_not_called()

    def test_native_failure_is_503_not_zero_stock(self):
        dispatcher = Dispatcher(Mock(side_effect=NativeError("deliberate offline test error")))
        with patch("gateway.sys.stderr"):
            status, body = dispatcher.dispatch("GET", "/v1/catalog")
        self.assertEqual(503, status)
        self.assertEqual("DATA_UNAVAILABLE", body["error"]["code"])
        self.assertNotIn("lines", body)

    def test_native_sessions_are_serialized(self):
        count_lock = threading.Lock()
        active = 0
        peak = 0

        def native(*args):
            nonlocal active, peak
            with count_lock:
                active += 1
                peak = max(active, peak)
            time.sleep(0.005)
            with count_lock:
                active -= 1
            return {"status": 200, "body": {}}

        dispatcher = Dispatcher(native)
        workers = [threading.Thread(target=dispatcher.dispatch, args=("GET", "/v1/catalog")) for _ in range(6)]
        for worker in workers:
            worker.start()
        for worker in workers:
            worker.join(timeout=2)
            self.assertFalse(worker.is_alive())
        self.assertEqual(1, peak)


if __name__ == "__main__":
    unittest.main()
