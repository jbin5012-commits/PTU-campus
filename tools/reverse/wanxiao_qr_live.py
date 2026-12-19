#!/usr/bin/env python3
"""Read current key material on an authorized Android device and generate locally.

This is the optional live bridge, not a standalone login client. It briefly
attaches Frida to a freshly launched, already signed-in official app and reads
the material already returned by its public cache and card-serial providers,
then kills only the Frida CLI process. The default mode calls those providers
directly; the ui mode observes a card-page refresh instead. Material stays in
process memory and is never written to disk or printed; only locally generated
code values are printed. The reconstructed computation itself is in
wanxiao_qr_native.py and does not need Frida, a phone, or a network.
"""
from __future__ import annotations

import argparse
import math
import os
import pathlib
import queue
import shutil
import subprocess
import sys
import threading
import time
from typing import Any

ROOT = pathlib.Path(__file__).resolve().parent
MATERIAL_TAG = "[WX_MATERIAL] "
SNR_TAG = "[WX_SNR] "
READY_TAG = "[WX_QR_MATERIAL_READY]"


def default_adb() -> str:
    found = shutil.which("adb")
    if found:
        return found
    for env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        base = os.environ.get(env)
        if base:
            candidate = pathlib.Path(base) / "platform-tools" / ("adb.exe" if os.name == "nt" else "adb")
            if candidate.is_file():
                return str(candidate)
    return r"C:\Users\just--Bin\AppData\Local\Android\Sdk\platform-tools\adb.exe"


def default_frida() -> str:
    found = shutil.which("frida")
    if found:
        return found
    candidate = pathlib.Path(sys.executable).resolve().parent / "Scripts" / ("frida.exe" if os.name == "nt" else "frida")
    if candidate.is_file():
        return str(candidate)
    return r"C:\Users\just--Bin\AppData\Roaming\Python\Python315\Scripts\frida.exe"


def run_adb(adb: str, device: str, *remote: str, timeout: int = 15) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [adb, "-s", device, *remote], capture_output=True, text=True,
        encoding="utf-8", errors="replace", timeout=timeout,
    )


def select_main_pid(rows: list[tuple[int, int]]) -> int | None:
    """Choose an app root, not a same-name helper that may have a lower PID."""
    if not rows:
        return None
    all_pids = {pid for pid, _ in rows}
    roots = [pid for pid, parent in rows if parent not in all_pids]
    return min(roots or all_pids)


def main_pid(adb: str, device: str, package: str) -> int | None:
    result = run_adb(
        adb, device, "shell",
        "su -c 'ps -A -o PID,PPID,NAME | grep -E \"" + package + "$\"'",
    )
    rows = []
    for line in result.stdout.splitlines():
        fields = line.split()
        if (len(fields) == 3 and fields[2] == package
                and fields[0].isdigit() and fields[1].isdigit()):
            rows.append((int(fields[0]), int(fields[1])))
    return select_main_pid(rows)


def parse_material(line: str) -> tuple[int, dict] | None:
    if not line.startswith(MATERIAL_TAG):
        return None
    try:
        fields = dict(token.split("=", 1) for token in line[len(MATERIAL_TAG):].split())
        at = int(fields["at"])
        value = {
            "d": fields["d"],
            "e": fields["e"],
            "t3": float(fields["t3"]),
            "timeDiff": int(float(fields["timeDiff"])),
            "expired": fields["expired"].lower() == "true",
        }
        if not all(key in fields for key in ("at", "d", "e", "t3", "timeDiff", "expired")):
            return None
        return at, value
    except (ValueError, TypeError, KeyError):
        return None


def parse_snr(line: str) -> tuple[int, str] | None:
    if not line.startswith(SNR_TAG):
        return None
    try:
        at_part, value = line[len(SNR_TAG):].split(" ", 1)
        if not at_part.startswith("at="):
            return None
        return int(at_part[3:]), value.strip()
    except (ValueError, TypeError):
        return None


def emit(result, label: str = "") -> None:
    suffix = f" {label}" if label else ""
    print(f"c_token={result.c_token} c_qr={result.c_qr}{suffix}", flush=True)


