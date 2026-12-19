import sys
p = sys.argv[1]
needle = sys.argv[2]
before = int(sys.argv[3]) if len(sys.argv) > 3 else 500
after = int(sys.argv[4]) if len(sys.argv) > 4 else 500
occ = int(sys.argv[5]) if len(sys.argv) > 5 else 0
s = open(p, encoding='utf-8', errors='replace').read()
idx = -1
start = 0
for _ in range(occ + 1):
    idx = s.find(needle, start)
    if idx < 0:
        break
    start = idx + 1
if idx < 0:
    print("NOT FOUND", needle)
    sys.exit(1)
sys.stdout.reconfigure(encoding='utf-8', errors='replace')
print(s[max(0, idx - before): idx + after])
