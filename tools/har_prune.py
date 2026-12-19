import json, sys, os
from urllib.parse import urlsplit

DROP_KEYS = {"menus", "description", "coverImg"}

def prune(o, depth=0):
    if isinstance(o, dict):
        return {k: ("<...>" if k == "menus" else prune(v, depth+1)) for k, v in o.items() if k not in ("createBy","updateBy","createTime","updateTime","dataScope","depts")}
    if isinstance(o, list):
        return [prune(x, depth+1) for x in o[:3]]
    return o

def get(path, needle, post=None):
    with open(path, 'r', encoding='utf-8') as f:
        har = json.load(f)
    for e in har['log']['entries']:
        if needle not in e['request']['url']:
            continue
        if post is not None and e['request']['method'] != post:
            continue
        yield e

if __name__ == '__main__':
    har, needle = sys.argv[1], sys.argv[2]
    idx = int(sys.argv[3]) if len(sys.argv) > 3 else 0
    ents = list(get(har, needle))
    e = ents[idx]
    body = e['response']['content']['text']
    j = json.loads(body)
    print(json.dumps(prune(j), ensure_ascii=False, indent=1)[:40000])
