import json, urllib.parse, base64
from Crypto.Cipher import AES
from Crypto.Util.Padding import unpad

d = json.load(open('tools/reverse/out/wx_har/applog.har', encoding='utf-8', errors='replace'))
es = d['log']['entries']


def body(e):
    return e['request'].get('postData', {}).get('text', '') or ''


def resp(e):
    c = e['response'].get('content', {})
    t = c.get('text', '') or ''
    if c.get('encoding') == 'base64':
        try:
            t = base64.b64decode(t).decode('utf-8', 'replace')
        except Exception:
            pass
    return t


def key_for(ts, rnd=None):
    s = 0
    for ch in ts:
        s = (10 * s + int(ch)) % 8
    if rnd is None:
        alpha = '0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ'
        import random
        rnd = ''.join(random.choice(alpha) for _ in range(10))
    prefix = ts[:6] if s % 2 == 1 else ts[-6:]
    return prefix + rnd, rnd


def dec(cipher_b64, key):
    c = AES.new(key.encode(), AES.MODE_ECB)
    return unpad(c.decrypt(base64.b64decode(cipher_b64)), 16).decode('utf-8', 'replace')


for i in [26, 39, 40, 41, 42, 43]:
    e = es[i]
    q = urllib.parse.parse_qs(body(e))
    method = q.get('method', [''])[0]
    print('=====', i, method)
    rj = json.loads(resp(e))
    k, _ = key_for(rj['timestamp'], rj['randomStr'])
    try:
        print(dec(rj['encryptData'], k)[:3000])
    except Exception as ex:
        print('DECRYPT FAIL', ex)

# 44 loginCheck: AES-ECB fixed key 1234567812345678 on the urlencoded data value (double-encoded in form)
import urllib.parse as up
e = es[44]
raw = body(e)
q = up.parse_qs(raw)
print('===== 44 loginCheck keys', list(q.keys()))
val = q.get('data', [''])[0]
print('data len', len(val), val[:60])
for key in ['1234567812345678', '1234567887654321']:
    try:
        c = AES.new(key.encode(), AES.MODE_ECB)
        txt = unpad(c.decrypt(base64.b64decode(val)), 16).decode('utf-8', 'replace')
        print('REQ DEC', key, txt[:1500])
    except Exception as ex:
        print('req fail', key, ex)
r = resp(e)
rj = json.loads(r)
for key in ['1234567812345678', '1234567887654321']:
    try:
        c = AES.new(key.encode(), AES.MODE_ECB)
        txt = unpad(c.decrypt(base64.b64decode(rj['resultdata'])), 16).decode('utf-8', 'replace')
        print('RESP DEC', key, txt[:1500])
    except Exception as ex:
        print('resp fail', key, ex)
