import re, sys

fn = sys.argv[1]
s = open('tools/reverse/out/wx_web/' + fn, encoding='utf-8', errors='replace').read()
for kw in sys.argv[2:]:
    for m in re.finditer(re.escape(kw), s):
        i = m.start()
        print('---', kw, i)
        print(s[max(0, i - 400):i + 600].replace('\n', ' '))
        print()
