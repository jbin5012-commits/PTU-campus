"""按索引打印 HAR 条目详情：python har_show.py <har> <idx> [idx...]"""
import base64
import json
import sys

SKIP = {":authority", ":method", ":path", ":scheme", "accept-encoding", "accept-language", "accept",
        "user-agent", "host", "connection", "sec-ch-ua", "sec-ch-ua-mobile", "sec-ch-ua-platform"}
har = json.load(open(sys.argv[1], encoding="utf-8"))
E = har["log"]["entries"]
for i in (int(x) for x in sys.argv[2:]):
    e = E[i]
    r, s = e["request"], e["response"]
    print(f"\n######## #{i} {r['method']} {r['url']}\nstatus {s['status']}")
    for h in r["headers"]:
        if h["name"].lower() in SKIP or h["name"].lower().startswith("sec-fetch"):
            continue
        print(f"  H {h['name']}: {h['value'][:800]}")
    pd = r.get("postData")
    if pd:
        print("  BODY:", pd.get("mimeType"), (pd.get("text") or "")[:2000])
    c = s.get("content", {})
    t = c.get("text") or ""
    if c.get("encoding") == "base64":
        t = base64.b64decode(t).decode("utf-8", "replace")
    print("  RESP:", t[:1500])
