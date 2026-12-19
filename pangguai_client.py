#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""胖乖生活 1.153.0(405) 原生接口客户端 / 签名复现。

仅使用 Python 标准库。算法来自 classes3.dex:
  com.qiekj.user.http.HeadInterceptor
  com.qiekj.user.http.ApiService

用法示例:
  python pangguai_client.py scan --key NQT --value <扫码得到的NQT>
  python pangguai_client.py goods-details --goodsId <id>
  python pangguai_client.py raw --path /goods/normal/details --data goodsId=<id>

手机号 + 短信验证码登录 (复刻 LoginViewModel / PhoneLoginActivity):
  python pangguai_client.py login-need-captcha --phone <手机号>
  python pangguai_client.py login-check-captcha --phone <手机号> --captcha-verify-param <阿里云验证码票据>
  python pangguai_client.py login-send-code --phone <手机号>
  python pangguai_client.py login-verify --phone <手机号> --code <短信验证码> --save-config
  python pangguai_client.py login --phone <手机号> --save-config   # 向导模式, 逐项提示
  (login-check-captcha 仅在 needCaptcha=true 时需要; 票据来自阿里云验证码 2.0, SceneId=1vll7svy)

凭据从以下位置读取(优先级从高到低): 命令行 > 环境变量 > 同目录 pangguai_config.json
  token      = PANGGUAI_TOKEN   (App 登录后的 token; 匿名请求可留空)
  device_id  = PANGGUAI_DEVICE_ID (OAID)
  brand      = PANGGUAI_BRAND   (默认 OnePlus)
  android    = PANGGUAI_ANDROID (默认 17)

