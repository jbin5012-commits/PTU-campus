import re, os, sys, glob

pat = re.compile(r'cmd\s*:\s*["\']([A-Za-z0-9_]+)["\']')
allc = {}
for fn in glob.glob('tools/reverse/out/wx_web/*.js'):
    s = open(fn, encoding='utf-8', errors='replace').read()
    for m in pat.finditer(s):
        allc.setdefault(m.group(1), set()).add(os.path.basename(fn).split('.')[0][:40])
for k in sorted(allc):
    print(k, '|', ','.join(sorted(allc[k])[:3]))
