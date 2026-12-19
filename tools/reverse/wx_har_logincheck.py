import json, urllib.parse, base64
from Crypto.Cipher import AES
from Crypto.Util.Padding import unpad

d = json.load(open('tools/reverse/out/wx_har/applog.har', encoding='utf-8', errors='replace'))
es = d['log']['entries']
e = es[44]
raw = e['request']['postData']['text']
print('raw head', raw[:120])
# raw is  data=<urlencoded possibly double encoded>
val = raw.split('data=', 1)[1]
for name, v in [('once', urllib.parse.unquote(val)), ('twice', urllib.parse.unquote(urllib.parse.unquote(val)))]:
    v = v.strip()
    print(name, len(v), v[:50])
    for key in ['1234567812345678', '1234567887654321']:
        try:
            c = AES.new(key.encode(), AES.MODE_ECB)
            txt = unpad(c.decrypt(base64.b64decode(v)), 16).decode('utf-8', 'replace')
            print('DEC', name, key, txt[:1200])
        except Exception as ex:
            print('fail', name, key, str(ex)[:80])

# also headers of 44 and 57
print('44 req headers', {h['name']: h['value'][:200] for h in e['request']['headers']})
print('57 url', es[57]['request']['url'])
print('57 req headers', {h['name']: h['value'][:300] for h in es[57]['request']['headers'] if h['name'].lower() in ('cookie','user-agent','referer')})
print('17 req headers', {h['name']: h['value'][:300] for h in es[17]['request']['headers']})
print('17 resp headers', [(h['name'], h['value'][:200]) for h in es[17]['response']['headers']])
