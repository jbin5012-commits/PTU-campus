"""真实发送一条今日校园短信验证码（测试者自己的号码）。

用法：
  python -X utf8 tools/reverse/cpdaily_sms_probe.py --phone 138xxxxxxxx

只发送一次；不登录、不保存任何返回。用于验证 App 内「获取验证码」按钮所用的接口与参数。
"""
import argparse
import base64
import json
import sys

import requests
from Crypto.Cipher import DES

UA = (
    "Mozilla/5.0 (Linux; Android 13; PHK110 Build/SKQ1.221012.001; wv) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Version/0.0 Chrome/103.0.5060.129 Mobile Safari/537.36 "
    "cpdaily/9.9.28 wisedu/9.9.24"
)
API = "https://mobile.campushoy.com"
DES_KEY = b"XCE927=="
DES_IV = bytes([1, 2, 3, 4, 5, 6, 7, 8])


def des_b64(text: str) -> str:
    pad = 8 - len(text.encode("utf-8")) % 8
    data = text.encode("utf-8") + bytes([pad] * pad)
    return base64.b64encode(DES.new(DES_KEY, DES.MODE_CBC, DES_IV).encrypt(data)).decode()


def headers(tenant: str) -> dict:
    h = {
        "User-Agent": UA,
        "Content-Type": "application/json; charset=UTF-8",
        "SessionToken": "szFn6zAbjjU=",
        "clientType": "cpdaily_student",
        "deviceType": "1",
    }
    if tenant:
        h["tenantId"] = tenant
    return h


def send(phone: str, tenant: str = "ptu") -> None:
    body = {"mobile": des_b64(phone)}
    r = requests.post(f"{API}/v6/auth/authentication/mobile/messageCode", json=body, headers=headers(tenant), timeout=20)
    print(r.status_code, r.text[:300])


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("--phone", required=True)
    ap.add_argument("--tenant", default="ptu")
    a = ap.parse_args()
    send(a.phone, a.tenant)
    sys.exit(0)
