import json, sys, collections
from urllib.parse import urlsplit

def main():
    path = sys.argv[1]
    with open(path, 'r', encoding='utf-8') as f:
        har = json.load(f)
    hosts = collections.Counter()
    paths = collections.Counter()
    for e in har['log']['entries']:
        url = e['request']['url']
        if not url.startswith('http'):
            continue
        sp = urlsplit(url)
        hosts[sp.netloc] += 1
        paths[(sp.netloc, sp.path, e['request']['method'])] += 1
    print("== hosts")
    for h, c in hosts.most_common(60):
        print(f"{c:5d} {h}")
    print("== paths (non-static)")
    for (h, p, m), c in sorted(paths.items()):
        if any(p.endswith(x) for x in ('.js', '.css', '.png', '.jpg', '.gif', '.woff', '.woff2', '.svg', '.ttf', '.ico', '.map')):
            continue
        print(f"{c:4d} {m:6s} {h}{p}")

if __name__ == '__main__':
    main()
