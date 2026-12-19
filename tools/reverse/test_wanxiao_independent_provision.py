#!/usr/bin/env python3
"""Offline tests for independent TSM renewal, clock calibration and delivery."""
from __future__ import annotations

import io
import json
import subprocess
import tempfile
import unittest
from contextlib import redirect_stderr, redirect_stdout
from pathlib import Path
from unittest.mock import Mock, patch

import wanxiao_independent_provision as subject
from wanxiao_tsm_provision import (
    TsmCardSync,
    TsmKeyMaterial,
    TsmProfile,
    estimate_clock_offset_ms,
)

D_KEY = bytes.fromhex("00112233445566778899aabbccddeeff")
E_KEY = bytes.fromhex("102132435465768798a9bacbdcedfe0f")
SNR = bytes.fromhex("9a1764d3")
SESSION = "synthetic-session-not-a-live-token"
SERVER_TIME = "2026121900184200"


def synthetic_material() -> TsmKeyMaterial:
    return TsmKeyMaterial(D_KEY, E_KEY, 3.0, 24, SERVER_TIME, "0011")


def synthetic_sync() -> TsmCardSync:
    return TsmCardSync("123456789", "1355", SNR, None)


def synthetic_profile() -> dict[str, object]:
    # app_version is intentionally a string: that is the field form returned by
    # the independent login state and accepted by the working TSM endpoint.
    return {
        "session_id": SESSION, "asn": "123456789", "customer_id": "77222",
        "imei": "synthetic-device-id", "msisdn": "10000000000",
        "customer_code": "1355", "app_version": "1050836101",
        "mobile_model": "synthetic-model", "os_name": "android 13", "partner": 1,
    }


class FakeProvisionClient:
    def __init__(self, profile: TsmProfile, timeout: float) -> None:
        self.profile = profile
        self.timeout = timeout
        self.calls: list[object] = []

    def fetch_fingerprint(self) -> bytes:
        self.calls.append("fingerprint")
        return bytes.fromhex("01020304")

    def sync_card(self) -> TsmCardSync:
        self.calls.append("sync")
        return synthetic_sync()

    def fetch_key(self, snr: bytes) -> TsmKeyMaterial:
        self.calls.append(("key", snr))
        return synthetic_material()


