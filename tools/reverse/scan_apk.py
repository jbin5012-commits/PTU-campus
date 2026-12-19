"""莆院助手 · 接口逆向 · APK 静态扫 URL / 域名 / 密钥候选

用法:
  python tools/reverse/scan_apk.py "D:/x/base.apk" --out tools/reverse/out/wx_scan.txt
只读 zip 内的 classes*.dex 与 resources.arsc / assets, 不装任何依赖。
"""
import argparse
import re
import zipfile

URL_RE = re.compile(rb"https?://[\x21-\x7e]{6,220}")
HOST_RE = re.compile(rb"(?i)[a-z0-9][a-z0-9.-]{6,60}\.(?:com|cn|net|org|edu\.cn|com\.cn|io)(?:/[a-z0-9_./\-]{0,80})?")
KEY_RE = re.compile(rb"(?i)(?:appkey|app_key|appsecret|app_secret|aes_key|aeskey|secret_key|api_key|private_key|sign_key|access_key)[\"'=:\s]{1,6}[\x21-\x7e]{6,80}")
LOGIN_RE = re.compile(rb"(?i)(?:/login|/signin|passport|/oauth|/sso|/token|/auth|/api/[a-z0-9_/\-]{2,60})")
STR_RE = re.compile(rb"[\x20-\x7e]{6,}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--out", default="")
    ap.add_argument("--min-hits", type=int, default=2)
    args = ap.parse_args()

    urls, hosts, keys, apis = {}, {}, {}, {}
    with zipfile.ZipFile(args.apk) as z:
        for info in z.infolist():
            n = info.filename
            if not (n.endswith(".dex") or n == "resources.arsc" or n.startswith("assets/") and info.file_size < 8_000_000):
                continue
            try:
                data = z.read(info)
            except Exception:
                continue
            for m in URL_RE.finditer(data):
                u = m.group(0).decode("ascii", "replace")
                urls[u] = urls.get(u, 0) + 1
            for m in HOST_RE.finditer(data):
                h = m.group(0).decode("ascii", "replace")
                hosts[h] = hosts.get(h, 0) + 1
            for m in KEY_RE.finditer(data):
                k = m.group(0).decode("ascii", "replace")
                keys[k] = keys.get(k, 0) + 1
            for m in LOGIN_RE.finditer(data):
                a = m.group(0).decode("ascii", "replace")
                apis[a] = apis.get(a, 0) + 1

    lines = ["# URL", *[f"{u}  x{c}" for u, c in sorted(urls.items(), key=lambda kv: -kv[1])],
             "", "# HOST", *[f"{h}  x{c}" for h, c in sorted(hosts.items(), key=lambda kv: -kv[1])[:400]],
             "", "# KEY", *[f"{k}  x{c}" for k, c in sorted(keys.items(), key=lambda kv: -kv[1])[:200]],
             "", "# API PATH", *[f"{a}  x{c}" for a, c in sorted(apis.items(), key=lambda kv: -kv[1])[:400]]]
    text = "\n".join(lines)
    if args.out:
        open(args.out, "w", encoding="utf-8").write(text)
    print(f"urls={len(urls)} hosts={len(hosts)} keys={len(keys)} apis={len(apis)}")
    print("\n".join(lines[:60]))


if __name__ == "__main__":
    main()
