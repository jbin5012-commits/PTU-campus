"""Independently renew Wanxiao TSM key material and hand it to the local app.

This path does not attach to, read from, or require the official Android app.
It uses the session produced by ``wanxiao_independent_login.py``:

  GetFingerInfo -> updateVCardInfo (sync/bind) -> getNewCapecKey

The resulting secrets stay in memory and in the private directory. They are
never included in stdout. ``--deliver`` sends them over ADB to the
memory-only receiver in the self-developed app.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import statistics
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Mapping

from wanxiao_qr_live import default_adb, deliver_android
from wanxiao_qr_native import generate_totp
from wanxiao_tsm_provision import (
    TsmCardSync,
    TsmError,
    TsmKeyMaterial,
    TsmProfile,
    TsmProvisionClient,
    TsmRemoteError,
    estimate_clock_offset_ms,
)

DEFAULT_PRIVATE_DIR = Path(
    os.environ.get("WANXIAO_PRIVATE_DIR", str(Path.home() / ".wanxiao-private"))
).expanduser()
SESSION_NAME = "independent_login_session.private.json"
PROFILE_NAME = "independent_tsm_profile.private.json"
MATERIAL_NAME = "independent_provision.private.json"
DEFAULT_PACKAGE = "com.ptu.campus"
DEFAULT_DEVICE = os.environ.get("ANDROID_SERIAL", "f5f8399a")
_DECIMAL_MS = re.compile(r"\d{12,}")
ClockMs = Callable[[], int]
PhoneClockReader = Callable[[], int]


def desktop_clock_ms() -> int:
    return time.time_ns() // 1_000_000


def read_phone_clock_ms(adb: str = default_adb(), device: str = DEFAULT_DEVICE) -> int:
    """Read Android's wall clock in milliseconds; stdout is parsed, never echoed."""

    try:
        result = subprocess.run(
            [adb, "-s", device, "shell", "date", "+%s%3N"],
            capture_output=True, timeout=15, check=False,
        )
    except (OSError, subprocess.SubprocessError) as exc:
        raise RuntimeError(f"cannot read phone clock: {type(exc).__name__}") from None
    if result.returncode != 0:
        raise RuntimeError(f"cannot read phone clock: adb returned {result.returncode}")
    try:
        raw = result.stdout.decode("ascii", "strict").strip()
    except UnicodeDecodeError:
        raise RuntimeError("cannot read phone clock: non-ASCII adb output") from None
    if not _DECIMAL_MS.fullmatch(raw):
        raise RuntimeError("cannot read phone clock: unexpected timestamp format")
    return int(raw)


