import json, base64, sys

d = json.load(open('tools/reverse/out/wx_har/applog.har', encoding='utf-8', errors='replace'))
es = d['log']['entries']


def resp(e):
    c = e['response'].get('content', {})
    t = c.get('text', '') or ''
    if c.get('encoding') == 'base64':
        try:
            t = base64.b64decode(t).decode('utf-8', 'replace')
        except Exception:
            pass
    return t


for i in range(int(sys.argv[1]), int(sys.argv[2])):
    e = es[i]
    r = e['request']
    u = r['url']
    print('=====', i, r['method'], u[:220], '->', e['response']['status'])
    if '17wanxiao' not in u and 'wanxiao' not in u:
        continue
    t = resp(e)
    if t:
        print(t[:int(sys.argv[3]) if len(sys.argv) > 3 else 600].replace('\n', ' '))
