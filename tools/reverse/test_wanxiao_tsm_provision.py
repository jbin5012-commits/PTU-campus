#!/usr/bin/env python3
"""Synthetic tests for the reconstructed Wanxiao TSM provisioning client."""

from __future__ import annotations

import json
import unittest

from wanxiao_tsm_provision import (
    TSM_URL,
    TsmError,
    TsmCardSync,
    TsmKeyMaterial,
    TsmProfile,
    TsmProvisionClient,
    TsmRemoteError,
    estimate_clock_offset_ms,
    parse_server_time_ms,
)
from wanxiao_qr_native import generate_totp


SESSION = "synthetic-session-not-a-real-token"
D_KEY = bytes(range(0x10, 0x20))
E_KEY = bytes(range(0x20, 0x30))
SNR = bytes(range(1, 5))
NOW = 1485143131077
OFFSET = 0.1
EXPECTED_CODE = "17519202920141026521037537"
EXPECTED_QR = "05192029201410265210"
SERVER_TIME = "2026121822395700"


def profile(**updates: object) -> TsmProfile:
    values: dict[str, object] = {
        "session_id": SESSION,
        "asn": "123456789",
        "customer_id": "77222",
        "imei": "synthetic-device-id",
        "msisdn": "10000000000",
    }
    values.update(updates)
    return TsmProfile(**values)  # type: ignore[arg-type]


def json_bytes(obj: object) -> bytes:
    return json.dumps(obj, separators=(",", ":")).encode()


def finger_response(snr: str = "01020304") -> bytes:
    inner = {
        "RESULT": "100",
        "MSG": "synthetic",
        "BODY": {"OUTID": "not-retained", "SCARDSNR": snr},
    }
    return json_bytes({"data": json.dumps(inner, separators=(",", ":")),
                       "resultCode": 0, "resultMessage": "success"})


class FakeTransport:
    def __init__(self, responses: list[bytes]) -> None:
        self.responses = list(responses)
        self.requests: list[tuple[str, dict[str, object], dict[str, str], float]] = []

    def __call__(self, url: str, body: bytes, headers: dict[str, str], timeout: float) -> bytes:
        self.requests.append((url, json.loads(body), dict(headers), timeout))
        return self.responses.pop(0)