def deliver_android(
    adb: str, device: str, target_package: str, material: dict[str, Any], snr: str, diff: float,
) -> bool:
    """Hand the validated material to the in-process receiver over an explicit signed permission.

    The command arguments contain material, so they are never echoed here. The receiver
    keeps it only in RAM and this script drops its references when it exits.
    """
    values = (
        ("d", str(material["d"]).strip()),
        ("e", str(material["e"]).strip()),
        ("snr", str(snr).strip()),
        ("diff", repr(float(diff))),
        ("timeDiff", str(int(material["timeDiff"]))),
        ("expired", "false"),
    )
    remote = [
        "su", "0", "am", "broadcast",
        "-a", "com.ptu.campus.action.WANXIAO_MATERIAL",
        "-n", target_package + "/.wanxiao.qr.WanxiaoMaterialReceiver",
        "-f", "0x00000020",
    ]
    for key, value in values:
        remote.extend(("--es", key, value))
    try:
        sent = run_adb(adb, device, "shell", *remote, timeout=20)
    except (OSError, subprocess.SubprocessError):
        return False
    # am prints the result, not the extras. Do not relay even that output: old
    # Android releases have been known to include Intent extras in diagnostics.
    return sent.returncode == 0 and "Broadcast completed" in sent.stdout


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--device", default=os.environ.get("ANDROID_SERIAL", "f5f8399a"))
    parser.add_argument("--package", default="com.newcapec.mobile.ncp")
    parser.add_argument("--adb", default=default_adb())
    parser.add_argument("--frida", default=default_frida())
    parser.add_argument("--capture-timeout", type=float, default=25.0, help="seconds to wait for material")
    parser.add_argument(
        "--capture-mode", choices=("direct", "ui"), default="direct",
        help="direct reads the signed-in app's public material cache; ui waits for a card-page refresh",
    )
    parser.add_argument("--seconds", type=float, default=0.0, help="keep printing refreshed codes for this long; 0 prints once")
    parser.add_argument("--interval", type=float, default=1.0, help="refresh interval in seconds (minimum 0.2)")
    parser.add_argument(
        "--deliver", choices=("none", "android"), default="none",
        help="also deliver this validated batch once to the self-developed Android app's memory-only receiver",
    )
    parser.add_argument("--deliver-package", default="com.ptu.campus", help="receiver package for --deliver android")
    return parser