class ClockCalibrationTests(unittest.TestCase):
    def test_measure_uses_midpoint_and_rejects_scheduling_outlier(self) -> None:
        desktop = iter([1_000, 1_010, 2_000, 2_020, 3_000, 3_010, 4_000, 4_020])
        phone = iter([1_500, 2_500, 3_490, 9_000])
        result = subject.measure_phone_minus_desktop_ms(
            lambda: next(phone), lambda: next(desktop), samples=4
        )
        # Four samples put the median between 490 and 495; round() is half-even.
        self.assertEqual(result, 492)

    def test_measure_rejects_bad_sample_counts_and_backward_clock(self) -> None:
        for bad in (0, -1, 22, True):
            with self.subTest(samples=bad), self.assertRaises(ValueError):
                subject.measure_phone_minus_desktop_ms(lambda: 1, lambda: 1, bad)  # type: ignore[arg-type]
        desktop = iter([10, 9])
        with self.assertRaises(ValueError):
            subject.measure_phone_minus_desktop_ms(lambda: 20, lambda: next(desktop), samples=1)

    def test_phone_time_diff_translates_existing_estimator_to_phone_epoch(self) -> None:
        material = synthetic_material()
        desktop_receive_ms = 1_797_610_722_911
        roundtrip_ms = 345
        delta = 1_386
        desktop_offset = estimate_clock_offset_ms(material, desktop_receive_ms, roundtrip_ms)
        phone_offset = subject.estimate_phone_time_diff_ms(
            material, desktop_receive_ms, roundtrip_ms, delta
        )
        self.assertEqual(phone_offset, desktop_offset - delta)
        self.assertEqual(desktop_offset, phone_offset + delta)
        # Half the response RTT is applied once, in the server-to-phone offset.
        shifted_receive = desktop_receive_ms + delta
        self.assertEqual(phone_offset, estimate_clock_offset_ms(material, shifted_receive, roundtrip_ms))
        with self.assertRaises(ValueError):
            subject.estimate_phone_time_diff_ms(material, 100, -1, delta)
        with self.assertRaises(ValueError):
            subject.estimate_phone_time_diff_ms(material, True, roundtrip_ms, delta)  # type: ignore[arg-type]

    @patch("wanxiao_independent_provision.subprocess.run")
    def test_read_phone_clock_parses_adb_stdout(self, run: Mock) -> None:
        run.return_value = subprocess.CompletedProcess([], 0, b"1797610730123\r\n", b"")
        self.assertEqual(subject.read_phone_clock_ms("adb-bin", "synthetic-serial"), 1797610730123)
        run.assert_called_once_with(
            ["adb-bin", "-s", "synthetic-serial", "shell", "date", "+%s%3N"],
            capture_output=True, timeout=15, check=False,
        )

    @patch("wanxiao_independent_provision.subprocess.run")
    def test_read_phone_clock_rejects_bad_adb_replies(self, run: Mock) -> None:
        for reply in (
            subprocess.CompletedProcess([], 1, b"1797610730123", b""),
            subprocess.CompletedProcess([], 0, b"not-a-clock", b""),
            subprocess.CompletedProcess([], 0, b"", b""),
        ):
            with self.subTest(reply=reply), self.assertRaises(RuntimeError):
                run.return_value = reply
                subject.read_phone_clock_ms("adb-bin", "synthetic-serial")
        run.side_effect = OSError("adb missing")
        with self.assertRaisesRegex(RuntimeError, "^cannot read phone clock: OSError$"):
            subject.read_phone_clock_ms("adb-bin", "synthetic-serial")


