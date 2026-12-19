import re, os, requests

s = open('tools/reverse/out/wx_web/index.b36ccd67.js', encoding='utf-8', errors='replace').read()
names = sorted(set(re.findall(r'"([A-Za-z0-9_~\-]+)":"([0-9a-f]{8})"', s)))
base = 'https://xqh5.17wanxiao.com/userwaterelecmini/static/js/'
out = 'tools/reverse/out/wx_web/'
for k, v in names:
    fn = os.path.join(out, k + '.' + v + '.js')
    if os.path.exists(fn) and os.path.getsize(fn) > 500:
        continue
    try:
        r = requests.get(base + k + '.' + v + '.js', timeout=40)
        if r.status_code == 200 and len(r.content) > 300:
            open(fn, 'wb').write(r.content)
            print('ok', k, v, len(r.content))
        else:
            print('http', r.status_code, k, v, len(r.content))
    except Exception as e:
        print('ERR', k, v, e)
