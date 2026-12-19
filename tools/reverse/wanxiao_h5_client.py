#!/usr/bin/env python3
"""完美校园「智能水电」H5 网关客户端（SWAEEncryptServlet，2026-12 新版）。

当前线上 /userwaterelec/ SPA 使用 v2 协议（见 wx_web_new/app.84ace3ee070c63eeda5f.js）：
  AES-128-ECB + PKCS#7，Base64 传输。
  请求时间戳 = 本地 YYYYMMDDHHMMSS + 毫秒（毫秒不补零），密钥 = 时间戳派生6位 + randomStr(10位)。
  POST x-www-form-urlencoded: jmData, randomStr, timestamp, method
  Cookie / Authorization: smartWaterAndElectricityToken（由原生入口 /login 重定向下发）。
  密文内层: {"param":"<业务JSON字符串>","customercode":"...","method":"cmd"}，
  业务 JSON 自带 cmd/account/timestamp 及该方法参数。响应密文字段为 jmData。

2026-12-18 旧 /smartWaterAndElectricityService/ SPA 使用 encryptData、13 位毫秒时间戳和 command，
现该版本已停止接受；decode_response 仍兼容旧 encryptData，便于离线分析历史响应。

本脚本的 call 只实现 serviceApi（SWAEEncryptServlet）。登录换票 /loginCheck、
支付 payApi /goPay、报修图片 multipart /SWAEServlet、蓝牙 /bleUtil 是另外的
传输方式，list 会标出，call 会拒绝把它们错误地送进 SWAE 网关；协议见
docs/wanxiao-h5-api.md。

用法：
  python tools/reverse/wanxiao_h5_client.py list
  python tools/reverse/wanxiao_h5_client.py call getbindroom --param '{}'
  python tools/reverse/wanxiao_h5_client.py call getusedetail --param '{"roomverify":"...","businesstype":"0","yearmonth":"2026-12"}'
  python tools/reverse/wanxiao_h5_client.py raw line?  # 调试
  python tools/reverse/wanxiao_h5_client.py decrypt --file resp.json
  python tools/reverse/wanxiao_h5_client.py decrypt --file req.txt --timestamp 1797502753862 --random-str 1O6SWPABJK

凭据放在私有 profile（默认 tools/reverse/out/wx_h5_profile.json，out/ 已被 .gitignore 忽略）：
  {"cookies": "<wx_h5_cookies.json 路径或 {name:value}>", "account": "<登录返回的 outid>",
   "customercode": "1355", "command": "JBSWaterElecService", "base": "https://xqh5.17wanxiao.com/smartWaterAndElectricityService"}
不要提交或外传 profile、cookie、响应中的个人信息。
"""
import argparse
import base64
from datetime import datetime
import json
import os
import random
import re
import string
import sys
import time
import urllib.parse

import requests
from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
DEFAULT_PROFILE = os.path.join(ROOT, "tools", "reverse", "out", "wx_h5_profile.json")
DEFAULT_BASE = "https://xqh5.17wanxiao.com/smartWaterAndElectricityService"
UA = ("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) "
      "Chrome/120.0 Mobile Safari/537.36 MicroMessenger/8.0.47")

# ---------------------------------------------------------------------------
# 加密协议（逐字对应 H5 index.b36ccd67.js）
# ---------------------------------------------------------------------------
def key_suffix(ts: str) -> str:
    """对应 bundle 中 l(e, n) 内的 t=function(e){n=(10*n+parseInt(e[a]))%8}。"""
    n = 0
    for ch in str(ts):
        n = (10 * n + int(ch)) % 8
    s = str(ts)
    return s[:6] if n % 2 == 1 else s[-6:]


def make_random_str() -> str:
    alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    return "".join(random.choice(alphabet) for _ in range(10))


def req_key(ts: str, random_str: str) -> str:
    # l(timestamp, "") 自行生成 randomStr，调用处用 d.k = 6位派生 + randomStr
    return key_suffix(ts) + random_str


