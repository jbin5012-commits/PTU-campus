import json, sys, os
from urllib.parse import urlsplit

def main():
    path = sys.argv[1]
    needle = sys.argv[2]
    out = sys.argv[3] if len(sys.argv) > 3 else None
    with open(path, 'r', encoding='utf-8') as f:
        har = json.load(f)
    chunks = []
    for e in har['log']['entries']:
        url = e['request']['url']
        if needle not in url:
            continue
        req = e['request']; res = e.get('response', {})
        sp = urlsplit(url)
        c = []
        c.append("=" * 100)
        c.append(f"{e.get('startedDateTime')}  {res.get('status')} {req['method']} {url}")
        c.append("-- request headers:")
        for h in req.get('headers', []):
            c.append(f"   {h['name']}: {h['value']}")
        ck = req.get('cookies')
        if ck:
            c.append("-- request cookies:")
            for k in ck:
                c.append(f"   {k['name']}={k['value']}")
        pd = req.get('postData')
        if pd:
            c.append(f"-- request body ({pd.get('mimeType')}):")
            t = pd.get('text') or ''
            try:
                c.append(json.dumps(json.loads(t), ensure_ascii=False, indent=1)[:20000])
            except Exception:
                c.append(t[:20000])
        c.append("-- response headers:")
        for h in res.get('headers', []):
            c.append(f"   {h['name']}: {h['value']}")
        body = (res.get('content') or {}).get('text') or ''
        enc = (res.get('content') or {}).get('encoding')
        c.append(f"-- response body (enc={enc}) len={len(body)}:")
        t = body
        try:
            t = json.dumps(json.loads(body), ensure_ascii=False, indent=1)
        except Exception:
            pass
        c.append(t[:60000])
        chunks.append("\n".join(c))
    s = "\n".join(chunks)
    if out:
        with open(out, 'w', encoding='utf-8') as f:
            f.write(s)
        print(f"wrote {out} {len(s)} chars, {len(chunks)} entries")
    else:
        print(s[:200000])

if __name__ == '__main__':
    main()
