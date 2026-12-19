"""莆院助手 · 接口逆向 · 按关键字从 APK 所有 dex 里抽字符串（不依赖 androguard）

用法:
  python tools/reverse/dex_strings.py "D:/x/base.apk" --grep "passport|login|sign" --out tools/reverse/out/hits.txt
"""
import argparse
import re
import struct
import zipfile


def uleb128(buf, o):
    r = 0
    s = 0
    while True:
        b = buf[o]
        o += 1
        r |= (b & 0x7f) << s
        if b < 0x80:
            return r, o
        s += 7


def dex_strings(buf):
    if buf[:4] != b"dex\n":
        return
    sci, _ = struct.unpack_from("<II", buf, 56)
    off = struct.unpack_from("<I", buf, 60)[0]
    for i in range(sci):
        sid = struct.unpack_from("<I", buf, off + i * 4)[0]
        try:
            _, p = uleb128(buf, sid)
            end = buf.index(b"\x00", p)
            yield buf[p:end].decode("utf-8", "replace")
        except Exception:
            continue


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("apk")
    ap.add_argument("--grep", default="")
    ap.add_argument("--out", default="")
    args = ap.parse_args()
    pat = re.compile(args.grep, re.I) if args.grep else None

    seen = set()
    hits = []
    with zipfile.ZipFile(args.apk) as z:
        for n in z.namelist():
            if not n.endswith(".dex"):
                continue
            buf = z.read(n)
            for s in dex_strings(buf):
                if s in seen:
                    continue
                seen.add(s)
                if pat and pat.search(s):
                    hits.append(s)
    if args.out:
        open(args.out, "w", encoding="utf-8").write("\n".join(hits))
    print(f"total strings={len(seen)} hits={len(hits)}")
    for h in hits[:60]:
        print(h[:200])


if __name__ == "__main__":
    main()
