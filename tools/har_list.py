"""List / dump entries from a HAR for a host substring.
usage: python tools/har_list.py <har> [--contains substr] [--dump N] [--re substr]
"""
import json, sys, base64, re
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
har = sys.argv[1]
args = sys.argv[2:]
contains = None
dump = None
rx = None
only_host = 'mptu.ic.libtop.com'
i = 0
while i < len(args):
    a = args[i]
    if a == '--contains':
        contains = args[i + 1]; i += 1
    elif a == '--dump':
        dump = int(args[i + 1]); i += 1
    elif a == '--re':
        rx = re.compile(args[i + 1]); i += 1
    elif a == '--host':
        only_host = args[i + 1]; i += 1
    i += 1
j = json.load(open(har, encoding='utf-8'))
n = 0
for e in j['log']['entries']:
    req = e['request']; res = e['response']
    url = req['url']
    if only_host and only_host not in url:
        continue
    if contains and contains not in url:
        continue
    if rx and not rx.search(url):
        continue
    text = res.get('content', {}).get('text', '') or ''
    if res.get('content', {}).get('encoding') == 'base64':
        try:
            text = base64.b64decode(text).decode('utf-8', 'replace')
        except Exception:
            pass
    reqtext = req.get('postData', {}).get('text', '') or ''
    print(f"[{n}] {res['status']} {req['method']} {url}  -> {len(text)}b")
    if reqtext:
        print("    REQ:", reqtext[:400])
    if dump is not None:
        print("    RESP:", text[:dump])
    n += 1
print("total matched", n)