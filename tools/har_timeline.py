import json, sys
from urllib.parse import urlsplit

def main():
    path = sys.argv[1]
    needle = sys.argv[2] if len(sys.argv) > 2 else ''
    with open(path, 'r', encoding='utf-8') as f:
        har = json.load(f)
    ents = sorted(har['log']['entries'], key=lambda e: e.get('startedDateTime', '')) 
    for e in ents:
        req = e['request']; res = e.get('response', {})
        url = req['url']
        if needle and needle.lower() not in url.lower():
            continue
        sp = urlsplit(url)
        body = (res.get('content') or {}).get('text') or ''
        print(f"{e.get('startedDateTime','')[11:23]} {res.get('status')} {req['method']:6s} {sp.netloc}{sp.path}"
              f"{('?' + sp.query[:200]) if sp.query else ''}  [{len(body)}b]")
        pd = req.get('postData')
        if pd and pd.get('text'):
            t = pd['text'][:400].replace('\n', ' ')
            print("    >", t)
        if body and len(body) < 300:
            print("    <", body[:300].replace('\n', ' '))
    print('--- total', len(ents))

if __name__ == '__main__':
    main()
