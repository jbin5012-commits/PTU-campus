import json, sys
with open(sys.argv[1], 'r', encoding='utf-8') as f:
    har = json.load(f)
needle = sys.argv[2]
for e in har['log']['entries']:
    if needle not in e['request']['url']:
        continue
    body = e['response']['content'].get('text') or ''
    try:
        j = json.loads(body)
    except Exception:
        print(body[:2000]); continue
    # find lists
    def walk(o, path=''):
        if isinstance(o, dict):
            for k, v in o.items():
                walk(v, path + '/' + k)
        elif isinstance(o, list):
            print(f"[list {path}] len={len(o)}")
            if o and isinstance(o[0], dict):
                print("   keys:", list(o[0].keys()))
            for it in o[:400]:
                if isinstance(it, dict):
                    s = json.dumps(it, ensure_ascii=False)
                    if any(x in s for x in ('lib', '图书', '空间', '预约', 'ic.libtop', 'libsp')):
                        print("   *", s[:900])
    walk(j)
    break
