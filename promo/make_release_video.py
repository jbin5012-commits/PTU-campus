# -*- coding: utf-8 -*-
"""PTU Campus v1.5.1 竖屏宣传短片：PIL 逐帧合成 + ffmpeg H.264/AAC。

用法： python promo/make_release_video.py
素材： screenshots/11-timetable-tab-sky.png、screenshots/12-timetable-tab-dark.png
       .scratch/promo151-home.png（v1.5.1 真机/模拟器实际加群提示）
配乐： promo/shotcraft/public/audio/bgm/cat-walk.mp3（Mixkit Stock Music Free License）
"""
import math
import os
import subprocess
import sys
import time

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "dist", "PTU-Campus-v1.5.1-promo.mp4")
BGM = os.path.join(ROOT, "promo", "shotcraft", "public", "audio", "bgm", "cat-walk.mp3")
ICON_PATH = os.path.join(ROOT, "promo", "icon_512.png")
SHOT_SKY = os.path.join(ROOT, "screenshots", "11-timetable-tab-sky.png")
SHOT_DARK = os.path.join(ROOT, "screenshots", "12-timetable-tab-dark.png")
SHOT_POPUP = os.path.join(ROOT, ".scratch", "promo151-home.png")
SHOT_HOME = os.path.join(ROOT, ".scratch", "p151-a.png")

W, H, FPS = 1080, 1920, 30
TOTAL = 22.0
FONT_B = "C:/Windows/Fonts/msyhbd.ttc"
FONT_R = "C:/Windows/Fonts/msyh.ttc"

INK = (16, 32, 60, 255)
BLUE = (47, 125, 246, 255)
CYAN = (92, 208, 255, 255)
GOLD = (255, 205, 105, 255)
WHITE = (255, 255, 255, 255)
PALE = (196, 218, 255, 255)
DARK = (6, 17, 43, 255)
_fonts = {}


def font(size, bold=True):
    key = (size, bold)
    if key not in _fonts:
        _fonts[key] = ImageFont.truetype(FONT_B if bold else FONT_R, size)
    return _fonts[key]


def clamp(x, a=0.0, b=1.0):
    return max(a, min(b, x))


def ease_out(p):
    p = clamp(p)
    return 1 - (1 - p) ** 3


def ease_io(p):
    p = clamp(p)
    return 0.5 - 0.5 * math.cos(math.pi * p)


def ease_back(p):
    p = clamp(p)
    c1, c3 = 1.70158, 2.70158
    return 1 + c3 * (p - 1) ** 3 + c1 * (p - 1) ** 2


def bg(top, bottom, glows=()):
    y = np.linspace(0.0, 1.0, H, dtype=np.float32)[:, None, None]
    arr = (1 - y) * np.array(top, np.float32) + y * np.array(bottom, np.float32)
    arr = np.broadcast_to(arr, (H, W, 3)).astype(np.float32).copy()
    ys = np.arange(H, dtype=np.float32)[:, None]
    xs = np.arange(W, dtype=np.float32)[None, :]
    for cx, cy, r, color, strength in glows:
        a = np.exp(-(((xs - cx) ** 2 + (ys - cy) ** 2) / (r * r))).astype(np.float32) * strength
        arr = arr * (1 - a[..., None]) + np.array(color, np.float32)[None, None, :] * a[..., None]
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB").convert("RGBA")


def text_sprite(text, size, color, bold=True, shadow=False, stroke=0):
    f = font(size, bold)
    tmp = ImageDraw.Draw(Image.new("RGBA", (8, 8)))
    box = tmp.textbbox((0, 0), text, font=f, stroke_width=stroke)
    tw, th = box[2] - box[0], box[3] - box[1]
    pad = 14
    if shadow:
        canvas = Image.new("RGBA", (tw + pad * 2, th + pad * 2), (0, 0, 0, 0))
        sl = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
        ImageDraw.Draw(sl).text((pad - box[0], pad - box[1] + 8), text, font=f, fill=(0, 6, 24, 130), stroke_width=stroke)
        canvas.alpha_composite(sl.filter(ImageFilter.GaussianBlur(8)))
    else:
        canvas = Image.new("RGBA", (tw + pad * 2, th + pad * 2), (0, 0, 0, 0))
    ImageDraw.Draw(canvas).text((pad - box[0], pad - box[1]), text, font=f, fill=color, stroke_width=stroke)
    canvas.info["ink_w"] = tw
    return canvas


