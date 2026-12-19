import json, sys, re
p = sys.argv[1]
j = json.loads(open(p, encoding='utf-8').read())
c = j['content']
print("totalElements", j.get('totalElements'), "content", len(c))
for r in c[:8]:
    ic = r.get('ic', {})
    rule = (ic.get('reserveruleList') or [{}])[0]
    slim = {k: v for k, v in r.items() if k not in ('ic',)}
    print(json.dumps(slim, ensure_ascii=False))
    print("   ic:", ic.get('icname'), ic.get('id'), "needReserve", ic.get('needReserve'), "campus", ic.get('campusCode'))
    print("   rule:", json.dumps({k: rule.get(k) for k in ('name','openTime','closeTime','minunit','maxunit','timeunit','aheadOfTime','lateTime','minparti','maxparti','minSign','numWeek','maxBreakTimes','banDuration','identlimits','numRestrict','maxReserverDateOfDay')}, ensure_ascii=False))
print("keys:", sorted(c[0].keys()))
print("ic keys:", sorted(c[0]['ic'].keys()))