def measure_phone_minus_desktop_ms(
    read_phone_ms: PhoneClockReader,
    desktop_ms: ClockMs = desktop_clock_ms,
    samples: int = 5,
) -> int:
    """Estimate phone wall clock minus desktop wall clock at the midpoint of ADB RTT.

    The ADB process launch dominates the uncertainty. Taking the median across
    several reads rejects an individual scheduling outlier.
    """

    if isinstance(samples, bool) or not isinstance(samples, int) or samples < 1 or samples > 21:
        raise ValueError("clock samples must be an integer from 1 through 21")
    offsets: list[int] = []
    for _ in range(samples):
        before = desktop_ms()
        phone = read_phone_ms()
        after = desktop_ms()
        if any(isinstance(v, bool) or not isinstance(v, int) or v < 0 for v in (before, phone, after)):
            raise ValueError("clock readings must be non-negative integers")
        if after < before:
            raise ValueError("desktop clock moved backwards during a phone sample")
        offsets.append(phone - (before + after) // 2)
    return int(round(statistics.median(offsets)))


def estimate_phone_time_diff_ms(
    material: TsmKeyMaterial,
    desktop_receive_ms: int,
    roundtrip_ms: int,
    phone_minus_desktop_ms: int,
) -> int:
    """Estimate server-minus-phone offset for the app's ``now + timeDiff`` rule.

    ``desktop_receive_ms`` is when the desktop finished receiving the TSM key
    response and ``roundtrip_ms`` is that request's measured RTT. The phone
    reading is translated to the same desktop instant using the separately
    measured clock difference. Half the RTT compensates for the response leg.
    """

    for name, value in (
        ("desktop_receive_ms", desktop_receive_ms),
        ("roundtrip_ms", roundtrip_ms),
        ("phone_minus_desktop_ms", phone_minus_desktop_ms),
    ):
        if isinstance(value, bool) or not isinstance(value, int):
            raise ValueError(f"{name} must be an integer")
    if roundtrip_ms < 0 or desktop_receive_ms + phone_minus_desktop_ms <= 0:
        raise ValueError("invalid receive time or round-trip duration")
    # Reparameterising the existing estimator keeps its precise rounding rule.
    return estimate_clock_offset_ms(
        material, desktop_receive_ms + phone_minus_desktop_ms, roundtrip_ms
    )


def _private_json(path: Path) -> dict:
    obj = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(obj, dict):
        raise ValueError(f"private file is not an object: {path.name}")
    return obj


def load_matching_profile(private_dir: Path) -> tuple[dict, TsmProfile, str]:
    """Load the fresh independent session and its TSM device profile.

    Refuses to combine a newly renewed login session with a profile copied
    from a previous account/session. The raw session is returned only for a
    short integrity fingerprint; it is not used to call the TSM service.
    """

    session = _private_json(private_dir / SESSION_NAME)
    raw_session = session.get("session")
    if not isinstance(raw_session, str) or not raw_session.strip() or not session.get("user"):
        raise ValueError("independent login session is incomplete; renew it first")
    raw_profile = _private_json(private_dir / PROFILE_NAME)
    allowed = {
        "session_id", "asn", "customer_id", "imei", "msisdn", "customer_code",
        "app_version", "mobile_model", "os_name", "partner", "iccid",
    }
    if set(raw_profile) - allowed:
        raise ValueError("TSM profile has an unexpected schema")
    if raw_profile.get("session_id") != raw_session:
        raise ValueError("TSM profile is not bound to the current independent login session")
    profile = TsmProfile(**raw_profile)
    profile.validate()
    return raw_profile, profile, raw_session


def fresh_provision(
    client: TsmProvisionClient,
    desktop_ms: ClockMs | None = None,
) -> tuple[TsmKeyMaterial, TsmCardSync, int, int]:
    """Read fingerprint, synchronize the card, then fetch material.

    Returns material, sync metadata, desktop receive time and key RTT. All
    network responses are kept in memory; exceptions are sanitized upstream.
    """

    if desktop_ms is None:
        desktop_ms = desktop_clock_ms
    client.fetch_fingerprint()
    synced = client.sync_card()
    started = desktop_ms()
    material = client.fetch_key(synced.snr)
    received = desktop_ms()
    if any(isinstance(v, bool) or not isinstance(v, int) for v in (started, received)) or received < started:
        raise ValueError("desktop clock produced an invalid measurement interval")
    return material, synced, received, received - started


def build_private_record(
    material: TsmKeyMaterial,
    synced: TsmCardSync,
    *,
    desktop_receive_ms: int,
    roundtrip_ms: int,
    phone_minus_desktop_ms: int,
    desktop_offset_ms: int,
    time_diff_ms: int,
    session: str,
) -> dict:
    """Create the private on-disk record; never print or log this dict."""

    if desktop_offset_ms != time_diff_ms + phone_minus_desktop_ms:
        # desktop offset = server - desktop; phone offset = server - phone.
        raise ValueError("desktop/phone clock offset relation is inconsistent")
    return {
        "schema": "wanxiao-independent-provision/v1",
        "origin": "independent_tsm_no_official_app",
        "saved_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "d_key": material.d_key.hex().upper(),
        "e_key": material.e_key.hex().upper(),
        "snr": synced.snr.hex().upper(),
        "t3_minutes": material.t3_minutes,
        "t2": material.t2,
        "version": material.version,
        "server_time": material.server_time,
        "received_local_ms": desktop_receive_ms,
        "roundtrip_ms": roundtrip_ms,
        "phone_minus_desktop_ms": phone_minus_desktop_ms,
        "desktop_offset_ms": desktop_offset_ms,
        "estimate_clock_offset_ms": time_diff_ms,
        "time_diff_ms": time_diff_ms,
        "session_fingerprint": hashlib.sha256(session.encode("utf-8")).hexdigest()[:16],
    }


def save_private_record(path: Path, record: Mapping[str, object]) -> None:
    """Atomically replace the private record; no secrets go to stdout."""

    path.parent.mkdir(parents=True, exist_ok=True)
    temp = path.with_name(path.name + ".tmp")
    fd = os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as stream:
            fd = -1
            json.dump(record, stream, ensure_ascii=False, indent=2)
        os.replace(temp, path)
    finally:
        if fd >= 0:
            os.close(fd)
        if temp.exists():
            temp.unlink()


def delivery_payload(material: TsmKeyMaterial, time_diff_ms: int) -> dict:
    """Adapt validated TSM material to the existing receiver's field names."""

    return {
        "d": material.d_key.hex().upper(),
        "e": material.e_key.hex().upper(),
        "timeDiff": int(time_diff_ms),
    }


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--private-dir", type=Path, default=DEFAULT_PRIVATE_DIR)
    parser.add_argument("--device", default=DEFAULT_DEVICE)
    parser.add_argument("--adb", default=default_adb())
    parser.add_argument("--package", default=DEFAULT_PACKAGE,
                        help="self-developed app package with the memory-only material receiver")
    parser.add_argument("--timeout", type=float, default=20.0)
    parser.add_argument("--clock-samples", type=int, default=5)
    parser.add_argument("--deliver", action="store_true",
                        help="also deliver to the self-developed app over ADB; secrets are not echoed")
    return parser


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    try:
        _, profile, session = load_matching_profile(args.private_dir)
        if not args.timeout > 0:
            raise ValueError("timeout must be positive")
        if not 1 <= args.clock_samples <= 21:
            raise ValueError("clock samples must be between 1 and 21")
    except (OSError, ValueError, TypeError) as exc:
        print(f"配置错误：{exc}", file=sys.stderr)
        return 2

    client = TsmProvisionClient(profile, timeout=args.timeout)
    print("[1/5] 读取当前独立账号的 TSM 卡指纹…", flush=True)
    try:
        material, synced, received, rtt = fresh_provision(client)
        desktop_offset = estimate_clock_offset_ms(material, received, rtt)
        print("[2/5] TSM 虚拟卡同步、新密钥下发均已接受。", flush=True)
        print("[3/5] 对照手机时钟校准 timeDiff…", flush=True)
        delta = measure_phone_minus_desktop_ms(
            lambda: read_phone_clock_ms(args.adb, args.device), desktop_clock_ms, args.clock_samples
        )
        time_diff = estimate_phone_time_diff_ms(material, received, rtt, delta)
        record = build_private_record(
            material, synced,
            desktop_receive_ms=received, roundtrip_ms=rtt,
            phone_minus_desktop_ms=delta, desktop_offset_ms=desktop_offset,
            time_diff_ms=time_diff, session=session,
        )
        save_private_record(args.private_dir / MATERIAL_NAME, record)
        print("[4/5] 新材料已写入私有目录（不回显密钥）。", flush=True)
    except TsmRemoteError as exc:
        print(f"TSM 拒绝请求：{exc.code} {exc.remote_message}。请先刷新独立登录会话或确认卡片已同步。", file=sys.stderr)
        return 3
    except TsmError as exc:
        print(f"TSM 请求失败：{exc}", file=sys.stderr)
        return 4
    except (OSError, RuntimeError, ValueError, subprocess.SubprocessError) as exc:
        print(f"校准或保存失败：{exc}", file=sys.stderr)
        return 5

    delivered = False
    if args.deliver:
        payload = delivery_payload(material, time_diff)
        delivered = deliver_android(
            args.adb, args.device, args.package, payload, synced.snr.hex().upper(), material.t3_minutes
        )
        if not delivered:
            print("投递自研 App 失败：请检查设备、ADB 与自研 App 是否已安装。", file=sys.stderr)
            return 6

    # This check uses the desktop's independent computation at the estimated
    # server instant, not the Android display or the official app.
    proof = generate_totp(
        d_key=material.d_key, e_key=material.e_key, snr=synced.snr,
        timestamp_ms=desktop_clock_ms() + desktop_offset, diff=material.t3_minutes,
    )
    proof_fingerprint = hashlib.sha256(proof.c_token.encode("ascii")).hexdigest()[:12]
    print(
        f"[5/5] 完成：纯本机计算 {proof.total_seconds}/{proof.period_seconds}s，"
        f"码值指纹 {proof_fingerprint}；timeDiff={time_diff}ms，"
        f"TSM RTT={rtt}ms，手机-桌面={delta}ms。"
    )
    if delivered:
        print(f"已投递到自研 App（{args.package}）的仅内存 receiver；未修改或读取官方 App。")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