class ProvisionTests(unittest.TestCase):
    def test_fresh_provision_syncs_then_uses_the_returned_serial(self) -> None:
        client = FakeProvisionClient(subject.TsmProfile(**synthetic_profile()), timeout=9.0)  # type: ignore[arg-type]
        clock = iter([1_000, 1_345])
        material, synced, received, rtt = subject.fresh_provision(client, lambda: next(clock))
        self.assertIs(material.d_key, D_KEY)
        self.assertEqual(synced.snr, SNR)
        self.assertEqual((received, rtt), (1_345, 345))
        self.assertEqual(client.calls, ["fingerprint", "sync", ("key", SNR)])

    def test_profile_must_match_current_incomplete_or_extra_fields_rejected(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            session_file = root / subject.SESSION_NAME
            profile_file = root / subject.PROFILE_NAME
            profile_file.write_text(json.dumps(synthetic_profile()), encoding="utf-8")
            session_file.write_text(json.dumps({"session": SESSION, "user": {"id": "synthetic"}}), encoding="utf-8")
            raw, profile, session = subject.load_matching_profile(root)
            self.assertEqual(raw["session_id"], SESSION)
            self.assertIsInstance(profile, TsmProfile)
            self.assertEqual(session, SESSION)

            other = synthetic_profile()
            other["session_id"] = "some-other-session"
            profile_file.write_text(json.dumps(other), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "not bound"):
                subject.load_matching_profile(root)

            other = synthetic_profile()
            other["unexpected"] = "x"
            profile_file.write_text(json.dumps(other), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "unexpected schema"):
                subject.load_matching_profile(root)

            session_file.write_text(json.dumps({"session": SESSION}), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "incomplete"):
                subject.load_matching_profile(root)

    def test_private_record_and_delivery_adapter(self) -> None:
        material = synthetic_material()
        desktop_receive_ms = 1_797_610_722_911
        roundtrip_ms = 345
        delta = 1_386
        desktop_offset = estimate_clock_offset_ms(material, desktop_receive_ms, roundtrip_ms)
        phone_offset = subject.estimate_phone_time_diff_ms(material, desktop_receive_ms, roundtrip_ms, delta)
        record = subject.build_private_record(
            material, synthetic_sync(), desktop_receive_ms=desktop_receive_ms,
            roundtrip_ms=roundtrip_ms, phone_minus_desktop_ms=delta,
            desktop_offset_ms=desktop_offset, time_diff_ms=phone_offset, session=SESSION,
        )
        self.assertEqual(record["origin"], "independent_tsm_no_official_app")
        self.assertEqual(record["d_key"], D_KEY.hex().upper())
        self.assertEqual(record["e_key"], E_KEY.hex().upper())
        self.assertEqual((record["t3_minutes"], record["t2"]), (3.0, 24))
        self.assertEqual(record["time_diff_ms"], phone_offset)
        self.assertEqual(record["estimate_clock_offset_ms"], phone_offset)
        self.assertNotIn(SESSION, json.dumps(record))
        self.assertEqual(subject.delivery_payload(material, phone_offset), {
            "d": D_KEY.hex().upper(), "e": E_KEY.hex().upper(), "timeDiff": phone_offset,
        })
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / subject.MATERIAL_NAME
            subject.save_private_record(target, record)
            self.assertEqual(json.loads(target.read_text(encoding="utf-8")), record)
            self.assertFalse(target.with_name(target.name + ".tmp").exists())
            with self.assertRaises(ValueError):
                subject.build_private_record(
                    material, synthetic_sync(), desktop_receive_ms=desktop_receive_ms,
                    roundtrip_ms=roundtrip_ms, phone_minus_desktop_ms=delta,
                    desktop_offset_ms=desktop_offset + 1, time_diff_ms=phone_offset, session=SESSION,
                )

    def test_cli_success_does_not_echo_keys_or_session(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / subject.SESSION_NAME).write_text(json.dumps({"session": SESSION, "user": {"id": "synthetic"}}), encoding="utf-8")
            (root / subject.PROFILE_NAME).write_text(json.dumps(synthetic_profile()), encoding="utf-8")
            deliver = Mock(return_value=True)
            clock = iter([1_797_610_722_600, 1_797_610_722_911, 1_797_610_723_500])
            out, err = io.StringIO(), io.StringIO()
            with patch.object(subject, "TsmProvisionClient", FakeProvisionClient), \
                 patch.object(subject, "desktop_clock_ms", side_effect=lambda: next(clock)), \
                 patch.object(subject, "measure_phone_minus_desktop_ms", return_value=1_386), \
                 patch.object(subject, "deliver_android", deliver):
                with redirect_stdout(out), redirect_stderr(err):
                    rc = subject.main(["--private-dir", str(root), "--adb", "fake-adb", "--deliver"])
            self.assertEqual(rc, 0, err.getvalue())
            text = out.getvalue() + err.getvalue()
            for secret in (D_KEY.hex().upper(), E_KEY.hex().upper(), D_KEY.hex(), E_KEY.hex(), SESSION):
                self.assertNotIn(secret, text)
            saved = json.loads((root / subject.MATERIAL_NAME).read_text(encoding="utf-8"))
            self.assertEqual(saved["d_key"], D_KEY.hex().upper())
            self.assertEqual(
                saved["time_diff_ms"],
                estimate_clock_offset_ms(synthetic_material(), 1_797_610_722_911, 311) - 1_386,
            )
            deliver.assert_called_once()
            args = deliver.call_args.args
            self.assertEqual(args[:3], ("fake-adb", subject.DEFAULT_DEVICE, subject.DEFAULT_PACKAGE))
            self.assertEqual(args[3]["d"], D_KEY.hex().upper())
            self.assertEqual(args[3]["timeDiff"], saved["time_diff_ms"])
            self.assertIn("未修改或读取官方 App", text)

    def test_cli_returns_config_error_before_network(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            err = io.StringIO()
            with patch.object(subject, "TsmProvisionClient") as client, redirect_stderr(err):
                rc = subject.main(["--private-dir", directory])
            self.assertEqual(rc, 2)
            client.assert_not_called()
            self.assertIn("配置错误", err.getvalue())


if __name__ == "__main__":
    unittest.main()
