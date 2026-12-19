import re, sys, glob, os, json

def scan(path, patterns):
    s = open(path, encoding='utf-8', errors='replace').read()
    out = {}
    for label, pat in patterns:
        out[label] = sorted(set(re.findall(pat, s)))
    return s, out

if __name__ == '__main__':
    p = sys.argv[1]
    s, out = scan(p, [
        ('api', r'["\'`](/api/[A-Za-z0-9_\-/{}.$]+)'),
        ('other', r'["\'`](/(?:auth|user|door|oss|ic|room|reserve|my|home|login|mine)[A-Za-z0-9_\-/]*)'),
    ])
    for k, v in out.items():
        print(f"== {k} ({len(v)})")
        for x in v:
            print("  ", x)
