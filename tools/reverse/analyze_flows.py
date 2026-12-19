"""莆院助手 · 接口逆向 · 抓包结果归类

用法: python tools/reverse/analyze_flows.py tools/reverse/out/flows.jsonl [--host ptu] [--out endpoints.txt]
按 host+path 聚合, 标出登录/token/作业/水单/教室相关接口, 打印请求头里的鉴权字段与样例。
"""
import argparse
import json
import re
from collections import OrderedDict
from urllib.parse import urlsplit

AUTH_HDR = re.compile(r"token|auth|cookie|session|sign|timestamp|nonce|appkey|app-id|device|user", re.I)
KEY_EP = re.compile(r"login|signin|sign-in|auth|token|passport|oauth|sso|account|session|verify|sms|captcha|"
                    r"assignment|homework|work|exam|room|classroom|water|bill|order|pay|recharge|balance|user", re.I)


def classify(rec):
    kws = []
    url = rec.get("url", "")
    if KEY_EP.search(url):
        kws.append("endpoint")
    return kws


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("flow")
    ap.add_argument("--host", default="")
    ap.add_argument("--out", default="")
    args = ap.parse_args()

    eps = OrderedDict()
    auth_headers = {}
    for line in open(args.flow, encoding="utf-8"):
        line = line.strip()
        if not line:
            continue
        try:
            rec = json.loads(line)
        except Exception:
            continue
        u = urlsplit(rec.get("url", ""))
        if args.host and args.host not in u.netloc:
            continue
        key = f"{rec.get('method')} {u.scheme}://{u.netloc}{u.path}"
        e = eps.setdefault(key, {"n": 0, "status": set(), "req": "", "resp": "", "q": set()})
        e["n"] += 1
        e["status"].add(rec.get("status"))
        if u.query:
            e["q"].add(u.query[:200])
        if rec.get("req_body") and not e["req"]:
            e["req"] = rec["req_body"][:400].replace("\n", " ")
        if rec.get("resp_body") and not e["resp"]:
            e["resp"] = rec["resp_body"][:400].replace("\n", " ")
        for h, v in (rec.get("req_headers") or {}).items():
            if AUTH_HDR.search(h):
                auth_headers.setdefault(h, set()).add(str(v)[:80])

    lines = [f"# {len(eps)} endpoints"]
    for key, e in eps.items():
        tag = " [LOGIN/API]" if KEY_EP.search(key) else ""
        lines.append(f"{key}{tag}  n={e['n']} status={sorted(e['status'])}")
        for q in list(e["q"])[:2]:
            lines.append(f"    query: {q}")
        if e["req"]:
            lines.append(f"    req : {e['req']}")
        if e["resp"]:
            lines.append(f"    resp: {e['resp']}")
    lines.append("")
    lines.append("# auth-ish request headers")
    for h, vs in auth_headers.items():
        lines.append(f"{h}: " + " | ".join(sorted(vs)[:3]))

    text = "\n".join(lines)
    if args.out:
        open(args.out, "w", encoding="utf-8").write(text)
        print(f"written {args.out} ({len(eps)} endpoints)")
    print(text[:12000])


if __name__ == "__main__":
    main()
