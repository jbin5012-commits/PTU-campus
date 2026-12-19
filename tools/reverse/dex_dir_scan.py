"""莆院助手 · 接口逆向 · 扫 frida-dexdump 吐出来的 dex 目录

用法:
  python tools/reverse/dex_dir_scan.py tools/reverse/out/wx_dex --out tools/reverse/out/wx_dex_scan.txt
"""
import argparse
import os
import re
import struct

URL_RE = re.compile(rb"https?://[\x21-\x7e]{6,220}")
HOST_RE = re.compile(rb"(?i)[a-z0-9][a-z0-9.-]{5,60}\.(?:com|cn|net|org|edu\.cn|com\.cn|io)(?:/[a-z0-9_./\-]{0,80})?")
KEY_RE = re.compile(rb"(?i)(?:appkey|app_key|appsecret|app_secret|aes_key|aeskey|secret_key|api_key|sign_key|access_key)[\"'=:\s]{1,6}[\x21-\x7e]{6,80}")
LOGIN_RE = re.compile(rb"(?i)(?:/[a-z0-9_\-]{0,20}(?:login|signin|token|auth|passport|sso)[a-z0-9_\-/]{0,40})")


def dex_strings(buf):
    if buf[:4] != b"dex\n":
        return
    try:
        sci = struct.unpack_from("<I", buf, 56)[0]
        off = struct.unpack_from("<I", buf, 60)[0]
    except Exception:
        return
    for i in range(sci):
        try:
            sid = struct.unpack_from("<I", buf, off + i * 4)[0]
            p = sid
            while buf[p] & 0x80:
                p += 1
            p += 1
            end = buf.index(b"\x00", p)
            yield buf[p:end].decode("utf-8", "replace")
        except Exception:
            continue


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dir")
    ap.add_argument("--out", default="")
    args = ap.parse_args()

    urls, hosts, keys, apis = {}, {}, {}, {}
    files = [f for f in os.listdir(args.dir) if f.endswith(".dex")]
    for fn in files:
        buf = open(os.path.join(args.dir, fn), "rb").read()
        for s in dex_strings(buf):
            b = s.encode("utf-8", "replace")
            for m in URL_RE.finditer(b):
                u = m.group(0).decode("ascii", "replace")
                urls[u] = urls.get(u, 0) + 1
            for m in HOST_RE.finditer(b):
                h = m.group(0).decode("ascii", "replace")
                hosts[h] = hosts.get(h, 0) + 1
            for m in KEY_RE.finditer(b):
                k = m.group(0).decode("ascii", "replace")
                keys[k] = keys.get(k, 0) + 1
            for m in LOGIN_RE.finditer(b):
                a = m.group(0).decode("ascii", "replace")
                apis[a] = apis.get(a, 0) + 1

    lines = [f"# files={len(files)}", "# URL",
             *[f"{u}  x{c}" for u, c in sorted(urls.items(), key=lambda kv: -kv[1])],
             "", "# HOST",
             *[f"{h}  x{c}" for h, c in sorted(hosts.items(), key=lambda kv: -kv[1])[:400]],
             "", "# KEY",
             *[f"{k}  x{c}" for k, c in sorted(keys.items(), key=lambda kv: -kv[1])[:200]],
             "", "# LOGIN/API",
             *[f"{a}  x{c}" for a, c in sorted(apis.items(), key=lambda kv: -kv[1])[:400]]]
    text = "\n".join(lines)
    if args.out:
        open(args.out, "w", encoding="utf-8").write(text)
    print(f"files={len(files)} urls={len(urls)} hosts={len(hosts)} keys={len(keys)} apis={len(apis)}")
    print("\n".join(lines[:50]))


if __name__ == "__main__":
    main()