def resp_key(ts: str, random_str: str) -> str:
    # l(e.data.timestamp, e.data.randomStr)：复用响应给的 randomStr
    return key_suffix(ts) + random_str


def aes_encrypt_b64(plaintext: str, key: str) -> str:
    assert len(key.encode("utf-8")) == 16, "AES-128 key must be 16 ASCII bytes"
    padder = padding.PKCS7(128).padder()
    raw = padder.update(plaintext.encode("utf-8")) + padder.finalize()
    enc = Cipher(algorithms.AES(key.encode("utf-8")), modes.ECB()).encryptor()
    return base64.b64encode(enc.update(raw) + enc.finalize()).decode("ascii")


def aes_decrypt_b64(cipher_b64: str, key: str) -> str:
    assert len(key.encode("utf-8")) == 16, "AES-128 key must be 16 ASCII bytes"
    # 浏览器端先将 Base64 字符串再 parse/stringify 一次，等价于 base64.b64decode
    cipher = base64.b64decode(cipher_b64)
    dec = Cipher(algorithms.AES(key.encode("utf-8")), modes.ECB()).decryptor()
    raw = dec.update(cipher) + dec.finalize()
    unpadder = padding.PKCS7(128).unpadder()
    return (unpadder.update(raw) + unpadder.finalize()).decode("utf-8")


def compact_json(obj) -> str:
    # 对应 JS JSON.stringify：无多余空格；中文不转义
    return json.dumps(obj, ensure_ascii=False, separators=(",", ":"))


