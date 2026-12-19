import struct
import sys
import zipfile

apk = sys.argv[1]
z = zipfile.ZipFile(apk)
for n in z.namelist():
    if n.endswith(".dex"):
        b = z.read(n)
        sci, off = struct.unpack_from("<II", b, 56)
        print(n, len(b), b[:8], "strings", sci, "off", off)
