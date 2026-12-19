import json, sys
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
har = r'D:\下载\qq\weixin.qq.com_2026_12_19_10_33_11.har'
j = json.load(open(har, encoding='utf-8'))
seen = False
for e in j['log']['entries']:
    req = e['request']; res = e['response']
    url = req['url']
    if 'mfindptu.libsp.cn/find/unify/search' not in url or req['method'] != 'POST':
        continue
    if seen:
        break
    seen = True
    print('status', res['status'])
    print('REQ headers:', {h['name']: h['value'][:160] for h in req['headers'] if h['name'].lower() in ('accept','groupcode','mappingpath','content-type','referer','origin','x-requested-with','userid','jwt','token','authorization')})
    print('REQ body full:'); print(req['postData']['text'])
    body = res['content']['text']
    d = json.loads(body)
    print('top keys', list(d.keys()), d.get('success'), d.get('errCode'), d.get('errMsg'))
    data = d.get('data', {})
    print('data keys', list(data.keys()))
    for k, v in data.items():
        if isinstance(v, list): print('  ', k, 'len', len(v))
        elif isinstance(v, dict): print('  ', k, 'dict keys', list(v.keys())[:20])
        else: print('  ', k, '=', str(v)[:120])
    sr = data.get('searchResult', [])
    if sr:
        it = sr[0]
        print('item keys:', list(it.keys()))
        for k, v in it.items():
            print('   ', k, '=', str(v)[:180])
        print('item2 keys subset:', {k: str(sr[1].get(k))[:80] for k in ('title','author','publisher','publishYear','callNo','collectionName','physicalCount','onShelfCountI','groupPhysicalCount','groupECount','canBrrowCountI','eCount','groupDCount','docCode','recordId','isbn','ddAbstract') if len(sr) > 1})
    for k in ('facetResult', 'hlResult', 'levelResultList'):
        v = data.get(k)
        print(k, type(v).__name__, str(v)[:300])