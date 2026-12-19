import json, sys, re
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
p = sys.argv[1]
mode = sys.argv[2] if len(sys.argv) > 2 else 'summary'
raw = open(p, encoding='utf-8', errors='replace').read()
blocks = raw.split('\n' + '=' * 100 + '\n')
for b in blocks:
    if 'response body' not in b:
        continue
    m = re.search(r'-- response body[^\n]*\n', b)
    head = b[:m.start()]
    body = b[m.end():]
    j = None
    try:
        j = json.loads(body)
    except Exception as e:
        print('parse error', e, body[:200])
        continue
    if mode == 'summary':
        print(head.strip().splitlines()[-1] if False else [l for l in head.splitlines() if l.strip().startswith('200') or l.strip().startswith('20')][:1] or head.strip().splitlines()[:2])
        print(type(j), list(j.keys()) if isinstance(j, dict) else len(j))
        if isinstance(j, dict) and 'content' in j:
            c = j['content']
            print('total', j.get('totalElements'), 'n', len(c) if isinstance(c, list) else c)
            if isinstance(c, list):
                for it in c[:60]:
                    if isinstance(it, dict):
                        print('-', it.get('id'), '|', it.get('icname') or it.get('name') or it.get('label') or it.get('value'), '| campus', it.get('campusCode'), '| needReserve', it.get('needReserve'), '| status', it.get('status'), '| keys', ','.join(it.keys()))
        if isinstance(j, dict) and 'ic' in j:
            ic = j['ic']
            print('ic', ic.get('icname'), ic.get('id'), 'campus', ic.get('campusCode'), 'rules', len(ic.get('reserveruleList') or []))
            for k, v in j.items():
                if k != 'ic': print('  ', k, '=', str(v)[:200])
        if isinstance(j, dict) and 'user' in j:
            u = j['user']; print('user keys', ','.join(u.keys())); print(json.dumps({k: u.get(k) for k in ('id','name','username','cardNo','dept','phone','email','violationsCount')}, ensure_ascii=False))
            print('permissions', j.get('permissions'), 'roles', j.get('roles'))
        if mode == 'summary' and isinstance(j, dict) and 'ic' in j:
            r = (j['ic'].get('reserveruleList') or [{}])[0]
            print('rule:', json.dumps(r, ensure_ascii=False)[:3000])
        if isinstance(j, list):
            for it in j[:5]:
                print('  *', json.dumps(it, ensure_ascii=False)[:600])
    elif mode == 'raw':
        n = int(sys.argv[3]) if len(sys.argv) > 3 else 4000
        print(body.strip()[:n])
    break