def put(img, spr, x, y, a=1.0):
    if a <= 0.002:
        return
    if a < 0.997:
        spr = spr.copy()
        spr.putalpha(spr.getchannel("A").point(lambda v: int(v * a)))
    img.alpha_composite(spr, (int(round(x)), int(round(y))))


def put_center(img, spr, cx, y, a=1.0):
    put(img, spr, cx - spr.width // 2, y, a)


def pill(text, size, fg, fill, outline=None, padx=34, pady=16, bold=True):
    f = font(size, bold)
    tmp = ImageDraw.Draw(Image.new("RGBA", (8, 8)))
    box = tmp.textbbox((0, 0), text, font=f)
    tw, th = box[2] - box[0], box[3] - box[1]
    w, h = tw + padx * 2 + 6, th + pady * 2 + 4
    spr = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(spr)
    d.rounded_rectangle((1, 1, w - 2, h - 2), radius=(h - 2) // 2, fill=fill, outline=outline, width=2 if outline else 0)
    d.text((padx + 3 - box[0], pady + 2 - box[1]), text, font=f, fill=fg)
    return spr


def row_pills(specs, gap=20):
    sprites = []
    for args in specs:
        sprites.append(pill(*args))
    total = sum(s.width for s in sprites) + gap * (len(sprites) - 1)
    canvas = Image.new("RGBA", (total, max(s.height for s in sprites)), (0, 0, 0, 0))
    x = 0
    for s in sprites:
        canvas.alpha_composite(s, (x, 0))
        x += s.width + gap
    return canvas


def phone(path, width, pad=13, radius=58, margin=34):
    raw = Image.open(path).convert("RGB")
    sh = int(round(width * raw.height / raw.width))
    raw = raw.resize((width, sh), Image.LANCZOS).convert("RGBA")
    mask = Image.new("L", (width, sh), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, width - 1, sh - 1), radius=radius, fill=255)
    raw.putalpha(mask)
    cw, ch = width + pad * 2 + margin * 2, sh + pad * 2 + margin * 2
    canvas = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    # soft drop shadow
    mask2 = Image.new("L", (cw, ch), 0)
    ImageDraw.Draw(mask2).rounded_rectangle((margin, margin + 26, margin + width + pad * 2, margin + sh + pad * 2 + 26), radius=radius + pad, fill=255)
    shadow = Image.new("RGBA", (cw, ch), (0, 5, 20, 0))
    shadow.putalpha(mask2.filter(ImageFilter.GaussianBlur(26)).point(lambda v: int(v * 0.42)))
    canvas.alpha_composite(shadow)
    d = ImageDraw.Draw(canvas)
    d.rounded_rectangle((margin, margin, margin + width + pad * 2 - 1, margin + sh + pad * 2 - 1), radius=radius + pad, fill=(11, 20, 38, 255), outline=(118, 156, 215, 180), width=2)
    canvas.alpha_composite(raw, (margin + pad, margin + pad))
    return canvas


def icon_sprite(size):
    ic = Image.open(ICON_PATH).convert("RGBA").resize((size, size), Image.LANCZOS)
    return ic


def dust(img, f, n, color, alpha=0.5, seed=1.0):
    d = ImageDraw.Draw(img, "RGBA")
    for i in range(n):
        rx = (math.sin(i * 12.989 + seed) * 43758.5) % 1.0
        ry = (math.sin(i * 78.233 + seed * 2) * 12345.6) % 1.0
        sp = 0.4 + ((i * 37) % 11) / 10.0
        x = rx * W + math.sin(f / 23.0 + i) * 22
        y = (ry * H - f * sp * 2.2) % H
        r = 2.0 + (i % 5) * 1.1
        a = int(255 * alpha * (0.35 + 0.65 * ((i * 13) % 7) / 7.0))
        d.ellipse((x - r, y - r, x + r, y + r), fill=color[:3] + (a,))


# ─────────────────────────────── S1 开场 ───────────────────────────────
BG_DARK = bg((6, 15, 40), (11, 38, 104), [(540, 470, 330, (42, 126, 255), 0.55), (900, 300, 260, (102, 68, 255), 0.30), (120, 1500, 420, (24, 140, 255), 0.22)])
BG_SKY = bg((232, 242, 255), (245, 240, 255), [(80, 260, 380, (150, 206, 255), 0.5), (980, 1100, 340, (194, 188, 255), 0.35)])
BG_DARK2 = bg((5, 15, 42), (17, 34, 92), [(880, 360, 360, (96, 70, 230), 0.42), (150, 1480, 420, (32, 150, 255), 0.30)])
BG_NOTICE = bg((8, 17, 48), (28, 28, 94), [(860, 280, 380, (126, 90, 255), 0.42), (120, 1580, 420, (35, 150, 255), 0.32)])
BG_END = bg((4, 13, 38), (12, 42, 112), [(540, 520, 390, (40, 130, 255), 0.52), (880, 1500, 380, (108, 72, 255), 0.34), (160, 190, 300, (40, 190, 255), 0.20)])

ICON = icon_sprite(224)
ICON_SMALL = icon_sprite(140)
DARK_IMG = Image.new("RGBA", (W, H), DARK)

# S2 assets
S2_LABEL = text_sprite("v1.5.1  ·  全新课表", 38, BLUE, True)
S2_TITLE = text_sprite("课表，搬到底部了", 110, INK, True)
S2_SUB = text_sprite("点一下，本周课程一眼看清", 49, (52, 76, 112, 255), False)
S2_PILLS = [pill(t, 38, BLUE, (47, 125, 246, 26), (47, 125, 246, 92)) for t in ("常驻底栏", "节次 + 时间", "非本周变淡")]
PHONE_SKY = phone(SHOT_SKY, 560)

# S3 assets
S3_LABEL = text_sprite("v1.5.1  ·  深浅双主题", 38, CYAN, True)
S3_TITLE = text_sprite("浅色深色，都好看", 108, WHITE, True, shadow=True)
S3_SUB = text_sprite("课块配色重新调过，字和底色更清楚", 46, PALE, False)
PHONE_DARK = phone(SHOT_DARK, 520)

# S4 assets
S4_LABEL = text_sprite("ONE-TIME NOTICE  ·  一次性提示", 34, CYAN, True)
S4_TITLE = text_sprite("同学，来群里聊两句", 104, WHITE, True, shadow=True)
S4_SUB = text_sprite("新版推送后弹一次，点过就不再打扰", 46, PALE, False)
S4_QQ = row_pills([("QQ 交流群", 50, (14, 24, 52, 255), GOLD, None), ("586395070", 78, GOLD, (255, 205, 105, 24), (255, 205, 105, 150), 34, 8)], gap=16)
S4_TAGS = [pill(t, 36, WHITE, (255, 255, 255, 24), (255, 255, 255, 80)) for t in ("更新进度", "报 Bug", "提需求")]
PHONE_POPUP = phone(SHOT_POPUP, 478)

# S5 assets
S5_TITLE = text_sprite("PTU 校园助手", 118, WHITE, True, shadow=True)
S5_SUB = text_sprite("莆田学院校园生活 · 一站式客户端", 49, PALE, False)
S5_FEATS = ["课表", "作业", "考试", "空教室", "快递", "水电", "校园网", "NFC"]
S5_CHIPS = [pill(t, 38, WHITE, (24, 54, 116, 242), (166, 201, 255, 130), 30, 13) for t in S5_FEATS]
S5_CTA = pill("v1.5.1  现已发布", 54, (7, 24, 60, 255), (255, 205, 105, 255), None, 54, 22)
S5_LINK = text_sprite("GitHub Releases  ·  搜索 PTU-campus", 37, PALE, False)
S5_GROUP = text_sprite("QQ 交流群  586395070", 40, GOLD, True)
S5_FINE = text_sprite("个人学习作品 · 非学校官方应用 · 演示画面为示例数据", 29, (143, 167, 212, 255), False)


def s1(f):
    img = BG_DARK.copy()
    dust(img, f, 30, (170, 220, 255), 0.55, 3.7)
    p = clamp((f - 2) / 20.0)
    s = 0.72 + 0.28 * ease_back(p)
    ic = ICON.resize((max(1, int(224 * s)),) * 2, Image.LANCZOS) if abs(s - 1.0) > 0.002 else ICON
    put_center(img, ic, 540, 470 - ic.height // 2, clamp((f - 1) / 7.0))
    a = clamp((f - 12) / 14.0)
    put_center(img, S5_TITLE if False else S1_TITLE, 540, 645 + (1 - ease_out(a)) * 34, a)
    a2 = clamp((f - 22) / 14.0)
    put_center(img, S1_SUB, 540, 812 + (1 - ease_out(a2)) * 24, a2)
    a3 = clamp((f - 32) / 12.0)
    put_center(img, S1_BADGE, 540, 912 + (1 - ease_back(a3)) * 22, a3)
    a4 = clamp((f - 46) / 16.0)
    put_center(img, S1_NOTE, 540, 1190, a4)
    put_center(img, S1_FOOT, 540, 1725, a4 * 0.9)
    return img


S1_TITLE = text_sprite("PTU 校园助手", 118, WHITE, True, shadow=True)
S1_SUB = text_sprite("莆田学院 · 一站式校园客户端", 50, PALE, False)
S1_BADGE = row_pills([("新版上线", 46, (7, 24, 60, 255), GOLD, None), ("v1.5.1", 54, GOLD, (255, 205, 105, 22), (255, 205, 105, 150))], gap=16)
S1_NOTE = text_sprite("课表焕新 · 底部常驻 · 一眼看清", 41, (220, 235, 255, 235), True)
S1_FOOT = text_sprite("ANDROID  ·  KOTLIN  ·  JETPACK COMPOSE", 28, (152, 190, 245, 220), True)


def s2(f):
    img = BG_SKY.copy()
    a = clamp(f / 10.0)
    put(img, S2_LABEL, 75, 108, a)
    a = clamp((f - 3) / 13.0)
    put(img, S2_TITLE, 67, 168 + (1 - ease_out(a)) * 42, a)
    a = clamp((f - 11) / 13.0)
    put(img, S2_SUB, 75, 335 + (1 - ease_out(a)) * 22, a)
    x = 76
    for i, pp in enumerate(S2_PILLS):
        aa = clamp((f - (22 + i * 7)) / 11.0)
        b = ease_back(aa)
        put(img, pp, x, 448 + (1 - b) * 26, clamp(aa * 1.8))
        x += pp.width + 16
    p = clamp((f - 6) / 24.0)
    e = ease_out(p)
    drift = -4 * f / 180.0 + 12 * math.sin(f / 44.0)
    put_center(img, PHONE_SKY, 540, 562 + (1 - e) * 150 + drift, clamp(p * 1.5))
    # small floating accent tag on phone
    a = clamp((f - 52) / 12.0)
    if a > 0:
        b = ease_back(a)
        tag = S2_CALLOUT
        put(img, tag, W - tag.width - 44, 846 + (1 - b) * 20 + math.sin(f / 17.0) * 4, a)
    return img


S2_CALLOUT = pill("第 6–8 节 → 一大块", 33, WHITE, (34, 106, 238, 244), (170, 214, 255, 220), 28, 14)


def s3(f):
    img = BG_DARK2.copy()
    a = clamp((f - 2) / 11.0)
    put(img, S3_LABEL, 76, 112, a)
    a = clamp((f - 4) / 13.0)
    put_center(img, S3_TITLE, 540, 174 + (1 - ease_out(a)) * 36, a)
    a = clamp((f - 13) / 13.0)
    put_center(img, S3_SUB, 540, 322 + (1 - ease_out(a)) * 18, a)
    p = clamp((f - 4) / 20.0)
    e = ease_out(p)
    drift = -3 * f / 120.0 + 8 * math.sin(f / 30.0)
    put_center(img, PHONE_DARK, 540, 454 + (1 - e) * 110 + drift, clamp(p * 1.6))
    return img


def s4(f):
    img = BG_NOTICE.copy()
    a = clamp(f / 11.0)
    put_center(img, S4_LABEL, 540, 100, a)
    a = clamp((f - 3) / 13.0)
    put_center(img, S4_TITLE, 540, 162 + (1 - ease_out(a)) * 34, a)
    a = clamp((f - 11) / 13.0)
    put_center(img, S4_SUB, 540, 310 + (1 - ease_out(a)) * 20, a)
    a = clamp((f - 19) / 13.0)
    put_center(img, S4_QQ, 540, 392 + (1 - ease_back(a)) * 20, a)
    p = clamp((f - 8) / 22.0)
    e = ease_out(p)
    drift = -3 * f / 135.0 + 8 * math.sin(f / 34.0)
    put_center(img, PHONE_POPUP, 540, 540 + (1 - e) * 130 + drift, clamp(p * 1.6))
    total = sum(t.width for t in S4_TAGS) + 18 * 2
    x = (W - total) // 2
    for i, tg in enumerate(S4_TAGS):
        aa = clamp((f - (64 + i * 7)) / 11.0)
        put(img, tg, x, 1640 + (1 - ease_back(aa)) * 22, aa)
        x += tg.width + 18
    return img


def s5(f):
    img = BG_END.copy()
    dust(img, f + 60, 34, (170, 220, 255), 0.55, 9.2)
    p = clamp((f - 1) / 22.0)
    s = 0.68 + 0.32 * ease_back(p)
    ic = ICON_SMALL.resize((max(1, int(140 * s)),) * 2, Image.LANCZOS) if abs(s - 1.0) > 0.002 else ICON_SMALL
    put_center(img, ic, 540, 368 - ic.height // 2, clamp((f - 1) / 7.0))
    a = clamp((f - 9) / 14.0)
    put_center(img, S5_TITLE, 540, 472 + (1 - ease_out(a)) * 34, a)
    a = clamp((f - 17) / 14.0)
    put_center(img, S5_SUB, 540, 636 + (1 - ease_out(a)) * 20, a)
    # 4 chips × 2 rows
    rows = [S5_CHIPS[:4], S5_CHIPS[4:]]
    for r, row in enumerate(rows):
        total = sum(c.width for c in row) + 18 * (len(row) - 1)
        x = (W - total) // 2
        for c, chip in enumerate(row):
            idx = r * 4 + c
            aa = clamp((f - (28 + idx * 4)) / 12.0)
            put(img, chip, x, 806 + r * 94 + (1 - ease_back(aa)) * 24, aa)
            x += chip.width + 18
    a = clamp((f - 58) / 15.0)
    put_center(img, S5_CTA, 540, 1060 + (1 - ease_back(a)) * 24, a)
    a = clamp((f - 68) / 15.0)
    put_center(img, S5_LINK, 540, 1210, a)
    a = clamp((f - 78) / 15.0)
    put_center(img, S5_GROUP, 540, 1680, a)
    put_center(img, S5_FINE, 540, 1800, a * 0.9)
    return img


SCENES = [(0.0, 3.2, s1), (3.2, 9.2, s2), (9.2, 12.6, s3), (12.6, 17.2, s4), (17.2, TOTAL, s5)]


def main():
    for p in (os.path.join(ROOT, "promo", "icon_512.png"), SHOT_SKY, SHOT_DARK, SHOT_POPUP, BGM):
        if not os.path.exists(p):
            raise SystemExit("missing: " + p)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    total_frames = int(round(TOTAL * FPS))
    fade = 7
    cmd = [
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-nostats", "-y",
        "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-stream_loop", "-1", "-i", BGM,
        "-filter_complex",
        f"[1:a]volume=0.78,afade=t=in:st=0:d=0.45,afade=t=out:st={TOTAL-1.6:.2f}:d=1.6[a]",
        "-map", "0:v", "-map", "[a]", "-t", f"{TOTAL:.3f}",
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "19", "-pix_fmt", "yuv420p",
        "-profile:v", "high", "-level", "4.2", "-r", str(FPS), "-g", str(FPS * 2),
        "-c:a", "aac", "-b:a", "192k", "-ar", "48000", "-ac", "2",
        "-movflags", "+faststart", OUT,
    ]
    t0 = time.time()
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    try:
        for i in range(total_frames):
            t = i / FPS
            for start, end, fn in SCENES:
                if start <= t < end:
                    local = i - int(round(start * FPS))
                    dur = int(round(end * FPS)) - int(round(start * FPS))
                    frame = fn(local)
                    # gentle fade from/to deep navy at scene boundaries
                    if local < fade:
                        frame = Image.blend(DARK_IMG, frame, 0.20 + 0.80 * (local + 1) / fade)
                    elif local >= dur - fade:
                        frame = Image.blend(frame, DARK_IMG, 0.15 + 0.85 * (local - (dur - fade) + 1) / fade)
                    break
            proc.stdin.write(frame.convert("RGB").tobytes())
            if i % 90 == 0:
                print(f"frame {i}/{total_frames}  elapsed {time.time()-t0:.1f}s", flush=True)
    finally:
        proc.stdin.close()
        rc = proc.wait()
    print(f"ffmpeg exit {rc}; render+encode {time.time()-t0:.1f}s; {OUT}")
    if rc != 0:
        sys.exit(rc)


if __name__ == "__main__":
    main()
