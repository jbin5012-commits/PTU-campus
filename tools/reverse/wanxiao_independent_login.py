"""Independently login to Wanxiao using its native H5 SMS protocol.

Never prints phone, session id, app key, SMS code, or session token. The session
and decrypted user object are persisted only in a private directory for the
TSM profile mapping. A successful login response is single-use: this program
writes it before displaying a masked summary.
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import uuid
from dataclasses import dataclass
from pathlib import Path

import requests
from Crypto.Cipher import DES3, PKCS1_v1_5
from Crypto.PublicKey import RSA as RSAKey
from Crypto.Util.Padding import pad, unpad

ROOT = Path(os.environ.get("WANXIAO_PRIVATE_DIR", str(Path.home() / ".wanxiao-private"))).expanduser()
ADB = r"C:\Users\just--Bin\AppData\Local\Android\Sdk\platform-tools\adb.exe"
SERIAL = "f5f8399a"
BASE = "https://app.17wanxiao.com/campus/"
EXCHANGE = "cam_iface46/exchangeSecretkey.action"
SMS_SEND = "cam_iface46/gainMatrixCaptcha.action"
SMS_LOGIN = "cam_iface46/registerUsersByTelAndLoginNew.action"
UA = "Dalvik/2.1.0 (Linux; U; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002)"
IV = b"66666666"
STATE = ROOT / "independent_login_device.json"
SESSION_FILE = ROOT / "independent_login_session.private.json"
HTTP = requests.Session()
HTTP.headers.update({"User-Agent": UA})


@dataclass(frozen=True)
class Session:
    session: str
    app_key: str


@dataclass(frozen=True)
class LoginResult:
    token: str
    session: str
    message: str
    user: dict | None = None


def _raise_json(resp: requests.Response) -> dict:
    resp.raise_for_status()
    obj = resp.json()
    if not isinstance(obj, dict):
        raise RuntimeError("response is not an object")
    return obj


def _exchange() -> Session:
    key = RSAKey.generate(1024)
    pub = base64.b64encode(key.publickey().export_key(format="DER")).decode("ascii")
    body = json.dumps({"key": pub}, separators=(",", ":"))
    resp = HTTP.post(BASE + EXCHANGE, data=body.encode(), headers={"Content-Type": "application/json; charset=utf-8"}, timeout=20, verify=False)
    resp.raise_for_status()
    # Exchange returns base64 RSA ciphertext directly (not a JSON envelope).
    encoded = resp.text.strip().strip('"').replace("\r", "").replace("\n", "")
    plain = PKCS1_v1_5.new(key).decrypt(base64.b64decode(encoded), None)
    if plain is None:
        raise RuntimeError("RSA exchange ciphertext did not decrypt")
    inner = json.loads(plain.decode("utf-8"))
    if not inner.get("session") or not inner.get("key"):
        raise RuntimeError("exchange plaintext missing session/key")
    app_key = str(inner["key"])[:24]
    if len(app_key) != 24:
        raise RuntimeError("unexpected app key length")
    return Session(str(inner["session"]), app_key)


def _des3_encrypt(value: bytes, key: str) -> str:
    raw = DES3.new(key.encode("utf-8"), DES3.MODE_CBC, IV).encrypt(pad(value, 8))
    return base64.b64encode(raw).decode("ascii")


def _des3_decrypt(value: str, key: str) -> bytes:
    return unpad(DES3.new(key.encode("utf-8"), DES3.MODE_CBC, IV).decrypt(base64.b64decode(value)), 8)


def _post_signed(action: str, s: Session, data: dict) -> dict:
    # Insertion order follows the shipped Kotlin request implementation.
    wrapped = {"session": s.session, "data": _des3_encrypt(json.dumps(data, separators=(",", ":"), ensure_ascii=False).encode("utf-8"), s.app_key)}
    body = json.dumps(wrapped, separators=(",", ":"), ensure_ascii=False)
    headers = {"Content-Type": "application/json; charset=utf-8", "campusSign": hashlib.sha256(body.encode("utf-8")).hexdigest()}
    resp = HTTP.post(BASE + action, data=body.encode("utf-8"), headers=headers, timeout=25, verify=False)
    return _raise_json(resp)


def _base_fields(device_id: str, method: str) -> dict:
    return {
        "appCode": "M002", "deviceId": device_id, "netWork": "wifi", "qudao": "guanwang",
        "requestMethod": method, "shebeixinghao": "raphael", "systemType": "android",
        "telephoneInfo": "11", "telephoneModel": "Redmi K20 Pro Premium Edition", "wanxiaoVersion": "10558101",
    }


def load_device_id() -> str:
    if STATE.exists():
        value = json.loads(STATE.read_text(encoding="utf-8")).get("deviceId", "")
    else:
        value = ""
    if not re.fullmatch(r"[0-9a-fA-F-]{36}", value):
        value = str(uuid.uuid4())
        fd = os.open(STATE, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
        with os.fdopen(fd, "w", encoding="utf-8") as fh:
            json.dump({"deviceId": value}, fh)
    return value


def send_sms(phone: str, device_id: str) -> dict:
    s = _exchange()
    data = _base_fields(device_id, "cam_iface46/gainMatrixCaptcha.action")
    data.update({"action": "registAndLogin", "mobile": phone, "type": "sms"})
    # Kotlin insertion order starts action/deviceId/mobile/requestMethod/type,
    # and baseLoginFields is not used for this endpoint. Rebuild explicitly.
    data = {"action": "registAndLogin", "deviceId": device_id, "mobile": phone, "requestMethod": "cam_iface46/gainMatrixCaptcha.action", "type": "sms"}
    obj = _post_signed(SMS_SEND, s, data)
    # Keep only non-sensitive diagnostic fields.
    return {k: v for k, v in obj.items() if k in ("result_", "code_", "message_")}


def login_sms(phone: str, code: str, device_id: str) -> tuple[LoginResult, dict]:
    s = _exchange()
    data = _base_fields(device_id, SMS_LOGIN)
    data.update({"mobile": phone, "sms": code, "type": "2"})
    obj = _post_signed(SMS_LOGIN, s, data)
    meta = {k: v for k, v in obj.items() if k in ("result_", "code_")}
    if not obj.get("result_"):
        msg = str(obj.get("message_", ""))
        return LoginResult("", "", msg[:100]), meta
    token = ""
    user = {}
    if isinstance(obj.get("data"), str) and obj["data"]:
        try:
            dec = json.loads(_des3_decrypt(obj["data"], s.app_key).decode("utf-8"))
            user = dec.get("user", {})
            if not isinstance(user, dict):
                user = {}
            token = user.get("token", "")
            # Record only structural metadata from decrypted reply.
            meta["decryptedKeys"] = sorted(dec)
            meta["userKeys"] = sorted(user)
        except Exception as exc:
            meta["decryptError"] = type(exc).__name__
            user = {}
    else:
        meta["decryptError"] = "missing encrypted data"
        user = {}
    return LoginResult(str(token), s.session, str(obj.get("message_", ""))[:100], user), meta


def newest_sms_ids() -> set[int]:
    cmd = """su -c 'content query --uri content://sms/inbox --projection _id --where _id\\>0'"""
    r = subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, timeout=20)
    if r.returncode != 0:
        raise RuntimeError(f"inbox id query failed rc={r.returncode}")
    out = r.stdout.decode("utf-8", "replace")
    return {int(x) for x in re.findall(r"_id=(\d+)", out)}


def match_code(ids_before: set[int], phone_tail: str) -> tuple[int, str] | None:
    # Query only rows newer than the pre-send id snapshot. Content provider output
    # is parsed in memory; only a matching numeric verification code is retained.
    if not ids_before:
        return None
    lower = min(ids_before)
    cmd = f"""su -c 'content query --uri content://sms/inbox --projection _id:address:body --where _id\\>{lower}'"""
    r = subprocess.run([ADB, "-s", SERIAL, "shell", cmd], capture_output=True, timeout=20)
    text = r.stdout.decode("utf-8", "replace")
    for line in text.splitlines():
        m = re.search(r"_id=(\d+)", line)
        if not m or int(m.group(1)) in ids_before:
            continue
        if any(w in line for w in ("wanxiao", "17wan", "完美校园", "验证码")):
            nums = re.findall(r"(?<!\d)(\d{4,8})(?!\d)", line)
            # SMS codes in observed templates are four to eight digits; require a
            # service keyword and choose the first numeric token that is not date metadata.
            if nums:
                return int(m.group(1)), nums[0]
    return None


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--send", action="store_true")
    ap.add_argument("--send-only", action="store_true")
    ap.add_argument("--phone", default="", help="MSISDN used by the native login request")
    ap.add_argument("--login-code", default="")
    ap.add_argument("--phone-file", type=Path, default=None, help="optional captured H5 request for private migration")
    args = ap.parse_args()
    requests.packages.urllib3.disable_warnings()
    ROOT.mkdir(parents=True, exist_ok=True)
    if args.phone:
        phone = args.phone.strip()
    elif args.phone_file:
        line = args.phone_file.read_text(encoding="utf-8", errors="replace").splitlines()[5]
        phone = json.loads(line[line.find("{"):])["msisdn"]
    else:
        ap.error("provide --phone or --phone-file")
        return 2
    if not re.fullmatch(r"\+?\d{6,16}", phone):
        ap.error("invalid phone number")
        return 2
    dev = load_device_id()
    if args.login_code:
        # Manual-code path: a successful login response is single-use. Persist the
        # complete decrypted user object immediately, mode 0600, before printing.
        try:
            lr, meta = login_sms(phone, args.login_code.strip(), dev)
        except requests.RequestException as exc:
            print(json.dumps({"stage": "login", "networkError": type(exc).__name__}))
            return 5
        except Exception as exc:
            print(json.dumps({"stage": "login", "error": type(exc).__name__, "detail": str(exc)[:180]}))
            return 6
        complete = bool(lr.session and lr.token and lr.user)
        result = {"stage": "login", "ok": complete, "message": lr.message, "meta": meta}
        if complete:
            saved = {"session": lr.session, "deviceId": dev, "phone": phone, "origin": "independent_sms_login", "user": lr.user}
            fd = os.open(SESSION_FILE, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "w", encoding="utf-8") as fh:
                json.dump(saved, fh, ensure_ascii=False)
            result["sessionFingerprint"] = hashlib.sha256(lr.session.encode()).hexdigest()[:12]
        print(json.dumps(result, ensure_ascii=False))
        return 0 if complete else 7
    if args.send or args.send_only:
        before = newest_sms_ids()
        t0 = time.time()
        try:
            result = send_sms(phone, dev)
            print(json.dumps({"stage": "send", "phone": phone[:3] + "****" + phone[-2:], "devicePrefix": dev[:4], "result": result}, ensure_ascii=False))
        except requests.RequestException as exc:
            print(json.dumps({"stage": "send", "networkError": type(exc).__name__, "http": type(getattr(exc, "response", None)).__name__}))
            return 2
        except Exception as exc:
            print(json.dumps({"stage": "send", "error": type(exc).__name__, "detail": str(exc)[:180]}))
            return 3
        if args.send_only:
            return 0
        deadline = time.time() + 55
        found = None
        while time.time() < deadline:
            found = match_code(before, phone[-4:])
            if found:
                break
            time.sleep(2)
        print(json.dumps({"stage": "sms", "received": bool(found), "waited": round(time.time() - t0, 1)}))
        if not found:
            return 4
        sms_id, code = found
        try:
            lr, meta = login_sms(phone, code, dev)
        except requests.RequestException as exc:
            print(json.dumps({"stage": "login", "networkError": type(exc).__name__}))
            return 5
        except Exception as exc:
            print(json.dumps({"stage": "login", "error": type(exc).__name__, "detail": str(exc)[:180]}))
            return 6
        result = {"stage": "login", "ok": bool(lr.session), "message": lr.message, "meta": meta}
        if lr.session and lr.token and lr.user:
            saved = {"session": lr.session, "deviceId": dev, "phone": phone, "origin": "independent_sms_login_probe", "user": lr.user}
            fd = os.open(SESSION_FILE, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
            with os.fdopen(fd, "w", encoding="utf-8") as fh:
                json.dump(saved, fh)
            result["sessionFingerprint"] = hashlib.sha256(lr.session.encode()).hexdigest()[:12]
        print(json.dumps(result, ensure_ascii=False))
        return 0 if lr.session else 7
    print(json.dumps({"stage": "config", "phoneMasked": phone[:3] + "****" + phone[-2:], "deviceReady": bool(dev), "inboxRows": len(newest_sms_ids())}))
    return 0


if __name__ == "__main__":
    sys.exit(main())