def main() -> int:
    args = build_parser().parse_args()
    sys.path.insert(0, str(ROOT))
    from wanxiao_qr_native import generate_totp

    for binary, name in ((args.adb, "adb"), (args.frida, "frida")):
        if not pathlib.Path(binary).is_file():
            raise SystemExit(f"error: {name} executable not found: {binary}")
    if args.capture_timeout <= 0 or args.interval < 0.2:
        raise SystemExit("error: capture-timeout must be positive and interval at least 0.2")

    # A fresh official process is required: this Frida/Android version cannot
    # reliably attach twice to the same process. This restarts only the official
    # app; its existing login is retained by the app itself.
    stopped = run_adb(args.adb, args.device, "shell", 'su -c "am force-stop ' + args.package + '"')
    if stopped.returncode != 0:
        raise SystemExit("error: could not stop official app over adb/root: " + stopped.stderr.strip())
    run_adb(args.adb, args.device, "shell", "input", "keyevent", "KEYCODE_WAKEUP")
    run_adb(args.adb, args.device, "shell", "wm", "dismiss-keyguard")
    launched = run_adb(
        args.adb, args.device, "shell", "monkey", "-p", args.package,
        "-c", "android.intent.category.LAUNCHER", "1",
    )
    if launched.returncode != 0:
        raise SystemExit("error: could not launch official app")
    time.sleep(8.0)
    pid = main_pid(args.adb, args.device, args.package)
    if pid is None:
        raise SystemExit("error: official app main process not found")

    flags = subprocess.CREATE_NO_WINDOW if os.name == "nt" else 0
    hook_file = "hook_wanxiao_direct.js" if args.capture_mode == "direct" else "hook_wanxiao_material.js"
    process = subprocess.Popen(
        [args.frida, "-D", args.device, "-p", str(pid), "-q", "-t", "2", "-l", str(ROOT / hook_file)],
        stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8",
        errors="replace", creationflags=flags,
    )
    lines: queue.Queue[str | None] = queue.Queue()

    def reader() -> None:
        try:
            assert process.stdout is not None
            for raw in iter(process.stdout.readline, ""):
                lines.put(raw.rstrip("\r\n"))
        finally:
            lines.put(None)

    threading.Thread(target=reader, daemon=True).start()
    material: dict | None = None
    snr: str | None = None
    anchor_device_ms: int | None = None
    triggered = False
    diagnostics: list[str] = []
    seen = {"ready": 0, "material": 0, "snr": 0}
    deadline = time.monotonic() + args.capture_timeout
    try:
        while material is None or snr is None:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise SystemExit("error: material not observed; ensure the official app is signed in and the screen can unlock")
            try:
                line = lines.get(timeout=min(0.25, remaining))
            except queue.Empty:
                if process.poll() is not None:
                    raise SystemExit("error: Frida exited before key material was observed")
                continue
            if line is None:
                detail = " | ".join(diagnostics[-3:])
                raise SystemExit(
                    f"error: Frida output ended before key material was observed (events={seen}, exit={process.poll()})"
                    + (f": {detail}" if detail else "")
                )
            if line and not line.startswith(("[WX_MATERIAL] ", "[WX_SNR] ", READY_TAG)):
                # Preserve only short, non-material diagnostics if the bridge fails.
                diagnostics.append(line[:300])
            if args.capture_mode == "ui" and READY_TAG in line and not triggered:
                triggered = True
                seen["ready"] += 1
                time.sleep(0.4)
                # Opening the virtual-card page makes the official app refresh
                # its own providers. No input or account data is typed.
                run_adb(
                    args.adb, args.device, "shell", "am", "start", "-W", "-a",
                    "android.intent.action.VIEW", "-d",
                    "wanxiao://17wanxiao.com?page=virtualEcard", "-p", args.package,
                    timeout=20,
                )
            parsed = parse_material(line)
            if parsed is not None:
                material_at, material = parsed
                anchor_device_ms = material_at
                seen["material"] += 1
            parsed_snr = parse_snr(line)
            if parsed_snr is not None:
                snr_at, snr = parsed_snr
                anchor_device_ms = snr_at
                seen["snr"] += 1
            if material is not None and snr is not None:
                anchor_monotonic = time.monotonic()

        # Validate directly from the observed cache bean. Keys never leave memory.
        d_key = bytes.fromhex(str(material["d"]))
        e_key = bytes.fromhex(str(material["e"]))
        serial = bytes.fromhex(snr)
        diff = float(material["t3"])
        time_diff_ms = int(material["timeDiff"])
        if len(d_key) != 16 or len(e_key) != 16 or len(serial) < 4:
            raise SystemExit("error: app returned unexpected material shape; nothing generated")
        if not math.isfinite(diff) or diff <= 0:
            raise SystemExit("error: app returned invalid window parameter; nothing generated")
        if material.get("expired") is True:
                raise SystemExit("error: cached key is marked expired; open the official card page to refresh it, then retry")
        assert anchor_device_ms is not None

        def current() -> int:
            elapsed_ms = int((time.monotonic() - anchor_monotonic) * 1000)
            return anchor_device_ms + elapsed_ms + time_diff_ms

        result = generate_totp(
            d_key=d_key, e_key=e_key, snr=serial, timestamp_ms=current(), diff=diff,
        )
        label = f"window={result.period_seconds}s"
        if args.deliver == "android":
            if not args.deliver_package.count(".") >= 1:
                raise SystemExit("error: invalid --deliver-package")
            if not deliver_android(args.adb, args.device, args.deliver_package, material, snr, diff):
                raise SystemExit(
                    "error: Android delivery was not acknowledged; ensure the self-developed app is installed "
                    "and the bridge can run am broadcast as root"
                )
            label += " delivered=android"
        emit(result, label)
        end = time.monotonic() + max(args.seconds, 0.0)
        while time.monotonic() < end:
            time.sleep(min(args.interval, max(0.01, end - time.monotonic())))
            try:
                result = generate_totp(
                    d_key=d_key, e_key=e_key, snr=serial, timestamp_ms=current(), diff=diff,
                )
            except ValueError:
                continue
            emit(result)
        return 0
    finally:
        process.kill()
        try:
            process.wait(timeout=3)
        except Exception:
            pass


if __name__ == "__main__":
    raise SystemExit(main())
