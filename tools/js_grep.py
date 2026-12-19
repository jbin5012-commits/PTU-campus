import re, sys
s = open(sys.argv[1], encoding='utf-8', errors='replace').read()
pat = sys.argv[2]
for m in re.finditer(pat, s):
    print(m.group(0)[:400])
