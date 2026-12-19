#!/usr/bin/env python3
"""HTTP provisioning primitives observed in Wanxiao's virtual-card TSM flow.

This module uses a short-lived session and card/account identifiers which the
caller already obtained from an authenticated account.  It does not log in,
extract a session, discover those identifiers, or print request/response
bodies.  Key material is returned only in memory.

Two calls are implemented:

* ``TSM01008 / GetFingerInfo`` -> account card serial (``SCARDSNR``);
* ``getNewCapecKey`` with that serial -> encrypted card keys and window info.

Both operations were demonstrated in plain Python against the live endpoint,
without loading Frida or the native virtual-card library.  That run reused an
authenticated session and device/profile identifiers previously captured
from the official client.  This module does not perform login or discover
those values; see ``docs/wanxiao-tsm.md`` for the evidence boundary.
"""

from __future__ import annotations

import argparse
import json
import math
import sys
import time
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Callable, Mapping

try:
    from .wanxiao_qr_native import generate_totp
except ImportError:  # direct script execution
    from wanxiao_qr_native import generate_totp

TSM_URL = "https://vmcard.17wanxiao.com/tsm_iface/app_service.action"
OBSERVED_CUSTOMER_CODE = "1355"
OBSERVED_APP_VERSION = 1050836101
_CHINA_TZ = timezone(timedelta(hours=8))
_MAX_RESPONSE_BYTES = 64 * 1024


class TsmError(RuntimeError):
    """Base error; messages deliberately contain no session or key values."""


class TsmRemoteError(TsmError):
    """The TSM endpoint answered but rejected the request."""

    def __init__(self, code: Any, message: Any = "") -> None:
        self.code = str(code)
        self.remote_message = str(message)[:160]
        super().__init__(f"TSM rejected request ({self.code}): {self.remote_message}")


@dataclass(frozen=True)
class TsmProfile:
    """Account/device identifiers used by the observed Android TSM requests.

    ``asn`` is the decimal account/card number.  The observed server receives
    its 16-digit uppercase hex form as the inner fingerprint ``asn`` and its
    decimal form on the outer envelope.  The other values come from the
    official client's user/device profile, not from the public H5 water token.
    """

    session_id: str = field(repr=False)
    asn: str
    customer_id: str
    imei: str = field(repr=False)
    msisdn: str = field(repr=False)
    customer_code: str = OBSERVED_CUSTOMER_CODE
    app_version: int = OBSERVED_APP_VERSION
    mobile_model: str = "PHK110"
    os_name: str = "android 13"
    partner: int = 1
    iccid: str = field(default="", repr=False)

    def __post_init__(self) -> None:
        self.validate()

    def validate(self) -> None:
        if not self.session_id.strip() or any(c.isspace() for c in self.session_id):
            raise ValueError("session_id must be a non-empty token without whitespace")
        if not self.asn.isdigit() or not self.customer_id.isdigit():
            raise ValueError("asn and customer_id must be decimal identifiers")
        if not 0 < int(self.asn) < 1 << 64:
            raise ValueError("asn is outside the 64-bit card-number range")
        if not self.customer_code.isdigit() or int(self.partner) < 0:
            raise ValueError("customer_code/partner are invalid")
        if not self.imei.strip() or not self.msisdn.strip() or not self.mobile_model.strip() or not self.os_name.strip():
            raise ValueError("device identifiers must not be empty")

    def fingerprint_fields(self) -> dict[str, str]:
        self.validate()
        # The official wire format is compact JSON text inside the data field.
        data = {
            "asn": f"{int(self.asn):016X}",
            "customerid": self.customer_id,
            "deviceid": f"02{self.customer_code}{self.customer_id}{self.imei}",
        }
        return {
            "asn": str(int(self.asn)),
            "customerid": data["customerid"],
            "deviceid": data["deviceid"],
            "data_json": json.dumps(data, separators=(",", ":"), ensure_ascii=False),
        }


@dataclass(frozen=True)
class TsmKeyMaterial:
    """Validated material from ``getNewCapecKey``; secrets are not in repr."""

    d_key: bytes = field(repr=False)
    e_key: bytes = field(repr=False)
    t3_minutes: float
    t2: int
    server_time: str
    version: str

    def __repr__(self) -> str:
        return (
            f"TsmKeyMaterial(d_key=<redacted>, e_key=<redacted>, "
            f"t3_minutes={self.t3_minutes!r}, t2={self.t2!r}, "
            f"server_time={self.server_time!r}, version={self.version!r})"
        )


