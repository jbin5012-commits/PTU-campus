# -*- coding: utf-8 -*-
"""PTU 图标生成器（单一几何源）。

同一套图形同时输出：
  app/src/main/res/drawable/ic_launcher_background.xml   (vector: 晴空蓝渐变)
  app/src/main/res/drawable/ic_launcher_foreground.xml   (vector: 108dp 自适应前景)
  app/src/main/res/drawable/ic_notification.xml          (白色单色通知小图标)
  app/src/main/res/mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher(.png/_round.png)
  app/src/main/res/mipmap-anydpi-v26/ic_launcher(_round).xml
  dist/icon/*.png + promo/icon_512.png + promo/icon.svg

用法： python tools/brand/make_icon.py
设计：晴空蓝渐变底 + 白色圆角课表卡片 + 樱粉待办圆点（与默认皮肤 sky 的 accent #3B82F6 / 樱粉 #E86A92 同色系）。
"""
import os
import math
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
RES = os.path.join(ROOT, "app", "src", "main", "res")

SKY_TOP = (58, 140, 255)      # #3A8CFF
SKY_BOT = (24, 92, 214)       # #185CD6

BG_VECTOR = '''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:startX="0" android:startY="0" android:endX="108" android:endY="108" android:type="linear">
                <item android:offset="0" android:color="#FF3A8CFF" />
                <item android:offset="1" android:color="#FF185CD6" />
            </gradient>
        </aapt:attr>
    </path>
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:startX="0" android:startY="0" android:endX="0" android:endY="108" android:type="linear">
                <item android:offset="0" android:color="#33FFFFFF" />
                <item android:offset="1" android:color="#00FFFFFF" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
'''

FG_VECTOR = '''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <!-- 卡片投影 -->
    <path android:pathData="M31,27h46a9,9 0 0 1 9,9v36a9,9 0 0 1 -9,9h-46a9,9 0 0 1 -9,-9v-36a9,9 0 0 1 9,-9z" android:fillColor="#1A0B2E66" />
    <group android:translateX="-1.4" android:translateY="-1.8">
        <!-- 白色卡片 -->
        <path android:pathData="M31,24h46a9,9 0 0 1 9,9v36a9,9 0 0 1 -9,9h-46a9,9 0 0 1 -9,-9v-36a9,9 0 0 1 9,-9z" android:fillColor="#FFF6FAFF" />
        <!-- 顶部蓝色课表条 -->
        <path android:pathData="M22,33a9,9 0 0 1 9,-9h46a9,9 0 0 1 9,9v9h-64z" android:fillColor="#FF2B7BFF" />
        <path android:pathData="M30,30h14v4h-14z" android:fillColor="#FFFFFFFF" />
        <path android:pathData="M48,30h6v4h-6z" android:fillColor="#B3FFFFFF" />
        <path android:pathData="M58,30h10v4h-10z" android:fillColor="#FFFFFFFF" />
        <!-- 三列课程块 -->
        <path android:pathData="M30,49h12v6h-12z" android:fillColor="#FF2B7BFF" />
        <path android:pathData="M48,49h12v6h-12z" android:fillColor="#FF9CC7FF" />
        <path android:pathData="M66,49h12v6h-12z" android:fillColor="#FF2B7BFF" />
        <path android:pathData="M30,59h12v6h-12z" android:fillColor="#FF9CC7FF" />
        <path android:pathData="M48,59h12v6h-12z" android:fillColor="#FFFF6C9E" />
        <path android:pathData="M66,59h12v6h-12z" android:fillColor="#FFB9D6FF" />
    </group>
    <!-- 樱粉待办圆点 -->
    <path android:pathData="M76,44m-8.4,0a8.4,8.4 0 1 0 16.8,0a8.4,8.4 0 1 0 -16.8,0" android:fillColor="#FFFFFFFF" />
    <path android:pathData="M76,44m-7.4,0a7.4,7.4 0 1 0 14.8,0a7.4,7.4 0 1 0 -14.8,0" android:fillColor="#FFFF6C9E" />
    <path android:pathData="M76,44m-3.1,0a3.1,3.1 0 1 0 6.2,0a3.1,3.1 0 1 0 -6.2,0" android:fillColor="#FFFFFFFF" />
</vector>
'''

NOTIF_VECTOR = '''<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M6,3h12a3,3 0 0 1 3,3v12a3,3 0 0 1 -3,3h-12a3,3 0 0 1 -3,-3v-12a3,3 0 0 1 3,-3z" />
    <path android:fillColor="#FF000000"
        android:pathData="M6,7h5v2h-5z M12,7h6v2h-6z M6,11h4v2h-4z M11,11h7v2h-7z M6,15h6v2h-6z" />
</vector>
'''