class ProvisioningTests(unittest.TestCase):
    def test_fingerprint_envelope_key_request_and_native_output(self) -> None:
        material = {
            "d": D_KEY.hex(), "e": E_KEY.hex(),
            "resultCode": 0, "resultMessage": "success",
            "t2": 24, "t3": OFFSET, "time": SERVER_TIME, "version": "0011",
        }
        transport = FakeTransport([finger_response(), json_bytes(material)])
        client = TsmProvisionClient(profile(), transport, timeout=7.5)
        provision = client.provision()

        self.assertEqual(len(transport.requests), 2)
        url, finger, headers, timeout = transport.requests[0]
        self.assertEqual(url, TSM_URL)
        self.assertEqual(headers["Content-Type"], "application/json; charset=utf-8")
        self.assertEqual(timeout, 7.5)
        expected_fp = {
            "asn": f"{123456789:016X}",
            "customerid": "77222",
            "deviceid": "02135577222synthetic-device-id",
        }
        self.assertEqual(finger["command"], "TSM01008")
        self.assertEqual(finger["service"], "GetFingerInfo")
        self.assertEqual(json.loads(str(finger["data"])), expected_fp)
        self.assertEqual(finger["asn"], "123456789")
        self.assertEqual(finger["sessionId"], SESSION)
        self.assertEqual(finger["appVersion"], 1050836101)
        self.assertEqual(finger["customerCode"], "1355")
        self.assertEqual(finger["partner"], 1)

        _, key_request, _, _ = transport.requests[1]
        self.assertEqual(key_request["command"], "getNewCapecKey")
        self.assertEqual(key_request["cardsnr"], "01020304")
        self.assertNotIn("service", key_request)
        self.assertNotIn("data", key_request)
        self.assertEqual(provision.snr, SNR)
        self.assertEqual(provision.material.d_key, D_KEY)
        self.assertEqual(provision.material.e_key, E_KEY)
        self.assertEqual(provision.material.t3_minutes, OFFSET)
        self.assertEqual(provision.material.t2, 24)

        # Known native oracle vector: confirms the two modules fit together.
        result = generate_totp(
            d_key=provision.material.d_key,
            e_key=provision.material.e_key,
            snr=provision.snr,
            timestamp_ms=NOW,
            diff=provision.material.t3_minutes,
        )
        self.assertEqual(result.c_token, EXPECTED_CODE)
        self.assertEqual(result.c_qr, EXPECTED_QR)

    def test_server_timestamp_and_clock_offset_are_coarse_estimates(self) -> None:
        self.assertEqual(parse_server_time_ms(SERVER_TIME), 1797604797000)
        material = TsmKeyMaterial(D_KEY, E_KEY, 3.0, 24, SERVER_TIME, "0011")
        self.assertEqual(estimate_clock_offset_ms(material, 1797604798000, 80), -960)
        for invalid in ("2026023022395701", "20261218223957", "20261218223957011", "abcdefghijklmnopqr"):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                parse_server_time_ms(invalid)
        with self.assertRaises(ValueError):
            estimate_clock_offset_ms(material, 0, -1)
        with self.assertRaises(ValueError):
            estimate_clock_offset_ms(material, True)

    def test_secrets_are_redacted_from_repr_and_remote_error(self) -> None:
        material = TsmKeyMaterial(D_KEY, E_KEY, 3.0, 24, SERVER_TIME, "0011")
        provision = __import__("wanxiao_tsm_provision").TsmProvision(material, SNR)
        for rendered in (repr(material), repr(provision), str(material), str(provision)):
            self.assertNotIn(D_KEY.hex().upper(), rendered.upper())
            self.assertNotIn(E_KEY.hex().upper(), rendered.upper())
            self.assertNotIn("01020304", rendered)
        transport = FakeTransport([json_bytes({"resultCode": 401, "resultMessage": "expired"})])
        with self.assertRaises(TsmRemoteError) as caught:
            TsmProvisionClient(profile(), transport).provision()
        self.assertEqual(caught.exception.code, "401")
        self.assertNotIn(SESSION, str(caught.exception))
        self.assertNotIn("synthetic-device-id", str(caught.exception))

    def test_fingerprint_business_failures_do_not_return_material(self) -> None:
        data = json.dumps({"RESULT": "101", "MSG": "not ready", "BODY": {"SCARDSNR": "01020304"}})
        transport = FakeTransport([json_bytes({"resultCode": 0, "data": data})])
        with self.assertRaises(TsmRemoteError) as caught:
            TsmProvisionClient(profile(), transport).fetch_fingerprint()
        self.assertEqual(caught.exception.code, "101")
        self.assertEqual(len(transport.requests), 1)
        for response in (b"", b"[]", b"{", b"{}", json_bytes({"resultCode": 0, "data": "bad json"}),
                         json_bytes({"resultCode": 0, "data": {"RESULT": "100", "BODY": {"SCARDSNR": "0102"}}}),
                         json_bytes({"resultCode": 0, "data": {"RESULT": "100", "BODY": {"SCARDSNR": "ZZZZZZZZ"}}})):
            with self.subTest(response=response), self.assertRaises(TsmError):
                TsmProvisionClient(profile(), FakeTransport([response])).fetch_fingerprint()

    def test_invalid_key_material_is_rejected_without_echo(self) -> None:
        valid = {"d": D_KEY.hex(), "e": E_KEY.hex(), "t2": 24, "t3": 3,
                 "time": SERVER_TIME, "version": "0011", "resultCode": 0}
        invalid_cases = [
            {"d": "00" * 15}, {"e": "00" * 17}, {"d": None}, {"t2": True},
            {"t3": 0}, {"t3": float("nan")}, {"t3": "3"}, {"time": "bad"}, {"version": 11},
        ]
        for update in invalid_cases:
            response = dict(valid, **update)
            client = TsmProvisionClient(profile(), FakeTransport([json_bytes(response)]))
            with self.subTest(update=update), self.assertRaises(TsmError) as caught:
                client.fetch_key(SNR)
            self.assertNotIn("not-retained", str(caught.exception))
        for bad_snr in ("01020304", bytearray(SNR), b"123", b"12345", None):
            with self.subTest(snr=bad_snr), self.assertRaises(ValueError):
                TsmProvisionClient(profile()).fetch_key(bad_snr)  # type: ignore[arg-type]

    def test_transport_failure_hides_request_and_response_details(self) -> None:
        def failing(*_args: object) -> bytes:
            raise TsmError("TSM transport failed: URLError")

        with self.assertRaises(TsmError) as caught:
            TsmProvisionClient(profile(), failing).fetch_fingerprint()
        self.assertEqual(str(caught.exception), "TSM transport failed: URLError")
        oversized = b"x" * (64 * 1024 + 1)
        with self.assertRaises(TsmError):
            TsmProvisionClient(profile(), FakeTransport([oversized])).fetch_fingerprint()

    def test_profile_and_client_input_validation(self) -> None:
        for updates in ({"session_id": " "}, {"session_id": "a b"}, {"asn": "-1"},
                        {"asn": "0"}, {"asn": str(1 << 64)}, {"customer_id": "x"},
                        {"imei": ""}, {"customer_code": "x"}):
            with self.subTest(updates=updates), self.assertRaises(ValueError):
                profile(**updates)
        for timeout in (0, -1, float("nan"), float("inf"), True):
            with self.subTest(timeout=timeout), self.assertRaises(ValueError):
                TsmProvisionClient(profile(), FakeTransport([]), timeout=timeout)  # type: ignore[arg-type]

    def test_sync_card_uses_update_request_and_returns_new_fingerprint(self) -> None:
        response = {
            "resultCode": 0,
            "resultMessage": "success",
            "asn": 223456789,
            "customerCode": "1355",
            "scardsnr": "A1B2C3D4",
            "outid": "synthetic-out-id",
            "userName": "not-retained",
            "mobile": "not-retained",
        }
        transport = FakeTransport([json_bytes(response)])
        client = TsmProvisionClient(profile(iccid="synthetic-iccid"), transport)
        synced = client.sync_card()
        self.assertIsInstance(synced, TsmCardSync)
        self.assertEqual((synced.asn, synced.customer_code, synced.snr), ("223456789", "1355", bytes.fromhex("A1B2C3D4")))
        self.assertEqual(len(transport.requests), 1)
        _, request, _, _ = transport.requests[0]
        self.assertEqual(request, {
            "appVersion": 1050836101,
            "command": "updateVCardInfo",
            "customerCode": "1355",
            "deviceid": "02135577222synthetic-device-id",
            "iccid": "synthetic-iccid",
            "imei": "synthetic-device-id",
            "msisdn": "10000000000",
            "partner": 0,
            "sessionId": SESSION,
        })
        for secret in (SESSION, "synthetic-device-id", "10000000000", "A1B2C3D4", "synthetic-out-id"):
            self.assertNotIn(secret, repr(synced))

    def test_sync_card_accepts_wrapped_success_but_rejects_bad_responses(self) -> None:
        wrapped = json_bytes({"resultCode": 0, "data": json.dumps({
            "RESULT": "100", "BODY": {"SCARDSNR": "01020304", "asn": "123", "customerCode": "1355"},
        })})
        synced = TsmProvisionClient(profile(), FakeTransport([wrapped])).sync_card()
        self.assertEqual(synced.snr, SNR)
        failures = [
            json_bytes({"resultCode": 0, "data": json.dumps({"RESULT": "110001", "MSG": "card state"})}),
            json_bytes({"resultCode": 0, "data": "not json"}),
            json_bytes({"resultCode": 0, "data": {}}),
            json_bytes({"resultCode": 0, "scardsnr": "0102", "asn": "123", "customerCode": "1355"}),
            json_bytes({"resultCode": 0, "scardsnr": "ZZZZZZZZ", "asn": "123", "customerCode": "1355"}),
            json_bytes({"resultCode": 0, "scardsnr": "01020304", "asn": "abc", "customerCode": "1355"}),
            json_bytes({"resultCode": 0, "scardsnr": "01020304", "asn": "123", "customerCode": "bad"}),
        ]
        for response in failures:
            with self.subTest(response=response), self.assertRaises((TsmError, TsmRemoteError)) as caught:
                TsmProvisionClient(profile(), FakeTransport([response])).sync_card()
            self.assertNotIn(SESSION, str(caught.exception))


if __name__ == "__main__":
    unittest.main()
