import json, sys
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
j = json.load(open(r'.scratch/libjs/api_ic_icAllList_q', encoding='utf-8'))
DROP = {'checkRole', 'deptlimits', 'createBy', 'createTime', 'updateBy', 'updateTime', 'menus', 'id'}
for it in j['content']:
    print('=====', it['id'], it['icname'], 'campus', it.get('campusCode'), 'needReserve', it.get('needReserve'), 'status', it.get('status'), 'sortid', it.get('sortid'), 'menuFlag', it.get('menuFlag'))
    for k, v in it.items():
        if k in ('reserveruleList', 'reserverule', 'description', 'summary', 'createBy', 'createTime', 'updateBy', 'updateTime'):
            continue
        print('   ', k, '=', str(v)[:120])
    for r in (it.get('reserveruleList') or []):
        slim = {k: v for k, v in r.items() if k not in DROP}
        print('  RULE:', json.dumps(slim, ensure_ascii=False))
        print('    checkRole.name', (r.get('checkRole') or {}).get('name'))
    rr = it.get('reserverule')
    if rr:
        print('  default reserverule:', json.dumps({k: v for k, v in rr.items() if k not in DROP}, ensure_ascii=False))