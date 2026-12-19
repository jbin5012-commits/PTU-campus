import json, urllib.parse

d = json.load(open('tools/reverse/out/wx_har/applog.har', encoding='utf-8', errors='replace'))
es = d['log']['entries']

for i in [1, 4, 8, 15, 17, 57, 59, 61]:
    e = es[i]
    r = e['request']
    print('=====', i, r['method'], r['url'][:600])
    print('  resp status', e['response']['status'])
    for h in e['response'].get('headers', []):
        if h['name'].lower() in ('location', 'set-cookie'):
            print('  ', h['name'], h['value'][:200])
    if i in (8,):
        print('  BODY', (e['response']['content'].get('text', '') or '')[:1200])
