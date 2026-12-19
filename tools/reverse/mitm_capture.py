"""莆院助手 · 接口逆向 · mitmproxy 全量落盘 addon

用法:
  mitmdump -s tools/reverse/mitm_capture.py -p 8080 --set out=D:/rev/flows.jsonl
手机装 mitmproxy 证书后, 在 Wi-Fi 代理里指向本机 8080, 操作 App, 全量请求响应落到 jsonl。
回放/分析: python tools/reverse/analyze_flows.py out/flows.jsonl
"""
import json
import os
import time

from mitmproxy import http

OUT = os.environ.get("PTU_REV_OUT", "rev_flows.jsonl")
MAX_BODY = 200 * 1024


def _body(raw):
    if not raw:
        return ""
    if len(raw) > MAX_BODY:
        raw = raw[:MAX_BODY]
    try:
        return raw.decode("utf-8", errors="replace")
    except Exception:
        return repr(raw)


class Capture:
    def __init__(self):
        self.fh = open(OUT, "a", encoding="utf-8")
        self.n = 0

    def response(self, flow: http.HTTPFlow):
        req, resp = flow.request, flow.response
        rec = {
            "ts": time.strftime("%Y-%m-%d %H:%M:%S"),
            "method": req.method,
            "url": req.pretty_url,
            "req_headers": dict(req.headers),
            "req_body": _body(req.raw_content),
            "status": resp.status_code if resp else 0,
            "resp_headers": dict(resp.headers) if resp else {},
            "resp_body": _body(resp.raw_content) if resp else "",
        }
        self.fh.write(json.dumps(rec, ensure_ascii=False) + "\n")
        self.fh.flush()
        self.n += 1
        print(f"[{self.n}] {req.method} {req.pretty_url} -> {rec['status']}")

    def done(self):
        self.fh.close()


addons = [Capture()]
