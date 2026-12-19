import json, sys, os
from urllib.parse import urlsplit

def load(p):
    with open(p, 'r', encoding='utf-8') as f:
        return json.load(f)

def main():
    path = sys.argv[1]
    har = load(path)
    entries = har['log']['entries']
    print(f"# {os.path.basename(path)} entries={len(entries)}")
    print(f"# pages: {[p.get('title') for p in har['log'].get('pages', [])]}")
    for e in entries:
        req = e['request']
        res = e.get('response', {})
        url = req['url']
        sp = urlsplit(url)
        host = sp.netloc
        p = sp.path
        q = sp.query
        if len(q) > 300:
            q = q[:300] + '...'
        ct = ''
        for h in res.get('headers', []):
            if h['name'].lower() == 'content-type':
                ct = h['value']
        size = len((res.get('content') or {}).get('text') or '')
        mime = res.get('content', {}).get('mimeType', '')
        print(f"{e.get('startedDateTime','')[:23]} {res.get('status')} {req['method']:6s} {host}{p} [{mime} {size}b] {q}")
        # postData summary
        pd = req.get('postData')
        if pd:
            txt = pd.get('text') or ''
            if pd.get('mimeType','').startswith('application/json') or (txt.strip().startswith('{')):
                try:
                    j = json.loads(txt)
                    print("    POST json keys:", list(j.keys())[:20])
                except Exception:
                    print("    POST raw:", txt[:200])
            else:
                print(f"    POST {pd.get('mimeType')}: {txt[:200]}")
        # response body preview for json
        if mime and ('json' in mime) and size and size < 400:
            print("    RES:", (res['content']['text'] or '')[:400])

if __name__ == '__main__':
    main()