`login-verify --save-config` / `login --save-config` 成功后会把 token 写入同目录
pangguai_config.json, 之后的命令无需再手动传 --token。
"""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any

BASE_URL = "https://userapi.qiekj.com"
APP_VERSION = "1.153.0"
APP_BUILD = "405"
ANDROID_DEFAULT = "17"
# HeadInterceptor.java:24-25
APP_SECRET = base64.b64decode("bkZVOXBiRzhZUW9BZTFrRmgrRTdleXJkbFNMZ2x3RUplQTB3d0hCMWo1bz0=").decode("utf-8")
LOCATION_SECRET = "nFU9pbG8YQoAe1kFh+E7eyrdlSLglwEJeA0wwHB1j5o="
FORM_CT = "application/x-www-form-urlencoded;charset=UTF-8"
RISK_PATHS = {"/goods/shower/unlock", "/goods/water/unlock", "/trade/create"}
# SmsScene.getBusinessType(): LOGIN/BIND -> ACCOUNT_AUTHORIZATION, CHANGE_PHONE -> DEFAULT_MEMBER_SMS
SMS_SCENES = {"login": "ACCOUNT_AUTHORIZATION", "bind": "ACCOUNT_AUTHORIZATION"}
PHONE_RE = re.compile(r"^1[3-9]\d{9}$")


def sha256_hex(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def normalize_phone(phone: str) -> str:
    """去掉空格/连字符/中国区号并校验 11 位大陆手机号。"""
    p = re.sub(r"[\s\-]", "", str(phone))
    if p.startswith("+86"):
        p = p[3:]
    elif p.startswith("86") and len(p) == 13:
        p = p[2:]
    if not PHONE_RE.match(p):
        raise SystemExit(f"手机号格式不正确(需要 11 位大陆手机号): {phone!r}")
    return p


def is_ok(resp: Any) -> bool:
    return isinstance(resp, dict) and resp.get("code") == 0


def save_token(token: str) -> Path:
    """把登录 token 写入同目录 pangguai_config.json, 保留其它已有配置项。"""
    p = Path(__file__).with_name("pangguai_config.json")
    cfg: dict[str, Any] = {}
    if p.is_file():
        try:
            loaded = json.loads(p.read_text(encoding="utf-8"))
        except Exception as exc:
            raise SystemExit(f"无法解析 {p}: {exc}")
        if not isinstance(loaded, dict):
            raise SystemExit(f"{p} 内容不是 JSON 对象, 未写入 token")
        cfg = loaded
    cfg["token"] = token
    p.write_text(json.dumps(cfg, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return p


def load_defaults() -> dict[str, Any]:
    cfg: dict[str, Any] = {}
    p = Path(__file__).with_name("pangguai_config.json")
    if p.is_file():
        try:
            cfg.update(json.loads(p.read_text(encoding="utf-8")))
        except Exception as exc:  # 配置损坏时明确报错, 不静默忽略
            raise SystemExit(f"无法解析 {p}: {exc}")
    env = {
        "token": "PANGGUAI_TOKEN",
        "device_id": "PANGGUAI_DEVICE_ID",
        "brand": "PANGGUAI_BRAND",
        "android": "PANGGUAI_ANDROID",
    }
    for key, name in env.items():
        if os.environ.get(name) is not None:
            cfg[key] = os.environ[name]
    cfg.setdefault("token", "")
    cfg.setdefault("device_id", "")
    cfg.setdefault("brand", "OnePlus")
    cfg.setdefault("android", ANDROID_DEFAULT)
    return cfg


class PangguaiClient:
    def __init__(self, token: str = "", device_id: str = "", brand: str = "OnePlus", android: str = ANDROID_DEFAULT, timeout: float = 15.0, version: str = APP_VERSION) -> None:
        self.token = token or ""
        self.device_id = device_id or ""
        self.brand = brand or "OnePlus"
        self.android = android or ANDROID_DEFAULT
        self.timeout = timeout
        self.version = version or APP_VERSION

    def user_agent(self) -> str:
        return f"QEUser/{self.version} (com.qiekj.user; build:{APP_BUILD}; Android {self.android}; userChannel:android_app; version:{self.version}) OkHttp/4.12.0"

    def sign_headers(self, method: str, encoded_path: str, form_pairs: list[tuple[str, str]], timestamp: str | None = None) -> tuple[dict[str, str], bytes]:
        """完全复刻 HeadInterceptor.intercept 的签名与表单追加顺序。"""
        ts = timestamp or str(int(time.time() * 1000))
        sign = sha256_hex(f"appSecret={APP_SECRET}&channel=android_app&timestamp={ts}&token={self.token}&version={self.version}&{encoded_path}")
        headers: dict[str, str] = {
            "Authorization": self.token,
            "Version": self.version,
            "channel": "android_app",
            "phoneBrand": self.brand,
            "deviceId": self.device_id,
            "timestamp": ts,
            "sign": sign,
            "User-Agent": self.user_agent(),
        }
        body = b""
        if method.upper() not in ("GET", "HEAD"):
            pairs = list(form_pairs)
            if self.token:
                pairs.append(("token", self.token))
            body = urllib.parse.urlencode(pairs).encode("utf-8")
            headers["Content-Type"] = FORM_CT
        return headers, body

    def call(self, method: str, path: str, data: dict[str, Any] | list[tuple[str, str]] | None = None, headers: dict[str, Any] | None = None, query: dict[str, Any] | None = None) -> Any:
        method = method.upper()
        if not path.startswith("/"):
            path = "/" + path
        # Retrofit 的 @Path 值会先编码; 这里对 path 中非保留字符做安全编码
        split = urllib.parse.urlsplit(path)
        encoded_path = urllib.parse.quote(urllib.parse.unquote(split.path), safe="/-._~!$&'()*+,;=:@")
        url = BASE_URL + encoded_path
        params = dict(query or {})
        # 查询参数(当前只有 GET appoint/sync 使用); 原请求会照常走签名拦截器
        if split.query:
            url += "?" + split.query
        if params:
            sep = "&" if "?" in url else "?"
            url += sep + urllib.parse.urlencode({k: str(v) for k, v in params.items()})
        pairs: list[tuple[str, str]] = []
        if isinstance(data, dict):
            pairs = [(str(k), "" if v is None else str(v)) for k, v in data.items()]
        elif data:
            pairs = [(str(k), "" if v is None else str(v)) for k, v in data]
        # 复刻 OkHttp Request.Builder 的 header 语义: 先放请求自己的头, 再由拦截器覆盖标准头
        req_headers = {str(k): "" if v is None else str(v) for k, v in (headers or {}).items()}
        std, body = self.sign_headers(method, encoded_path, pairs, req_headers.get("timestamp"))
        req_headers.update(std)
        # 位置风控签名只对三个固定路径生效; 入参来自原请求自带的 @Header
        if encoded_path in RISK_PATHS:
            def h(name: str) -> str:
                for k, v in req_headers.items():
                    if k.lower() == name.lower():
                        return v
                return ""
            cc, imei, lat, lng = h("categoryCode"), h("imei"), h("lat"), h("lng")
            risk = sha256_hex(f"appSecret={LOCATION_SECRET}&categoryCode={cc}&channel=android_app&imei={imei}&lat={lat}&lng={lng}&timestamp={std['timestamp']}&token={self.token}&version={self.version}&{encoded_path}")
            req_headers["orderRiskSign"] = risk
            req_headers["orderRiskTimestamp"] = std["timestamp"]
        req = urllib.request.Request(url, data=body if method not in ("GET", "HEAD") else None, method=method, headers=req_headers)
        try:
            with urllib.request.urlopen(req, timeout=self.timeout) as resp:
                raw = resp.read()
                status = resp.status
        except urllib.error.HTTPError as exc:
            raw = exc.read()
            status = exc.code
        text = raw.decode("utf-8", errors="replace")
        try:
            parsed: Any = json.loads(text)
        except json.JSONDecodeError:
            parsed = {"_http_status": status, "_raw": text}
        return parsed

    # ------------------------------------------------------------------
    # 手机号 + 短信验证码登录, 对应 LoginViewModel.kt / PhoneLoginActivity.kt
    # 所有登录接口都是 @FormUrlEncoded + @FieldMap, 走同一个签名拦截器。
    # ------------------------------------------------------------------
    def captcha_params(self, phone: str, scene: str = "login") -> dict[str, str]:
        """LoginViewModel.captchaParams(): 三个接口共用的基础字段。"""
        if scene not in SMS_SCENES:
            raise ValueError(f"不支持的短信场景 {scene!r}, 可选: {', '.join(SMS_SCENES)}")
        return {"phone": phone, "businessType": SMS_SCENES[scene], "authorizationClientType": "401"}

    def need_captcha(self, phone: str, scene: str = "login") -> Any:
        """第 1 步 POST /captcha/isNeedCaptcha → data={"needCaptcha": bool}。"""
        return self.call("POST", "/captcha/isNeedCaptcha", self.captcha_params(phone, scene))

    def check_captcha_valid(self, phone: str, captcha_verify_param: str, scene: str = "login") -> Any:
        """第 2 步 POST /captcha/checkCaptchaValid → data={"result": bool}。"""
        params = self.captcha_params(phone, scene)
        params["captchaVerifyParam"] = captcha_verify_param
        return self.call("POST", "/captcha/checkCaptchaValid", params)

    def send_sms_code(self, phone: str, scene: str = "login") -> Any:
        """第 3 步 POST /common/sms/sendCode/captcha → data 为服务端字符串(通常为空或脱敏提示)。"""
        return self.call("POST", "/common/sms/sendCode/captcha", self.captcha_params(phone, scene))

    def login_with_code(self, phone: str, code: str) -> Any:
        """第 4 步 POST /user/reg {channel, phone, verify} → data=LoginBean(token, userInfo, newRegister...)。"""
        return self.call("POST", "/user/reg", {"channel": "android_app", "phone": phone, "verify": code})


# name: (HTTP method, path, 必需字段, 可选字段, 位置风控头说明, 返回实体)
API: dict[str, tuple[str, str, list[str], list[str], str, str]] = {
    # 扫一扫
    "scan": ("POST", "/goods/scan/v2", ["key", "value"], [], "", "ScanV2Bean"),
    "goods-details": ("POST", "/goods/normal/details", ["goodsId"], [], "", "GoodsDetail"),
    "skus": ("POST", "/goods/normal/skus", ["goodsId"], ["appointPage"], "", "JsonObject"),
    "attach-list": ("POST", "/goods/attachList/v3", ["goodsId"], [], "", "ArrayList<AttachItem>"),
    "attach-list-v2": ("POST", "/goods/attachList/v2", ["goodsId"], [], "", "ArrayList<AttachItem>"),
    "sign-url": ("POST", "/alipay/signUrl", [], [], "", "SingUrl"),
    "is-sign": ("POST", "/alipay/isSign", [], [], "", "Boolean"),
    # 饮水/淋浴(水控)解锁、轮询、结束
    "water-unlock": ("POST", "/goods/water/unlock", ["skuId", "promotions"], ["payType", "iotBOrderNo"], "imei,categoryCode,lat,lng", "Unlock"),
    "shower-unlock": ("POST", "/goods/shower/unlock", ["skuId", "promotions"], ["payType", "iotBOrderNo"], "imei,categoryCode,lat,lng", "Unlock"),
    "ble-water-unlock": ("POST", "/goods/ble/water/unlock", ["skuId", "promotions"], ["payType", "iotBOrderNo"], "", "ShowerCmd"),
    "ble-shower-unlock": ("POST", "/goods/ble/shower/unlock", ["skuId", "promotions"], ["payType", "iotBOrderNo"], "", "ShowerCmd"),
    "water-sync": ("POST", "/goods/water/sync", ["skuId"], [], "", "ShowerSync"),
    "shower-sync": ("POST", "/goods/shower/sync", ["skuId"], [], "", "ShowerSync"),
    "water-end": ("POST", "/goods/endWater", ["goodsId"], [], "", "Boolean"),
    "shower-end": ("POST", "/shower/goods/remoteEnd", ["goodsId"], ["orderNo"], "", "Boolean"),
    "msg-sync": ("POST", "/machine/msg/sync", ["msgId"], [], "", "MsgSyncBean"),
    "machine-sync": ("POST", "/machine/sync", ["msgId"], [], "", "Boolean"),
    "device-is-start": ("POST", "/machine/device_is_start", ["orderNo"], [], "", "Boolean"),
    "encryption-cmd": ("POST", "/machine/encryption/cmd", ["type", "goodsId"], ["identify"], "", "Cmd"),
    "device-check": ("POST", "/trade/check_device_status", ["goodsId"], [], "", "HealthCheckBean"),
    "device-fault": ("POST", "/trade/device/find_fault", ["orderNo"], [], "", "DeviceFaultBean"),
    # 洗烘/耗材/门店
    "check-can-use": ("POST", "/appoint/checkMachineCanUse", ["skuId"], [], "", "Boolean"),
    "last-order": ("POST", "/shower/goods/lastOrder", ["goodsId"], [], "", "LastOrderBean"),
    "popup-shop": ("POST", "/popup/shop", ["shopId", "tradeMain"], ["goodsId", "multipleSwitch"], "", "ArrayList<PopShop>"),
    # 预约
    "appoint-select-time": ("POST", "/appointNew/selectPreTime", ["shopId", "goodsId", "skuId"], ["dryerTime"], "", "DayData"),
    "appoint-before-check": ("POST", "/appointNew/appointBeforeCheck", ["shopId", "goodsId"], [], "", "JsonObject"),
    "appoint-create": ("POST", "/appointNew/addPre", ["shopId", "goodsId", "skuId", "appointStartTime"], ["dryerTime"], "", "AppointResultBean"),
    "appoint-can-use": ("POST", "/appointNew/canUseList", ["goodsId"], [], "", "ItemsList<WashReserveCanUse>"),
    "appoint-add": ("POST", "/shower/appoint/add", ["goodsId", "userId"], [], "", "AppointAdd"),
    "appoint-list": ("POST", "/shower/appoint/list", ["page", "pageSize"], [], "", "ItemsList<AppointOrder>"),
    "appoint-detail": ("POST", "/shower/appoint/detail", ["appointOrderId"], [], "", "AppointOrderDetail"),
    "appoint-cancel": ("POST", "/shower/appoint/cancel", ["appointOrderId"], [], "", "Boolean"),
    "appoint-delete": ("POST", "/shower/appoint/delete", ["appointOrderId"], [], "", "String"),
    "appoint-start": ("POST", "/appointNew/startMachine", ["appointOrderId"], [], "", "AppointMachineStartBean"),
    "appoint-reserve-cancel": ("POST", "/appointNew/reserve/pre/cancel", ["orderId"], [], "", "Boolean"),
    # 下单/支付
    "preview": ("POST", "/trade/preview/v4", ["promotions", "items", "isAutoSelectPromotion"], ["forbiddenPromotions"], "", "OrderPayPreview"),
    "order-create": ("POST", "/trade/create", ["promotions", "items"], ["appointOrderId", "suishoubuItems", "shippingAddressId", "valueCouponPackChecked"], "imei,categoryCode,lat,lng", "OrderCreate"),
    "after-pay": ("POST", "/order/afterPay/creating", ["orderNo"], [], "", "AfterPay"),
    "order-start": ("POST", "/trade/order/start", ["orderNo"], [], "", "String"),
    "prepay": ("POST", "/pay/unify/prePay", ["orderNo", "payType", "againFlag"], ["outVoucherId", "thirdChannel", "channelDiscountToken"], "", "PrePay"),
}


def build_client(args: argparse.Namespace) -> PangguaiClient:
    return PangguaiClient(token=args.token, device_id=args.oaid, brand=args.brand, android=args.android, timeout=args.timeout, version=args.app_version)


def emit(obj: Any, compact: bool) -> None:
    text = json.dumps(obj, ensure_ascii=False, separators=(",", ":") if compact else None, indent=None if compact else 2)
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass
    print(text)


def run_login_wizard(client: PangguaiClient, args: argparse.Namespace) -> int:
    """`login` 向导: 按 App 顺序执行 4 步, 任一步业务失败即停止并输出已完成步骤。"""
    phone = normalize_phone(args.phone)
    steps: list[dict[str, Any]] = []

    def ask(prompt: str) -> str:
        # 提示写 stderr, 保证 stdout 始终是纯 JSON
        print(prompt, end="", file=sys.stderr, flush=True)
        try:
            return input().strip()
        except (EOFError, KeyboardInterrupt):
            return ""

    def finish(ok: bool, code: int, **extra: Any) -> int:
        out: dict[str, Any] = {"ok": ok, "phone": phone[:3] + "****" + phone[-4:], "steps": steps}
        out.update(extra)
        emit(out, args.compact)
        return code

    # 1. 是否需要阿里云验证码
    resp = client.need_captcha(phone, args.scene)
    steps.append({"step": "need-captcha", "response": resp})
    if not is_ok(resp):
        return finish(False, 1)
    need = bool((resp.get("data") or {}).get("needCaptcha", True))

    # 2. 需要时校验 captchaVerifyParam (来自阿里云验证码 2.0 弹窗)
    if need:
        param = (args.captcha_verify_param or "").strip()
        if not param:
            if not sys.stdin.isatty():
                return finish(False, 3, hint="服务端要求人机校验: 请通过 --captcha-verify-param 提供阿里云验证码票据后重试")
            param = ask("服务端要求人机校验, 请粘贴阿里云 captchaVerifyParam: ")
        if not param:
            return finish(False, 3, hint="未提供 captchaVerifyParam, 已停止, 未发送短信")
        resp = client.check_captcha_valid(phone, param, args.scene)
        steps.append({"step": "check-captcha", "response": resp})
        if not is_ok(resp) or not (resp.get("data") or {}).get("result", False):
            return finish(False, 1, hint="人机校验未通过, 未发送短信")

    # 3. 发送短信验证码 (App 在服务端校验通过后同样只带 phone/businessType/authorizationClientType)
    resp = client.send_sms_code(phone, args.scene)
    steps.append({"step": "send-code", "response": resp})
    if not is_ok(resp):
        return finish(False, 1, hint="短信验证码发送失败")

    # 4. 手机号 + 短信验证码换取 token
    code = (args.code or "").strip()
    if not code:
        if not sys.stdin.isatty():
            return finish(False, 4, hint="短信已发送: 请带 --code <短信验证码> 重新执行 login-verify, 或交互式运行 login")
        code = ask("请输入收到的短信验证码: ")
    if not code:
        return finish(False, 4, hint="未输入短信验证码")
    resp = client.login_with_code(phone, code)
    steps.append({"step": "login", "response": resp})
    if not is_ok(resp):
        return finish(False, 1, hint="验证码登录失败")
    data = resp.get("data") or {}
    token = data.get("token") or ""
    extra: dict[str, Any] = {"newRegister": data.get("newRegister"), "forcedBind": data.get("forcedBind")}
    if token and args.save_config:
        extra["saved_config"] = str(save_token(token))
    elif not token:
        extra["hint"] = "响应中没有 token, 请检查是否为强制绑定/其它登录分支"
    return finish(bool(token), 0 if token else 1, **extra)


def main(argv: list[str] | None = None) -> int:
    defaults = load_defaults()

    def add_globals(p: argparse.ArgumentParser, suppress: bool = False) -> None:
        # 子命令上也注册同名选项, 这样 `--token`/`--compact` 放在命令前后都可识别;
        # SUPPRESS 避免子命令默认值覆盖写在子命令前面的全局参数。
        def d(value: Any) -> Any:
            return argparse.SUPPRESS if suppress else value

        p.add_argument("--token", default=d(defaults.get("token", "")), help="登录 token, 默认取 PANGGUAI_TOKEN 或配置")
        p.add_argument("--oaid", default=d(defaults.get("device_id", "")), help="deviceId/OAID")
        p.add_argument("--brand", default=d(defaults.get("brand", "OnePlus")), help="phoneBrand")
        p.add_argument("--android", default=d(str(defaults.get("android", ANDROID_DEFAULT))), help="UA 里的 Android 版本")
        p.add_argument("--app-version", default=d(str(defaults.get("app_version", APP_VERSION))), help="Version 头/签名/UA 使用的版本, 默认 1.153.0")
        p.add_argument("--timeout", type=float, default=d(15.0))
        p.add_argument("--compact", action="store_true", default=d(False), help="输出单行 JSON")

    parser = argparse.ArgumentParser(description="胖乖生活原生接口客户端 (userapi.qiekj.com)", formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    add_globals(parser)
    sub = parser.add_subparsers(dest="cmd", required=True)
    for name, (method, path, required, optional, risk, response) in API.items():
        sp = sub.add_parser(name, help=f"{method} {path} -> {response}")
        add_globals(sp, suppress=True)
        for f in required:
            sp.add_argument("--" + f, required=True, help="表单字段 " + f)
        for f in optional:
            sp.add_argument("--" + f, default=None, help="可选表单字段 " + f)
        if risk:
            sp.add_argument("--imei", required=True, help="设备 imei (同时用于位置风控签名)")
            for f in ("categoryCode", "lat", "lng"):
                sp.add_argument("--" + f, required=True, help="请求头 " + f + " (参与 orderRiskSign)")
    raw = sub.add_parser("raw", help="任意 POST/GET: --path /xxx --data k=v ... --header k=v")
    add_globals(raw, suppress=True)
    raw.add_argument("--method", default="POST", choices=["POST", "GET"])
    raw.add_argument("--path", required=True)
    raw.add_argument("--data", action="append", default=[], metavar="K=V")
    raw.add_argument("--header", action="append", default=[], metavar="K=V")
    raw.add_argument("--query", action="append", default=[], metavar="K=V")
    sign = sub.add_parser("sign-preview", help="只打印某个请求将发送的签名头与表单体, 不联网")
    add_globals(sign, suppress=True)
    sign.add_argument("--path", default="/goods/normal/details")
    sign.add_argument("--method", default="POST")
    sign.add_argument("--data", action="append", default=[], metavar="K=V")
    sign.add_argument("--header", action="append", default=[], metavar="K=V")
    sign.add_argument("--timestamp", default=None)

    def add_login_parser(name: str, help_text: str) -> argparse.ArgumentParser:
        p = sub.add_parser(name, help=help_text)
        add_globals(p, suppress=True)
        p.add_argument("--phone", required=True, help="大陆手机号 11 位, 可带 +86/空格/连字符")
        p.add_argument("--scene", default="login", choices=sorted(SMS_SCENES), help="SmsScene: login 或 bind, 默认 login")
        return p

    add_login_parser("login-need-captcha", "登录 1/4: POST /captcha/isNeedCaptcha, 判断是否需要阿里云验证码")
    p_check = add_login_parser("login-check-captcha", "登录 2/4: POST /captcha/checkCaptchaValid, 校验阿里云 captchaVerifyParam")
    p_check.add_argument("--captcha-verify-param", required=True, help="阿里云验证码 2.0 成功回调给出的 captchaVerifyParam")
    add_login_parser("login-send-code", "登录 3/4: POST /common/sms/sendCode/captcha, 发送短信验证码")
    p_verify = add_login_parser("login-verify", "登录 4/4: POST /user/reg, 用短信验证码换取 token")
    p_verify.add_argument("--code", required=True, help="收到的短信验证码")
    p_verify.add_argument("--save-config", action="store_true", help="成功后把 token 写入同目录 pangguai_config.json")
    p_login = add_login_parser("login", "登录向导: 依次执行 need-captcha → check-captcha(如需) → send-code → verify")
    p_login.add_argument("--captcha-verify-param", default=None, help="服务端要求人机校验时提供的阿里云票据")
    p_login.add_argument("--code", default=None, help="短信验证码; 缺省时交互式询问")
    p_login.add_argument("--save-config", action="store_true", help="成功后把 token 写入同目录 pangguai_config.json")

    args = parser.parse_args(argv)
    client = build_client(args)
    try:
        if args.cmd == "sign-preview":
            pairs = [(str(k), "" if v is None else str(v)) for k, v in (tuple(x.split("=", 1)) for x in args.data)]
            extra = {k: v for k, v in (tuple(x.split("=", 1)) for x in args.header)}
            hdrs, body = client.sign_headers(args.method, args.path, pairs, args.timestamp or extra.get("timestamp"))
            emit({"method": args.method, "encodedPath": args.path, "headers": hdrs, "body": body.decode("utf-8")}, args.compact)
            return 0
        if args.cmd == "raw":
            def to_pairs(items: list[str]) -> list[tuple[str, str]]:
                out = []
                for item in items:
                    if "=" not in item:
                        raise SystemExit(f"参数需要 K=V 形式: {item}")
                    k, v = item.split("=", 1)
                    out.append((k, v))
                return out
            emit(client.call(args.method, args.path, to_pairs(args.data), dict(to_pairs(args.header)), dict(to_pairs(args.query))), args.compact)
            return 0
        if args.cmd == "login":
            return run_login_wizard(client, args)
        if args.cmd == "login-need-captcha":
            emit(client.need_captcha(normalize_phone(args.phone), args.scene), args.compact)
            return 0
        if args.cmd == "login-check-captcha":
            emit(client.check_captcha_valid(normalize_phone(args.phone), args.captcha_verify_param, args.scene), args.compact)
            return 0
        if args.cmd == "login-send-code":
            emit(client.send_sms_code(normalize_phone(args.phone), args.scene), args.compact)
            return 0
        if args.cmd == "login-verify":
            phone = normalize_phone(args.phone)
            resp = client.login_with_code(phone, args.code)
            emit(resp, args.compact)
            token = (resp.get("data") or {}).get("token") if is_ok(resp) else ""
            if token and args.save_config:
                print(f"token 已写入 {save_token(token)}", file=sys.stderr)
            return 0 if is_ok(resp) else 1
        method, path, required, optional, risk, _response = API[args.cmd]
        if args.cmd == "scan":
            data: dict[str, Any] = {args.key: args.value}
        else:
            data = {f: getattr(args, f) for f in required + optional if getattr(args, f, None) is not None}
        headers: dict[str, str] = {}
        if risk:
            for f in ("imei", "categoryCode", "lat", "lng"):
                headers[f] = str(getattr(args, f))
        emit(client.call(method, path, data, headers), args.compact)
        return 0
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        emit({"_error": "network", "detail": str(exc)}, args.compact)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
