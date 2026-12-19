"""解析 HAR，列出今日校园登录链路的所有请求（URL / 方法 / 请求头 / 请求体 / 响应体片段）。"""
import base64
import json
import sys

path = sys.argv[1]
har = json.load(open(path, encoding="utf-8"))
entries = har["log"]["entries"]
print(f"entries={len(entries)}")
keys = ("campushoy", "cpdaily", "campusphere", "messageCode", "mobileLogin", "validation", "tenant", "MOD_AUTH_CAS")
for i, e in enumerate(entries):
    req = e["request"]
    res = e["response"]
    url = req["url"]
    if not any(k in url for k in keys):
        continue
    print(f"\n===== #{i} {req['method']} {url}")
    print("status", res["status"], res.get("statusText"))
    for h in req["headers"]:
        n = h["name"].lower()
        if n in (":authority", ":method", ":path", ":scheme", "accept-encoding", "accept-language"):
            continue
        v = h["value"]
        print(f"  H {h['name']}: {v[:400]}")
    pd = req.get("postData")
    if pd:
        print("  BODY:", pd.get("mimeType"), (pd.get("text") or "")[:600])
    content = res.get("content", {})
    text = content.get("text") or ""
    if content.get("encoding") == "base64":
        try:
            text = base64.b64decode(text).decode("utf-8", "replace")
        except Exception:
            pass
    print("  RESP:", text[:600])
    for h in res["headers"]:
        if h["name"].lower() == "set-cookie":
            print(f"  SET-COOKIE: {h['value'][:200]}")
