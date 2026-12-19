import json, sys, os, re, hashlib
from urllib.parse import urlsplit

def main():
    har_path, outdir = sys.argv[1], sys.argv[2]
    os.makedirs(outdir, exist_ok=True)
    with open(har_path, 'r', encoding='utf-8') as f:
        har = json.load(f)
    n = 0
    for e in har['log']['entries']:
        res = e.get('response', {})
        ct = ''
        for h in res.get('headers', []):
            if h['name'].lower() == 'content-type':
                ct = h['value']
        if 'javascript' not in ct and 'json' not in ct:
            continue
        body = (res.get('content') or {}).get('text') or ''
        if not body:
            continue
        url = e['request']['url']
        sp = urlsplit(url)
        name = sp.path.strip('/').replace('/', '_')
        if not name:
            name = 'root'
        if '?' in url:
            name += '_q'
        p = os.path.join(outdir, name)
        k = 1
        base, ext = os.path.splitext(p)
        while os.path.exists(p):
            p = f"{base}_{k}{ext}"
            k += 1
        with open(p, 'w', encoding='utf-8') as f:
            f.write(body)
        n += 1
    print(f"extracted {n} files to {outdir}")

if __name__ == '__main__':
    main()