ROUND_XML = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
'''


def draw_master(size=108 * 8, rounded=False, round_shape=False):
    """在 108 单位设计空间里以 size 像素渲染整枚图标（RGBA）。"""
    S = size / 108.0
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    grad = Image.new("RGBA", (size, size))
    px = grad.load()
    for y in range(size):
        for x in range(size):
            t = (x + y) / (2.0 * size)
            r = int(SKY_TOP[0] + (SKY_BOT[0] - SKY_TOP[0]) * t)
            g = int(SKY_TOP[1] + (SKY_BOT[1] - SKY_TOP[1]) * t)
            b = int(SKY_TOP[2] + (SKY_BOT[2] - SKY_TOP[2]) * t)
            d = math.hypot((x - size * 0.22) / size, (y - size * 0.12) / size)
            h = max(0.0, 1 - d / 0.55) ** 2 * 0.20
            px[x, y] = (min(255, int(r + 255 * h)), min(255, int(g + 255 * h)), min(255, int(b + 255 * h)), 255)
    # 云朵柔光
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    for (cx, cy, r) in [(0.20, 0.86, 0.16), (0.33, 0.90, 0.11), (0.86, 0.70, 0.10), (0.78, 0.75, 0.07)]:
        d.ellipse([(cx - r) * size, (cy - r) * size, (cx + r) * size, (cy + r) * size], fill=(255, 255, 255, 22))
    layer = layer.filter(ImageFilter.GaussianBlur(size * 0.02))
    grad.alpha_composite(layer)
    if rounded:
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * 0.225), fill=255)
        grad.putalpha(mask)
    elif round_shape:
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
        grad.putalpha(mask)
    im.alpha_composite(grad)

    # 投影
    sh = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ds = ImageDraw.Draw(sh)
    ds.rounded_rectangle([(23.2) * S, (26.6) * S, (87.2) * S, (80.6) * S], radius=9 * S, fill=(10, 30, 90, 90))
    sh = sh.filter(ImageFilter.GaussianBlur(size * 0.012))
    im.alpha_composite(sh)

    fg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(fg)
    d.rounded_rectangle([22 * S, 24 * S, 86 * S, 78 * S], radius=9 * S, fill=(246, 250, 255, 255))
    d.rounded_rectangle([22 * S, 24 * S, 86 * S, 50 * S], radius=9 * S, fill=(43, 123, 255, 255))
    d.rectangle([22 * S, 42 * S, 86 * S, 50 * S], fill=(43, 123, 255, 255))
    for (x0, w, a) in [(30, 14, 255), (48, 6, 170), (58, 10, 255)]:
        d.rounded_rectangle([x0 * S, 31 * S, (x0 + w) * S, 35 * S], radius=1.2 * S, fill=(255, 255, 255, a))
    for (x0, y0, col) in [(30, 49, (43, 123, 255)), (48, 49, (156, 199, 255)), (66, 49, (43, 123, 255)),
                          (30, 59, (156, 199, 255)), (48, 59, (255, 108, 158)), (66, 59, (185, 214, 255))]:
        d.rounded_rectangle([x0 * S, y0 * S, (x0 + 12) * S, (y0 + 6) * S], radius=1.6 * S, fill=col + (255,))
    im.alpha_composite(fg)

    d2 = ImageDraw.Draw(im)
    d2.ellipse([(76 - 8.4) * S, (44 - 8.4) * S, (76 + 8.4) * S, (44 + 8.4) * S], fill=(255, 255, 255, 255))
    d2.ellipse([(76 - 7.4) * S, (44 - 7.4) * S, (76 + 7.4) * S, (44 + 7.4) * S], fill=(255, 108, 158, 255))
    d2.ellipse([(76 - 3.1) * S, (44 - 3.1) * S, (76 + 3.1) * S, (44 + 3.1) * S], fill=(255, 255, 255, 255))
    return im


def down(im, size):
    return im.resize((size, size), Image.LANCZOS)


def write_text(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def main():
    res = RES
    write_text(os.path.join(res, "drawable", "ic_launcher_background.xml"), BG_VECTOR)
    write_text(os.path.join(res, "drawable", "ic_launcher_foreground.xml"), FG_VECTOR)
    write_text(os.path.join(res, "drawable", "ic_notification.xml"), NOTIF_VECTOR)
    write_text(os.path.join(res, "mipmap-anydpi-v26", "ic_launcher.xml"), ROUND_XML)
    write_text(os.path.join(res, "mipmap-anydpi-v26", "ic_launcher_round.xml"), ROUND_XML)
    write_text(os.path.join(res, "values", "ic_launcher_colors.xml"),
               '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">#3A8CFF</color>\n</resources>\n')

    master = draw_master(108 * 8)
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for d, px in densities.items():
        folder = os.path.join(res, "mipmap-" + d)
        os.makedirs(folder, exist_ok=True)
        down(draw_master(108 * 4, rounded=True), px).save(os.path.join(folder, "ic_launcher.png"))
        down(draw_master(108 * 4, round_shape=True), px).save(os.path.join(folder, "ic_launcher_round.png"))

    out = os.path.join(ROOT, "dist", "icon")
    os.makedirs(out, exist_ok=True)
    down(master, 512).save(os.path.join(out, "ic_launcher_512.png"))
    down(master, 1024).save(os.path.join(out, "ic_launcher_1024.png"))
    down(draw_master(108 * 6, rounded=True), 512).save(os.path.join(out, "ic_launcher_512_legacy.png"))
    down(draw_master(108 * 6, round_shape=True), 512).save(os.path.join(out, "ic_launcher_512_round.png"))
    down(master, 512).save(os.path.join(ROOT, "promo", "icon_512.png"))

    # 预览联系表：自适应蒙版 circle / squircle / 方形 / 旧版圆角
    sheet = Image.new("RGBA", (4 * 256 + 5 * 16, 256 + 32), (240, 244, 250, 255))
    big = down(master, 256)
    sq = draw_master(108 * 3, rounded=True).resize((256, 256), Image.LANCZOS)
    rd = draw_master(108 * 3, round_shape=True).resize((256, 256), Image.LANCZOS)
    sheet.alpha_composite(big, (16, 16))
    sheet.alpha_composite(sq, (16 + 272, 16))
    sheet.alpha_composite(rd, (16 + 544, 16))
    sheet.alpha_composite(down(master, 160), (16 + 816 + 48, 64))
    sheet.save(os.path.join(out, "preview.png"))
    print("icon generated:", out)


if __name__ == "__main__":
    main()
