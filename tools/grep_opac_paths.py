import re, os, sys, glob, collections

def main():
    root = sys.argv[1]
    pat = re.compile(r'["\'`](/find/[A-Za-z0-9_/\-]+|/oga/[A-Za-z0-9_/\-]+)["\'`]')
    found = collections.Counter()
    for p in glob.glob(os.path.join(root, '*.js')) + glob.glob(os.path.join(root, '*.json')):
        try:
            s = open(p, encoding='utf-8', errors='replace').read()
        except Exception:
            continue
        for m in pat.finditer(s):
            found[m.group(1)] += 1
    for k, c in sorted(found.items()):
        print(f"{c:4d} {k}")

if __name__ == '__main__':
    main()
