import re, sys

for fn in ['index.b36ccd67.js', 'chunk-vendors.15518c52.js']:
    s = open('tools/reverse/out/wx_web/' + fn, encoding='utf-8', errors='replace').read()
    for m in re.finditer(r'44b9["\']?\s*:\s*function', s):
        i = m.start()
        print('=====', fn, i)
        print(s[i:i + 3000])
        print()