def request_timestamp() -> str:
    """对应新版 app.js 的 F(1)：本地时间 YYYYMMDDHHmmss + getMilliseconds()（不补零）。"""
    now = datetime.now()
    return now.strftime("%Y%m%d%H%M%S") + str(now.microsecond // 1000)


def build_envelope_v2(cmd: str, param: dict, account: str, customercode: str, ts: str) -> str:
    business = {"cmd": cmd}
    business.update(param or {})
    business["account"] = account
    business["timestamp"] = ts
    env = {"param": compact_json(business), "customercode": str(customercode), "method": cmd}
    return compact_json(env)


def build_envelope(cmd: str, param: dict, account: str, customercode: str, command: str, ts: str) -> str:
    business = {"account": account, "timestamp": ts, "cmd": cmd}
    business.update(param or {})
    env = {"param": compact_json(business), "customercode": str(customercode), "method": cmd, "command": command}
    return compact_json(env)


# ---------------------------------------------------------------------------
# 传输与解析
# ---------------------------------------------------------------------------
def load_profile(path: str) -> dict:
    with open(path, encoding="utf-8") as f:
        prof = json.load(f)
    cookies = prof.get("cookies")
    if isinstance(cookies, str):
        cp = cookies if os.path.isabs(cookies) else os.path.join(os.path.dirname(os.path.abspath(path)), cookies)
        with open(cp, encoding="utf-8") as f:
            cookies = json.load(f)
    if isinstance(cookies, list):  # 允许 [{name,value}] 形式
        cookies = {c["name"]: c["value"] for c in cookies}
    prof["_cookies"] = cookies or {}
    prof["_token"] = prof["_cookies"].get("smartWaterAndElectricityToken", "")
    return prof


def compact_html_error(text: str) -> str:
    m = re.search(r"Exception\s+([\w.$]+)(.*?)(?=Apache Tomcat|$)", text, re.S)
    if m:
        line = re.sub(r"<[^>]+>", " ", m.group(1) + m.group(2))
        return re.sub(r"\s+", " ", line).strip()[:400]
    return re.sub(r"\s+", " ", re.sub(r"<[^>]+>", " ", text)).strip()[:400]


def parse_outer(plain: str) -> dict:
    outer = json.loads(plain)
    body = outer.get("body")
    if isinstance(body, str):
        if body.startswith("{") or body.startswith("["):
            try:
                outer["body_json"] = json.loads(body)
            except json.JSONDecodeError as e:
                outer["body_error"] = f"JSONDecodeError: {e}"
    elif body is not None:
        outer["body_json"] = body
    return outer


def decode_response(resp: requests.Response) -> dict:
    if resp.status_code != 200:
        return {"ok": False, "http": resp.status_code, "error": compact_html_error(resp.text)}
    ctype = resp.headers.get("content-type", "")
    try:
        data = resp.json()
    except ValueError:
        return {"ok": False, "http": resp.status_code, "error": "non-JSON: " + compact_html_error(resp.text)}
    cipher = data.get("jmData") or data.get("encryptData")
    if not cipher:
        return {"ok": False, "http": 200, "error": "无 jmData/encryptData", "response_keys": list(data.keys())}
    out = {"ok": True, "http": 200, "timestamp": data.get("timestamp"), "randomStr": data.get("randomStr")}
    try:
        plain = aes_decrypt_b64(cipher, resp_key(str(data["timestamp"]), data["randomStr"]))
        out.update(parse_outer(plain))
    except Exception as e:  # padding / JSON 错误时保留原始密文供离线排查
        out.update({"ok": False, "error": f"{type(e).__name__}: {e}", "encryptData": cipher})
    return out


def service_call(cmd: str, param: dict | None, prof: dict, timeout: int = 30, retries: int = 2) -> dict:
    if cmd in SPECIAL_TRANSPORTS:
        route, why = SPECIAL_TRANSPORTS[cmd]
        raise ValueError(f"{cmd} 走 {route}，不属于 SWAEEncryptServlet：{why}")
    base = prof.get("base", DEFAULT_BASE).rstrip("/")
    last = None
    for attempt in range(retries + 1):
        if not prof.get("_token"):
            return {"ok": False, "cmd": cmd, "error": "缺 smartWaterAndElectricityToken：先从官方 App 的 H5 入口 /login 换取新会话并更新 profile.cookies"}
        ts = request_timestamp()
        rs = make_random_str()
        key = req_key(ts, rs)
        envelope = build_envelope_v2(cmd, param or {}, prof.get("account", ""), prof.get("customercode", ""), ts)
        cipher = aes_encrypt_b64(envelope, key)
        data = {"jmData": cipher, "randomStr": rs, "timestamp": ts, "method": cmd}
        try:
            r = requests.post(base + "/SWAEEncryptServlet", data=data, cookies=prof["_cookies"], timeout=timeout,
                              headers={"content-type": "application/x-www-form-urlencoded;charset=UTF-8", "User-Agent": UA,
                                       "Authorization": prof["_token"], "Origin": "https://xqh5.17wanxiao.com", "Referer": "https://xqh5.17wanxiao.com/"})
        except requests.RequestException as e:
            last = {"ok": False, "error": f"{type(e).__name__}: {e}"}
            time.sleep(0.5)
            continue
        result = decode_response(r)
        result["cmd"] = cmd
        if result.get("ok") and result.get("result_") == "true":
            return result
        last = result
        if r.status_code == 200 and result.get("timestamp") is not None:
            break
        time.sleep(0.4)
    return last


# ---------------------------------------------------------------------------
# 从 wx_web 的 cmd 字符串 + fad6 mock 整理；raw=真 H5 网关命令，ble=另一条 /bleUtil
# ---------------------------------------------------------------------------
COMMANDS = {
    "getLocalParam": "登录后初始化：取帮助/客服/入口 URL 等。文档参数 outid；实测 {} 也成功",
    "getbindroom": "首页/自动登录：取已绑定房间。{}（响应含 existflag 是否绑定）",
    "geth5config": "绑卡页/充值页：学校水电配置、提示文案、固定金额。{}",
    "getzonelist": "绑房第一步：校区/分区。{}",
    "getbuildlist": "绑房选楼：{zoneid}",
    "getfloorlist": "绑房选层：{buildid}",
    "getroomnumlist": "绑房选房间号：{floorid}",
    "getroombyaccountnum": "按房号查房间：{account_num}",
    "bindroom": "绑定房间：{zoneid,buildid,floorid,roomnum}",
    "unbindroom": "解绑房间列表：{roomverifylist}",
    "h5_getstuindexpage": "智能水电首页：{roomverify}；返回账号/房间/设备(accode,ecardacccode,devicename,mac,bussnesstype,odd,todayuse,modstatus,weekuselist,isble等)",
    "h5_getrechargelist": "充值/转出记录：{roomverify}；返回 list(按月账单/日明细)",
    "getorderdetail": "订单详情：{orderid,type,businesstype,chargetype}",
    "gettimeusedetail": "水电用量趋势：{roomverify,businesstype,startdate,enddate}（日期去斜杠换-）",
    "getusedetail": "水电用量按月：{roomverify,businesstype,yearmonth:'YYYY-MM'}",
    "getstroomday": "某设备消费流水：{businesstype,roomverify,starttime,endtime,page,pagesize}",
    "getthirdroomdayuse": "第三方设备流水：{businesstype,roomverify,starttime,endtime,page,pagesize}",
    "getbindmsg": "绑定流程：根据用户/学校信息取绑定信息",
    "login": "H5登录：具体字段随登录上下文，走 SWAEEncryptServlet（未实测）",
    "loginCheck": "登录页换票：POST /loginCheck form data=H5加密串；用固定key解密 resultdata（本脚本不代调）",
    "userbind": "绑卡：{userid,username,outid,code=AES固定key(password),password=UPPER(MD5(password))}",
    "unbinduser": "解绑用户：{username,outid,userid,password=UPPER(MD5(password))}",
    "getpwdconfig": "改密页：取密码提示与正则。{customerCode}",
    "changepwd": "修改密码：{customerCode,oldpassword,newpassword=UPPER(MD5),code=AES固定key(newPwd),outid}",
    "getPayInfo": "充值下单前取支付参数（payApi 明文 /goPay，不走 SWAE）",
    "getPayOrderDetailList": "支付记录（payApi 默认 method，明文 /goPay，不走 SWAE）",
    "placeorder": "水电充值下单：{txamt(分),subject:accode,outid,roomverify,userid:'9999',payType,host:'1',openid,channel:1}",
    "h5_userrefund": "用户退款：{orderid}",
    "getschoolrefundroom": "毕业退费：可取款设备列表 {}",
    "h5schoolrefund": "毕业退费提交：{refundrecno}",
    "getbackfarelist": "转出记录：{roomverify,pageindex,pagerows}",
    "getbackfareinfobyid": "转出记录详情：{backfarepre_id}",
    "getexpplan": "加水加电计划：{roomverify,businesstype}",
    "uploadplanresult": "上传蓝牙加水加电结果：{orderid:<JSON>,result:100,message:''}",
    "getrepairlist": "故障报修列表：{pageindex,pagerows}",
    "getrepairdetail": "报修详情：{recordid}",
    "getrepairimg": "报修图片：{img_dir}",
    "saverepair": "提交报修：{roomverify,report_describe,imagedata:[...],telephone}",
    "getalertsubinfo": "提醒订阅信息：{masterType}",
    "getwxopenid": "上报微信公众号授权 code：{code}",
    "bindusertelephone": "完善手机号：{telephone}",
    "writeLogs": "前端埋点：{event,value}",
    "saverepairimg": "报修图片上传：multipart /SWAEServlet（非加密），字段 account,customercode,method=saverepairimg,cmd=saverepairimg,command,file",
    "0001H": "蓝牙密钥交换（/bleUtil）：{cmd:'0001H',param:{mac,customer_code,customerid}}",
    "GetNotiResult": "蓝牙通知解密结果上报（/bleUtil）：{cmd:'GetNotiResult',param:{data,R1,R2}}",
}

# 这些命令来自真实 H5，但不走 SWAEEncryptServlet；不要用 service_call 代调。
SPECIAL_TRANSPORTS = {
    "loginCheck": ("POST /loginCheck", "loginApi 固定 key AES；本脚本不代调"),
    "getPayInfo": ("POST /goPay", "payApi 明文表单；本脚本不代调"),
    "getPayOrderDetailList": ("POST /goPay", "payApi 默认 method，明文表单；本脚本不代调"),
    "saverepairimg": ("POST /SWAEServlet", "multipart/form-data；本脚本不代调"),
    "0001H": ("POST /bleUtil", "蓝牙密钥交换，明文 JSON 响应；本脚本不代调"),
    "GetNotiResult": ("POST /bleUtil", "蓝牙通知结果上报，明文 JSON 响应；本脚本不代调"),
}


def cmd_description(cmd: str) -> dict:
    c = {"cmd": cmd, "group": "SWAEEncryptServlet"}
    if cmd in SPECIAL_TRANSPORTS:
        c["group"], c["note"] = SPECIAL_TRANSPORTS[cmd]
        return c
    c["note"] = COMMANDS.get(cmd, "")
    return c


def main(argv=None):
    ap = argparse.ArgumentParser(description="完美校园智能水电 H5 SWAE gateway client")
    ap.add_argument("--profile", default=DEFAULT_PROFILE)
    sub = ap.add_subparsers(dest="op", required=True)
    sub.add_parser("list")
    p_call = sub.add_parser("call")
    p_call.add_argument("cmd")
    p_call.add_argument("--param", default="{}", help="业务参数 JSON（会被合入 account/timestamp/cmd 之后）")
    p_call.add_argument("--param-file")
    p_call.add_argument("--timeout", type=int, default=30)
    p_call.add_argument("--out", help="把完整解析结果写此文件（UTF-8）")
    p_call.add_argument("--body-only", action="store_true")
    p_dec = sub.add_parser("decrypt")
    p_dec.add_argument("--file", help="响应 JSON（含 jmData/encryptData/randomStr/timestamp）或纯 base64 密文")
    p_dec.add_argument("--timestamp")
    p_dec.add_argument("--random-str")
    p_dec.add_argument("--key", help="直接传16字节密钥（原始请求随机密钥调试）")
    args = ap.parse_args(argv)

    if args.op == "list":
        for cmd in sorted(COMMANDS):
            print(f"{cmd:24} [{cmd_description(cmd)['group']}] {COMMANDS[cmd]}")
        return 0
    if args.op == "decrypt":
        raw = open(args.file, encoding="utf-8").read().strip()
        try:
            j = json.loads(raw)
            cipher = j.get("jmData") or j.get("encryptData"); ts = str(args.timestamp or j["timestamp"]); rs = args.random_str or j["randomStr"]
        except (ValueError, KeyError, TypeError):
            cipher = raw; ts = args.timestamp; rs = args.random_str
        key = args.key or resp_key(ts, rs)
        plain = aes_decrypt_b64(urllib.parse.unquote(cipher), key)
        try:
            print(json.dumps(parse_outer(plain), ensure_ascii=False, indent=2))
        except ValueError:
            print(plain)
        return 0
    if args.cmd in SPECIAL_TRANSPORTS:
        route, why = SPECIAL_TRANSPORTS[args.cmd]
        print(json.dumps({"ok": False, "cmd": args.cmd, "route": route,
                          "error": f"该命令走 {route}，不能用本脚本的 SWAE 调用；{why}。协议见 docs/wanxiao-h5-api.md"},
                         ensure_ascii=False, indent=2))
        return 2
    prof = load_profile(args.profile)
    if args.param_file:
        param = json.load(open(args.param_file, encoding="utf-8"))
    else:
        param = json.loads(args.param) if args.param else {}
    res = service_call(args.cmd, param, prof, timeout=args.timeout)
    if args.out:
        with open(args.out, "w", encoding="utf-8") as f:
            json.dump(res, f, ensure_ascii=False, indent=2)
    shown = res.get("body_json", res) if args.body_only else res
    print(json.dumps(shown, ensure_ascii=False, indent=2))
    return 0 if res.get("ok") and res.get("result_") == "true" else 2


if __name__ == "__main__":
    sys.exit(main())