@dataclass(frozen=True)
class TsmProvision:
    """One fingerprint + key response.  Never serialize this object directly."""

    material: TsmKeyMaterial
    snr: bytes = field(repr=False)

    def __repr__(self) -> str:
        return f"TsmProvision(material={self.material!r}, snr=<redacted>)"


@dataclass(frozen=True)
class TsmCardSync:
    """Non-secret card binding returned by ``updateVCardInfo``.

    The server can renew the account's card serial during this operation.
    Consequently callers should pass ``snr`` to :meth:`fetch_key` instead of
    reusing an older fingerprint. Account identifiers stay out of ``repr``.
    """

    asn: str = field(repr=False)
    customer_code: str = field(repr=False)
    snr: bytes = field(repr=False)
    out_id: str | None = field(default=None, repr=False)

    def __repr__(self) -> str:
        return "TsmCardSync(asn=<redacted>, customer_code=<redacted>, snr=<redacted>, out_id=<redacted>)"


Transport = Callable[[str, bytes, dict[str, str], float], bytes]


def _urllib_transport(url: str, body: bytes, headers: dict[str, str], timeout: float) -> bytes:
    request = urllib.request.Request(url, data=body, headers=headers, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.read(_MAX_RESPONSE_BYTES + 1)
    except urllib.error.HTTPError as exc:
        raise TsmError(f"TSM HTTP error {exc.code}") from None
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        # Do not include request headers/body in an error chain or log line.
        raise TsmError(f"TSM transport failed: {type(exc).__name__}") from None


def _response_object(raw: bytes) -> dict[str, Any]:
    if len(raw) > _MAX_RESPONSE_BYTES:
        raise TsmError("TSM response exceeded size limit")
    try:
        obj = json.loads(raw.decode("utf-8-sig"))
    except (UnicodeDecodeError, json.JSONDecodeError):
        raise TsmError("TSM response was not valid JSON") from None
    if not isinstance(obj, dict):
        raise TsmError("TSM response was not an object")
    if obj.get("resultCode") != 0:
        raise TsmRemoteError(obj.get("resultCode", "missing"), obj.get("resultMessage", ""))
    return obj


def parse_server_time_ms(value: str) -> int:
    """Parse the 16-digit Asia/Shanghai ``yyyyMMddHHmmssCC`` TSM timestamp."""

    if not isinstance(value, str) or len(value) != 16 or not value.isdigit():
        raise ValueError("TSM server time must have 16 decimal digits")
    try:
        base = datetime.strptime(value[:14], "%Y%m%d%H%M%S").replace(tzinfo=_CHINA_TZ)
    except ValueError:
        raise ValueError("TSM server time has an invalid calendar value") from None
    return int(base.timestamp() * 1000) + int(value[14:16]) * 10


def estimate_clock_offset_ms(material: TsmKeyMaterial, local_receive_ms: int, roundtrip_ms: int = 0) -> int:
    """Estimate server-minus-local milliseconds from a key response timestamp.

    This is a coarse estimate for correcting the local clock used with fresh
    material.  It assumes the timestamp is generated near the response and
    attributes half the measured round trip to the return leg.  The native
    cache's ``timeDiff`` was a negative offset on the observed device; the
    exact server/client timestamp algorithm remains to be verified live.
    """

    if isinstance(local_receive_ms, bool) or not isinstance(local_receive_ms, int):
        raise ValueError("local_receive_ms must be an integer")
    if isinstance(roundtrip_ms, bool) or not isinstance(roundtrip_ms, int) or roundtrip_ms < 0:
        raise ValueError("roundtrip_ms must be a non-negative integer")
    return parse_server_time_ms(material.server_time) + roundtrip_ms // 2 - local_receive_ms


class TsmProvisionClient:
    """Minimal two-request TSM client with an injectable transport for tests."""

    def __init__(
        self,
        profile: TsmProfile,
        transport: Transport | None = None,
        *,
        timeout: float = 15.0,
        clock_ms: Callable[[], int] | None = None,
    ) -> None:
        profile.validate()
        if isinstance(timeout, bool) or not isinstance(timeout, (int, float)) or not math.isfinite(timeout) or timeout <= 0:
            raise ValueError("timeout must be positive")
        self.profile = profile
        self._transport = transport or _urllib_transport
        self.timeout = float(timeout)
        self._clock_ms = clock_ms or (lambda: time.time_ns() // 1_000_000)
        self._common = self._envelope_fields()

    def _envelope_fields(self) -> dict[str, Any]:
        p = self.profile
        return {
            "appVersion": p.app_version,
            "customerCode": p.customer_code,
            "imei": p.imei,
            "mobileModel": p.mobile_model,
            "msisdn": p.msisdn,
            "os": p.os_name,
            "partner": p.partner,
            "sessionId": p.session_id,
        }

    def _post(self, fields: dict[str, Any]) -> bytes:
        # Compact signed UTF-8 JSON, as sent by the official OkHttp client.
        body = json.dumps(fields, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
        headers = {
            "Accept": "application/json",
            "Content-Type": "application/json; charset=utf-8",
            "User-Agent": "Android client",
        }
        return self._transport(TSM_URL, body, headers, self.timeout)

    def fetch_fingerprint(self) -> bytes:
        """Request only the current account's card serial and validate it."""

        fp = self.profile.fingerprint_fields()
        body = dict(self._common)
        body.update(
            asn=fp["asn"],
            command="TSM01008",
            service="GetFingerInfo",
            data=fp["data_json"],
        )
        obj = _response_object(self._post(body))
        inner = obj.get("data")
        if isinstance(inner, str):
            try:
                inner = json.loads(inner)
            except json.JSONDecodeError:
                raise TsmError("GetFingerInfo data was not valid JSON") from None
        if not isinstance(inner, dict) or str(inner.get("RESULT")) != "100":
            raise TsmRemoteError(inner.get("RESULT", "missing") if isinstance(inner, dict) else "invalid",
                                 inner.get("MSG", "") if isinstance(inner, dict) else "")
        card = inner.get("BODY")
        snr_text = card.get("SCARDSNR") if isinstance(card, dict) else None
        if not isinstance(snr_text, str) or len(snr_text) != 8:
            raise TsmError("GetFingerInfo returned an invalid card serial")
        try:
            snr = bytes.fromhex(snr_text)
        except ValueError:
            raise TsmError("GetFingerInfo card serial was not hexadecimal") from None
        if len(snr) != 4:
            raise TsmError("GetFingerInfo card serial had the wrong length")
        return snr

    def sync_card(self) -> TsmCardSync:
        """Ask TSM to synchronize/bind this account's virtual card.

        This reconstructs ``UpdateVCardInfoReq`` as serialized by the official
        Android client: FastJSON omits null fields and includes the primitive
        ``partner`` default (zero). It is distinct from the older general TSM
        envelope, which uses partner one and a different field set.

        A successful response is handled in memory only. In particular, no
        phone number, real name, or session is copied into this result.
        """

        p = self.profile
        fp = p.fingerprint_fields()
        # These are the fields actually assigned by updateVCardInfoNew()
        # after FastJSON serialization; do not mix in _common wholesale.
        fields: dict[str, Any] = {
            "appVersion": p.app_version,
            "command": "updateVCardInfo",
            "customerCode": p.customer_code,
            "deviceid": fp["deviceid"],
            "iccid": p.iccid,
            "imei": p.imei,
            "msisdn": p.msisdn,
            "partner": 0,
            "sessionId": p.session_id,
        }
        obj = _response_object(self._post(fields))
        inner: Any = obj
        if isinstance(obj.get("data"), str):
            try:
                inner = json.loads(obj["data"])
            except json.JSONDecodeError:
                raise TsmError("updateVCardInfo data was not valid JSON") from None
        elif isinstance(obj.get("data"), dict):
            inner = obj["data"]
        if not isinstance(inner, dict):
            raise TsmError("updateVCardInfo returned an invalid response")
        if "RESULT" in inner and str(inner["RESULT"]) != "100":
            raise TsmRemoteError(inner["RESULT"], inner.get("MSG", ""))
        card = inner.get("BODY") if isinstance(inner.get("BODY"), dict) else inner
        snr_text = card.get("SCARDSNR", card.get("scardsnr"))
        if not isinstance(snr_text, str) or len(snr_text) != 8:
            raise TsmError("updateVCardInfo returned an invalid card serial")
        try:
            snr = bytes.fromhex(snr_text)
        except ValueError:
            raise TsmError("updateVCardInfo card serial was not hexadecimal") from None
        if len(snr) != 4:
            raise TsmError("updateVCardInfo card serial had the wrong length")
        asn_raw = card.get("asn", card.get("ASN"))
        customer_code = card.get("customerCode", card.get("CUSTOMERCODE"))
        if isinstance(asn_raw, bool) or not isinstance(asn_raw, (str, int)):
            raise TsmError("updateVCardInfo returned an invalid asn")
        if isinstance(customer_code, bool) or not isinstance(customer_code, (str, int)):
            raise TsmError("updateVCardInfo returned an invalid customer code")
        asn, customer_code = str(asn_raw), str(customer_code)
        if not asn.isdigit() or not 0 < int(asn) < 1 << 64 or not customer_code.isdigit():
            raise TsmError("updateVCardInfo returned invalid account identifiers")
        out_id = card.get("outid", card.get("OUTID"))
        return TsmCardSync(asn, customer_code, snr, str(out_id) if out_id is not None else None)

    def fetch_key(self, snr: bytes) -> TsmKeyMaterial:
        """Exchange a four-byte card serial for native key material, in memory."""

        if not isinstance(snr, bytes) or len(snr) != 4:
            raise ValueError("snr must be exactly four bytes")
        body = dict(self._common)
        body.update(command="getNewCapecKey", cardsnr=snr.hex().upper())
        obj = _response_object(self._post(body))
        try:
            d_key = bytes.fromhex(obj["d"])
            e_key = bytes.fromhex(obj["e"])
        except (KeyError, TypeError, ValueError):
            raise TsmError("getNewCapecKey returned invalid key encoding") from None
        if len(d_key) != 16 or len(e_key) != 16:
            raise TsmError("getNewCapecKey returned keys with the wrong length")
        t2, t3 = obj.get("t2"), obj.get("t3")
        if isinstance(t2, bool) or not isinstance(t2, int):
            raise TsmError("getNewCapecKey returned an invalid t2")
        if isinstance(t3, bool) or not isinstance(t3, (int, float)) or not math.isfinite(t3) or t3 <= 0:
            raise TsmError("getNewCapecKey returned an invalid t3 window")
        server_time, version = obj.get("time"), obj.get("version")
        if not isinstance(server_time, str) or not isinstance(version, str):
            raise TsmError("getNewCapecKey returned invalid metadata")
        try:
            parse_server_time_ms(server_time)
        except ValueError:
            raise TsmError("getNewCapecKey returned an invalid server time") from None
        return TsmKeyMaterial(d_key, e_key, float(t3), t2, server_time, version)

    def provision(self) -> TsmProvision:
        snr = self.fetch_fingerprint()
        return TsmProvision(self.fetch_key(snr), snr)


def _load_private_profile(path: Path) -> TsmProfile:
    obj = json.loads(path.read_text(encoding="utf-8"))
    allowed = {"session_id", "asn", "customer_id", "imei", "msisdn", "customer_code", "app_version", "mobile_model", "os_name", "partner", "iccid"}
    if not isinstance(obj, dict) or set(obj) - allowed:
        raise ValueError("private TSM profile has an unexpected schema")
    return TsmProfile(**obj)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--profile", required=True, type=Path,
                        help="path to a private JSON profile (never place it in the repository)")
    parser.add_argument("--now-ms", type=int, default=None, help="override local clock for a local computation check")
    parser.add_argument("--sync-card", action="store_true",
                        help="request updateVCardInfo first, then refresh keys using its returned card serial")
    args = parser.parse_args()
    try:
        profile = _load_private_profile(args.profile)
        client = TsmProvisionClient(profile)
        started_ms = time.time_ns() // 1_000_000
        if args.sync_card:
            synced = client.sync_card()
            provision = TsmProvision(client.fetch_key(synced.snr), synced.snr)
            print("card_sync=accepted")
        else:
            provision = client.provision()
        finished_ms = time.time_ns() // 1_000_000
        if args.now_ms is not None:
            now_ms = args.now_ms
        else:
            # Use the timestamp returned with fresh key material to correct a
            # drifted local clock.  This is an estimate; --now-ms is available
            # when auditing against a known official output interval.
            offset_ms = estimate_clock_offset_ms(provision.material, finished_ms, finished_ms - started_ms)
            now_ms = finished_ms + offset_ms
        result = generate_totp(
            d_key=provision.material.d_key,
            e_key=provision.material.e_key,
            snr=provision.snr,
            timestamp_ms=now_ms,
            diff=provision.material.t3_minutes,
        )
        print(f"c_token={result.c_token} c_qr={result.c_qr} window={result.period_seconds}s")
        return 0
    except (OSError, ValueError, TsmError) as exc:
        print(f"error: {type(exc).__name__}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
