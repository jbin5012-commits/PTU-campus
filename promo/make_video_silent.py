# -*- coding: utf-8 -*-
"""PTU 宣传片生成器 · 无旁白 / 纯配乐版。

用法： python promo/make_video_silent.py
输出： dist/PTU-promo-bgm.mp4  （1920x1080 @ 30fps, H.264 + AAC 192k, 约 33.6 秒）
内容： 6 个分镜产品截图组（首页 → 课表 → 快递 → 校园生活 → 皮肤/小组件 → 品牌收尾），
       配乐为 numpy 程序合成的未来贝司 / 城市流行节拍，无中文旁白，屏幕文字只做功能标注。

依赖： Pillow、NumPy、ffmpeg。
"""
import os
import sys
import math
import time
import subprocess
import wave

import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHOTS = os.path.join(ROOT, "shots")
OUT_DIR = os.path.join(ROOT, "dist")
W, H, FPS = 1920, 1080, 30
SR = 44100

F_B = "C:/Windows/Fonts/msyhbd.ttc"
F_R = "C:/Windows/Fonts/msyh.ttc"
F_EN = "C:/Windows/Fonts/segoeuib.ttf"
F_ENR = "C:/Windows/Fonts/segoeui.ttf"

FONT_CACHE = {}


def font(path, size):
    k = (path, size)
    if k not in FONT_CACHE:
        FONT_CACHE[k] = ImageFont.truetype(path, size)
    return FONT_CACHE[k]


def clamp(x, a=0.0, b=1.0):
    return max(a, min(b, x))


def ease_out(p):
    p = clamp(p)
    return 1 - (1 - p) ** 3


def ease_io(p):
    p = clamp(p)
    return 0.5 - 0.5 * math.cos(math.pi * p)


def anim(t, t0, dur=0.5):
    if t <= t0:
        return 0.0
    return ease_out((t - t0) / dur)


def rgba_with_alpha(spr, a):
    if a >= 0.997:
        return spr
    r, g, b, al = spr.split()
    al = al.point(lambda v: int(v * a))
    return Image.merge("RGBA", (r, g, b, al))


def blit(dst, spr, x, y, alpha=1.0):
    if alpha <= 0.003:
        return
    x = int(round(x))
    y = int(round(y))
    if alpha < 0.997:
        spr = rgba_with_alpha(spr, alpha)
    sx0 = max(0, -x)
    sy0 = max(0, -y)
    sx1 = min(spr.width, dst.width - x)
    sy1 = min(spr.height, dst.height - y)
    if sx1 <= sx0 or sy1 <= sy0:
        return
    if (sx0, sy0, sx1, sy1) != (0, 0, spr.width, spr.height):
        spr = spr.crop((sx0, sy0, sx1, sy1))
    dst.alpha_composite(spr, (x + sx0, y + sy0))


def blit_c(dst, spr, cx, cy, alpha=1.0):
    blit(dst, spr, cx - spr.width / 2.0, cy - spr.height / 2.0, alpha)


def text_sprite(text, fnt, fill=(255, 255, 255, 255), shadow=(0, 6, 8, 130), pad=10):
    tmp = Image.new("RGBA", (8, 8))
    bbox = ImageDraw.Draw(tmp).textbbox((0, 0), text, font=fnt)
    w = int(bbox[2] - bbox[0])
    h = int(bbox[3] - bbox[1])
    extra = shadow[2] * 3 if shadow else 0
    cw = w + pad * 2 + extra * 2
    ch = h + pad * 2 + extra * 2
    im = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    ox = pad + extra - bbox[0]
    oy = pad + extra - bbox[1]
    if shadow:
        dx, dy, blur, sa = shadow
        sl = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
        ImageDraw.Draw(sl).text((ox + dx, oy + dy), text, font=fnt, fill=(0, 0, 0, sa))
        sl = sl.filter(ImageFilter.GaussianBlur(blur))
        im.alpha_composite(sl)
    ImageDraw.Draw(im).text((ox, oy), text, font=fnt, fill=fill)
    return im


def pill_sprite(text, fnt, accent, pad_x=28, pad_y=14, fill_a=46, outline_a=180, text_fill=None):
    tmp = Image.new("RGBA", (8, 8))
    bbox = ImageDraw.Draw(tmp).textbbox((0, 0), text, font=fnt)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    w, h = int(tw + pad_x * 2), int(th + pad_y * 2)
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, w - 1, h - 1], radius=h // 2, fill=(accent[0], accent[1], accent[2], fill_a),
                        outline=(accent[0], accent[1], accent[2], outline_a), width=2)
    tf = text_fill or (255, 255, 255, 255)
    d.text((pad_x - bbox[0], pad_y - bbox[1]), text, font=fnt, fill=tf)
    return im


def rounded_mask(size, radius):
    m = Image.new("L", size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size[0] - 1, size[1] - 1], radius=radius, fill=255)
    return m


def make_bg(c1, c2, glows=(), accent=(255, 255, 255), dots=True):
    yy = np.linspace(0, 1, H, dtype=np.float32)[:, None]
    xx = np.linspace(0, 1, W, dtype=np.float32)[None, :]
    t = np.clip(0.55 * yy + 0.45 * xx, 0, 1)[..., None]
    a1 = np.array(c1, dtype=np.float32)[None, None, :]
    a2 = np.array(c2, dtype=np.float32)[None, None, :]
    arr = a1 + (a2 - a1) * t
    for (gx, gy, rad, color, strength) in glows:
        d2 = ((xx - gx) * W / rad) ** 2 + ((yy - gy) * H / rad) ** 2
        g = np.exp(-d2 * 1.6) * strength
        arr = arr * (1 - g[..., None]) + np.array(color, dtype=np.float32)[None, None, :] * g[..., None]
    im = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.ellipse([W - 700, -260, W + 320, 540], fill=(accent[0], accent[1], accent[2], 24))
    d.ellipse([-340, H - 540, 560, H + 260], fill=(accent[0], accent[1], accent[2], 18))
    layer = layer.filter(ImageFilter.GaussianBlur(130))
    im.alpha_composite(layer)
    if dots:
        dots_im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        dd = ImageDraw.Draw(dots_im)
        for y in range(54, H, 58):
            for x in range(58, W, 58):
                dd.ellipse([x - 1, y - 1, x + 1, y + 1], fill=(255, 255, 255, 16))
        im.alpha_composite(dots_im)
    band = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    db = ImageDraw.Draw(band)
    db.polygon([(W * 0.52, 0), (W * 0.70, 0), (W * 0.46, H), (W * 0.28, H)], fill=(255, 255, 255, 7))
    im.alpha_composite(band)
    return im


def make_phone(path, height, tilt=0.0, bezel=12, outer_r=64, inner_r=48, shadow=True, border=(120, 140, 190, 130)):
    src = Image.open(path).convert("RGB")
    scale = height / float(src.height)
    w = int(round(src.width * scale))
    h = int(round(height))
    pad = 46
    cw, ch = w + bezel * 2 + pad * 2, h + bezel * 2 + pad * 2
    canvas = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    sh = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    ds = ImageDraw.Draw(sh)
    ds.rounded_rectangle([pad + 4, pad + 18, pad + w + bezel * 2 - 4, pad + h + bezel * 2 + 18],
                         radius=outer_r, fill=(0, 0, 0, 120))
    sh = sh.filter(ImageFilter.GaussianBlur(22))
    canvas.alpha_composite(sh)
    body = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    db = ImageDraw.Draw(body)
    db.rounded_rectangle([pad, pad, pad + w + bezel * 2, pad + h + bezel * 2], radius=outer_r,
                         fill=(14, 20, 38, 255), outline=border, width=3)
    db.rounded_rectangle([pad - 5, pad + 170, pad + 2, pad + 260], radius=3, fill=(40, 52, 90, 255))
    db.rounded_rectangle([pad + w + bezel * 2 - 2, pad + 190, pad + w + bezel * 2 + 5, pad + 280], radius=3, fill=(40, 52, 90, 255))
    screen = src.resize((w, h), Image.LANCZOS).convert("RGBA")
    mask = rounded_mask((w, h), inner_r)
    body.paste(screen, (pad + bezel, pad + bezel), mask)
    dc = ImageDraw.Draw(body)
    cx = pad + bezel + w // 2
    cy = pad + bezel + int(26 * scale) + 12
    dc.ellipse([cx - 9, cy - 9, cx + 9, cy + 9], fill=(5, 8, 16, 255))
    hi = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    dh = ImageDraw.Draw(hi)
    dh.polygon([(pad + bezel, pad + bezel + 30), (pad + bezel + w // 2, pad + bezel),
                (pad + bezel + w // 3, pad + bezel + h // 2), (pad + bezel, pad + bezel + h // 3)],
               fill=(255, 255, 255, 14))
    body.alpha_composite(hi)
    canvas.alpha_composite(body)
    if abs(tilt) > 0.01:
        canvas = canvas.rotate(tilt, resample=Image.BICUBIC, expand=True)
    return canvas


def brand_mark(size):
    """与 tools/brand/make_icon.py 同几何：蓝底圆角 + 白卡片 + 彩色课块 + 粉点。"""
    S = size / 108.0
    im = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    grad = Image.new("RGBA", (size, size))
    px = grad.load()
    for y in range(size):
        for x in range(size):
            t = (x + y) / (2.0 * size)
            r = int(58 + (24 - 58) * t)
            g = int(140 + (92 - 140) * t)
            b = int(255 + (214 - 255) * t)
            px[x, y] = (r, g, b, 255)
    mask = rounded_mask((size, size), int(size * 0.225))
    im.paste(grad, (0, 0), mask)
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([22 * S, 24 * S, 86 * S, 78 * S], radius=9 * S, fill=(246, 250, 255, 255))
    d.rounded_rectangle([22 * S, 24 * S, 86 * S, 50 * S], radius=9 * S, fill=(43, 123, 255, 255))
    d.rectangle([22 * S, 42 * S, 86 * S, 50 * S], fill=(43, 123, 255, 255))
    for (x0, w, a) in [(30, 14, 255), (48, 6, 170), (58, 10, 255)]:
        d.rounded_rectangle([x0 * S, 31 * S, (x0 + w) * S, 35 * S], radius=1.2 * S, fill=(255, 255, 255, a))
    for (x0, y0, col) in [(30, 49, (43, 123, 255)), (48, 49, (156, 199, 255)), (66, 49, (43, 123, 255)),
                          (30, 59, (156, 199, 255)), (48, 59, (255, 108, 158)), (66, 59, (185, 214, 255))]:
        d.rounded_rectangle([x0 * S, y0 * S, (x0 + 12) * S, (y0 + 6) * S], radius=1.6 * S, fill=col + (255,))
    for (rad, col) in [(8.4, (255, 255, 255, 255)), (7.4, (255, 108, 158, 255)), (3.1, (255, 255, 255, 255))]:
        d.ellipse([(76 - rad) * S, (44 - rad) * S, (76 + rad) * S, (44 + rad) * S], fill=col)
    return im


# ---------------------------------------------------------------- 场景
class Scene:
    def __init__(self, idx, total, dur, kicker, t1, t2, accent, bg, glows, feats, main, back=None, back2=None, main_c=(1380, 560)):
        self.idx, self.total, self.dur = idx, total, dur
        self.accent = accent
        self.bg = make_bg(bg[0], bg[1], glows, accent=accent)
        self.kicker = pill_sprite(kicker, font(F_EN, 30) if kicker.isascii() else font(F_B, 30), accent,
                                  pad_x=26, pad_y=12, fill_a=56, outline_a=210)
        max_w = 900 if idx != 1 else 900
        s1 = min(1.0, max_w / max(1.0, font(F_B, 128).getlength(t1))) * (0.8 if idx == 5 else 1.0)
        s2 = min(1.0, max_w / max(1.0, font(F_B, 112).getlength(t2))) * (0.8 if idx == 5 else 1.0)
        self.t1 = text_sprite(t1, font(F_B, int(128 * s1)), (255, 255, 255, 255), shadow=(0, 10, 16, 160))
        self.t2 = text_sprite(t2, font(F_B, int(112 * s2)), accent + (255,), shadow=(0, 10, 16, 160))
        ft = font(F_B, 40)
        fs = font(F_R, 28)
        self.feats = [(text_sprite(a, ft, (255, 255, 255, 255), shadow=(0, 4, 6, 130)),
                       text_sprite(b, fs, (208, 220, 240, 255), shadow=None)) for (a, b) in feats]
        self.main = make_phone(os.path.join(SHOTS, main[0]), main[1], tilt=main[2])
        self.main_c = main_c
        self.back = make_phone(os.path.join(SHOTS, back[0]), back[1], tilt=back[2]) if back else None
        self.back2 = make_phone(os.path.join(SHOTS, back2[0]), back2[1], tilt=back2[2]) if back2 else None
        self.wm = text_sprite("PTU", font(F_EN, 26), (255, 255, 255, 150), shadow=None)
        self.page = text_sprite("%02d" % idx, font(F_EN, 26), (255, 255, 255, 150), shadow=None)
        self.dy = 0

    def render(self, t):
        im = self.bg.copy()
        if self.back2 is not None:
            p = anim(t, 0.10, 1.05)
            a = clamp((t - 0.10) / 0.5)
            cx, cy = 1184 + (1 - p) * 260, 600 + math.sin(t * 0.9 + 0.4) * 6
            blit_c(im, self.back2, cx, cy, a * 0.95)
        if self.back is not None:
            p = anim(t, 0.20, 1.05)
            a = clamp((t - 0.20) / 0.5)
            cx, cy = 1660 + (1 - p) * 320, 580 + math.sin(t * 1.0 + 1.2) * 7
            blit_c(im, self.back, cx, cy, a * 0.97)
        p = anim(t, 0.0, 1.1)
        a = clamp(t / 0.5)
        cx, cy = self.main_c
        cx += (1 - p) * 420
        cy += math.sin(t * 1.15) * 8
        blit_c(im, self.main, cx, cy, a)

        x0 = 128
        a = anim(t, 0.0, 0.45)
        dy = getattr(self, "dy", 0)
        blit(im, self.kicker, x0 - 8, 172 + dy + (1 - a) * 14, a)
        a = anim(t, 0.10, 0.55)
        blit(im, self.t1, x0 - 10, 252 + dy + (1 - a) * 36, a)
        a = anim(t, 0.24, 0.55)
        blit(im, self.t2, x0 - 10, 402 + dy + (1 - a) * 36, a)
        p = anim(t, 0.40, 0.6)
        ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        do = ImageDraw.Draw(ov)
        do.rounded_rectangle([x0 + 2, 560 + dy, x0 + 2 + int(128 * p), 568 + dy], radius=4, fill=self.accent + (235,))
        im.alpha_composite(ov)
        for i, (ts, ss) in enumerate(self.feats):
            t0 = 0.52 + i * 0.16
            a = anim(t, t0, 0.5)
            if a <= 0:
                continue
            dx = (1 - a) * -36
            gap = getattr(self, "gap", 118)
            y = 610 + dy + i * gap
            bar = Image.new("RGBA", (8, 72), (0, 0, 0, 0))
            ImageDraw.Draw(bar).rounded_rectangle([0, 0, 6, 71], radius=3, fill=self.accent + (255,))
            blit(im, bar, x0 + 2 + dx, y + 8, a)
            blit(im, ts, x0 + 30 + dx, y - 8, a)
            blit(im, ss, x0 + 30 + dx, y + 58, a)
        blit(im, self.wm, 90, H - 92, 0.86)
        blit(im, self.page, W - 120, H - 92, 0.86)
        return im


class Intro(Scene):
    def __init__(self, dur):
        accent = (96, 170, 255)
        super().__init__(1, 6, dur, "PTU", "校园生活", "一屏掌握", accent,
                         ((6, 14, 40), (14, 46, 112)),
                         [(0.72, 0.30, 760, (59, 130, 246), 0.44), (0.18, 0.94, 640, (34, 211, 238), 0.18)],
                         [("正方教务 · 学习通", "课表 / 作业 / 考试，实时同步"),
                          ("快递 100 · 取件码", "全平台物流自动判到站"),
                          ("完美校园 · 校园网", "水电余量 + Captive Portal 自动认证")],
                         ("final_home.png", 880, -2.0),
                         back=("skin_dusk_home.png", 720, 6.0),
                         back2=("express_new.png", 690, -5.0),
                         main_c=(1320, 560))
        self.dy = 84
        self.gap = 92
        self.mark = brand_mark(96)
        self.sub = text_sprite("PTU CAMPUS  ·  莆田学院校园一站式客户端", font(F_R, 34), (190, 212, 250, 255), shadow=(0, 4, 6, 120))
        self.chips = [pill_sprite(s, font(F_EN, 28) if s.isascii() else font(F_B, 26), accent, pad_x=24, pad_y=12, fill_a=44, outline_a=170,
                                  text_fill=(224, 238, 255, 255)) for s in ["Jetpack Compose", "70 unit tests", "Android 8+", "MIT"]]

    def render(self, t):
        im = super().render(t)
        a = anim(t, 0.02, 0.45)
        blit(im, self.mark, 124, 70 + (1 - a) * 10, a)
        a = anim(t, 0.42, 0.55)
        blit(im, self.sub, 232, 92 + (1 - a) * 10, a)
        cx = 120
        for i, c in enumerate(self.chips):
            a = anim(t, 0.9 + i * 0.1, 0.5)
            if a > 0:
                blit(im, c, cx, 176 + (1 - a) * 10, a)
            cx += c.width + 14
        return im


class Outro(Scene):
    def __init__(self, dur):
        accent = (168, 182, 255)
        super().__init__(6, 6, dur, "PTU", "让校园", "更简单", accent,
                         ((7, 10, 32), (26, 22, 84)),
                         [(0.50, 0.30, 820, (99, 102, 241), 0.42), (0.14, 0.86, 580, (34, 211, 238), 0.16)],
                         [("课表", "正方教务自动同步"),
                          ("作业", "学习通截止时间"),
                          ("快递", "全平台到站提醒"),
                          ("水电", "完美校园智能水电"),
                          ("校园网", "Captive Portal 自动认证")],
                         ("course_new.png", 760, 0.0), main_c=(1530, 560))
        self.mark_big = brand_mark(172)
        self.title_en = text_sprite("PTU", font(F_EN, 140), (255, 255, 255, 255), shadow=(0, 12, 16, 150))
        self.sub = text_sprite("PTU CAMPUS  ·  莆田学院校园一站式客户端", font(F_R, 34), (206, 220, 255, 255), shadow=(0, 6, 8, 120))

    def render(self, t):
        im = self.bg.copy()
        p = anim(t, 0.1, 1.0)
        cx = 1530 + (1 - p) * 280
        blit_c(im, self.main, cx, 560 + math.sin(t * 1.0) * 8, clamp(t / 0.5))
        a = anim(t, 0.0, 0.5)
        blit(im, self.mark_big, 118, 150 + (1 - a) * 16, a)
        a = anim(t, 0.1, 0.55)
        blit(im, self.title_en, 124, 352 + (1 - a) * 30, a)
        a = anim(t, 0.28, 0.55)
        blit(im, self.sub, 130, 540 + (1 - a) * 18, a)
        for i, (ts, ss) in enumerate(self.feats):
            a = anim(t, 0.46 + i * 0.11, 0.5)
            y = 640 + i * 68
            dx = (1 - a) * -28
            blit(im, ts, 128 + dx, y - 4, a)
            blit(im, ss, 300 + dx, y + 2, a)
        blit(im, self.wm, 90, H - 92, 0.86)
        blit(im, self.page, W - 120, H - 92, 0.86)
        return im


# ---------------------------------------------------------------- 配乐（未来贝司 / 城市流行）
def _note(freq, dur, wave_type="saw", sr=SR):
    n = int(dur * sr)
    t = np.arange(n, dtype=np.float32) / sr
    ph = 2 * np.pi * freq * t
    if wave_type == "saw":
        x = np.sin(ph) + 0.42 * np.sin(2 * ph) + 0.20 * np.sin(3 * ph) + 0.09 * np.sin(4 * ph)
    else:
        x = np.sin(ph)
    return x.astype(np.float32)


def _note_name(n):
    names = {"C": 0, "C#": 1, "D": 2, "D#": 3, "E": 4, "F": 5, "F#": 6, "G": 7, "G#": 8, "A": 9, "A#": 10, "B": 11}
    if len(n) >= 3 and n[1] == "#":
        return names[n[:2]] + 12 * (int(n[2:]) + 1)
    return names[n[0]] + 12 * (int(n[1:]) + 1)


def midi_to_hz(m):
    return 440.0 * (2 ** ((m - 69) / 12.0))


def build_bgm(total, bpm=92.0, seed=11):
    rng = np.random.default_rng(seed)
    beat = 60.0 / bpm
    bar = beat * 4
    n_total = int(total * SR) + SR
    mix = np.zeros((n_total, 2), dtype=np.float32)
    prog = [
        (["C3", "D#3", "G3", "A#3"], "C1"),
        (["G#2", "C3", "D#3", "G3"], "G#0"),
        (["D#3", "G3", "A#3", "C4"], "D#1"),
        (["A#2", "D3", "F3", "G#3"], "A#0"),
    ]
    bar_count = int(math.ceil(total / bar)) + 1

    def add(buf, start_s, pan=0.0, gain=1.0):
        i0 = int(start_s * SR)
        if i0 >= n_total:
            return
        n = min(len(buf), n_total - i0)
        if n <= 0:
            return
        seg = buf[:n] * gain
        l = seg * math.cos((pan + 1) * math.pi / 4)
        r = seg * math.sin((pan + 1) * math.pi / 4)
        mix[i0:i0 + n, 0] += l
        mix[i0:i0 + n, 1] += r

    def kick():
        n = int(0.42 * SR)
        t = np.arange(n, dtype=np.float32) / SR
        f = 52 + 140 * np.exp(-t * 34)
        ph = 2 * np.pi * np.cumsum(f) / SR
        x = np.sin(ph) * np.exp(-t * 12)
        click = rng.normal(0, 1, n).astype(np.float32) * np.exp(-t * 900) * 0.4
        return np.tanh((x + click) * 1.4) * 0.9

    def snare():
        n = int(0.26 * SR)
        t = np.arange(n, dtype=np.float32) / SR
        tone = np.sin(2 * np.pi * 185 * t) * np.exp(-t * 42) * 0.5
        noise = rng.normal(0, 1, n).astype(np.float32) * np.exp(-t * 26) * 0.36
        noise = np.diff(noise, prepend=0).astype(np.float32)
        return np.tanh((tone + noise) * 1.2) * 0.7

    def hat(open_=False):
        n = int((0.30 if open_ else 0.075) * SR)
        t = np.arange(n, dtype=np.float32) / SR
        x = rng.normal(0, 1, n).astype(np.float32)
        x = np.diff(x, prepend=0).astype(np.float32)
        return x * np.exp(-t * (11 if open_ else 70)) * (0.16 if open_ else 0.20)

    kick_s = kick()
    snare_s = snare()
    hat_c = hat(False)
    hat_o = hat(True)

    for b in range(bar_count):
        t0 = b * bar
        ci = (b // 2) % len(prog)
        tones, bass = prog[ci]
        for k in [0.0, 1.5, 2.5]:
            if t0 + k * beat < total + 0.5:
                add(kick_s, t0 + k * beat, 0.0, 1.0)
        for k in [1.0, 3.0]:
            if t0 + k * beat < total + 0.5:
                add(snare_s, t0 + k * beat, 0.08, 0.9)
        for h in range(8):
            tt = t0 + h * beat * 0.5 + (0.012 if h % 2 else 0.0)
            if tt < total + 0.4:
                add(hat_o if h == 7 and b % 2 == 1 else hat_c, tt, 0.35 if h % 2 else -0.25, 0.9)
        bfreq = midi_to_hz(_note_name(bass) + 12)
        for k, dur_beats in [(0.0, 1.2), (1.5, 0.7), (2.5, 0.9), (3.5, 0.4)]:
            tt = t0 + k * beat
            if tt >= total + 0.4:
                break
            n = int(dur_beats * beat * SR)
            t = np.arange(n, dtype=np.float32) / SR
            f = bfreq * (1 + 0.5 * np.exp(-t * 18))
            ph = 2 * np.pi * np.cumsum(f) / SR
            x = np.tanh(np.sin(ph) * 1.9) * np.exp(-t * 3.2) * 0.62
            add(x.astype(np.float32), tt, 0.0, 1.0)
        for j, tn in enumerate(tones):
            f = midi_to_hz(_note_name(tn))
            dur = bar + 0.15
            n = int(dur * SR)
            t = np.arange(n, dtype=np.float32) / SR
            env = np.minimum(1.0, t / 0.35) * np.minimum(1.0, (dur - t) / 0.35)
            for det, pan in [(-0.003, -0.45), (0.0, 0.0), (0.003, 0.45)]:
                x = _note(f * (1 + det), dur, "saw") * env * 0.055
                add(x, t0, pan, 1.0 if j > 0 else 0.8)
        if b % 2 == 1:
            mel = [(0.0, tones[3]), (0.75, tones[2]), (1.5, tones[1]), (2.5, tones[2]), (3.0, tones[3])]
            for (k, tn) in mel:
                f = midi_to_hz(_note_name(tn) + 12)
                n = int(0.55 * SR)
                t = np.arange(n, dtype=np.float32) / SR
                x = (np.sin(2 * np.pi * f * t) + 0.4 * np.sin(2 * np.pi * 2.0 * f * t) * np.exp(-t * 8)) * np.exp(-t * 6.5)
                add((x * 0.09).astype(np.float32), t0 + k * beat, 0.15 if k % 2 else -0.15, 1.0)
        arp_notes = [_note_name(tn) + 24 for tn in tones]
        for s in range(16):
            tn = arp_notes[(s * 3 + b) % len(arp_notes)]
            f = midi_to_hz(tn)
            tt = t0 + s * beat / 4.0
            if tt >= total + 0.3:
                continue
            n = int(0.16 * SR)
            t = np.arange(n, dtype=np.float32) / SR
            x = np.sin(2 * np.pi * f * t) + 0.35 * np.sin(2 * np.pi * 2 * f * t)
            x = (x * np.exp(-t * 22)).astype(np.float32) * 0.045
            add(x, tt, 0.5 * math.sin(s * 1.7), 1.0)

    peak = float(np.max(np.abs(mix)))
    if peak > 0:
        mix = mix / peak
    mix = np.tanh(mix * 1.25) / np.tanh(1.25)
    n_fade_in = int(0.4 * SR)
    n_fade_out = int(1.2 * SR)
    fade = np.ones(n_total, dtype=np.float32)
    fade[:n_fade_in] = np.linspace(0, 1, n_fade_in, dtype=np.float32)
    fade[-n_fade_out:] = np.linspace(1, 0, n_fade_out, dtype=np.float32)
    mix *= fade[:, None]
    mix = np.clip(mix * 0.89, -0.98, 0.98)
    path = os.path.join(ROOT, "promo", "bgm.wav")
    pcm = (mix * 32767.0).astype(np.int16)
    with wave.open(path, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    return path, float(np.max(np.abs(mix)))


# ---------------------------------------------------------------- 主流程
def timeline():
    durs = [4.6, 6.0, 6.0, 6.0, 6.0, 5.0]
    starts = []
    acc = 0.0
    for d in durs:
        starts.append(acc)
        acc += d
    return starts, durs, acc


def build_scenes(durs):
    scenes = [Intro(durs[0])]
    scenes.append(Scene(2, 6, durs[1], "01 · 学习", "课表作业", "一屏掌握", (147, 197, 253),
                        ((7, 20, 48), (16, 50, 118)),
                        [(0.70, 0.32, 720, (59, 130, 246), 0.42), (0.16, 0.92, 620, (56, 189, 248), 0.16)],
                        [("正方教务 · 自动同步", "单双周、散周、考试、实践课、空教室"),
                         ("学习通 · 作业与考试", "截止时间本地缓存，增量刷新不漏交"),
                         ("到期提醒", "作业与开考前 1 小时通知，点击直达")],
                        ("course_new.png", 900, 2.0), back=("final_home.png", 740, -6.0), main_c=(1492, 560)))
    scenes.append(Scene(3, 6, durs[2], "02 · 快递", "全平台包裹", "自动到驿站", (94, 234, 212),
                        ((4, 24, 32), (8, 66, 86)),
                        [(0.72, 0.30, 720, (20, 184, 166), 0.42), (0.18, 0.92, 620, (45, 212, 191), 0.16)],
                        [("快递 100 · 账号同步", "短信登录，一次拉取淘宝、拼多多、京东、顺丰包裹"),
                         ("轨迹自动判「待取件」", "到驿站、菜鸟、丰巢即提醒，取件码全屏条码"),
                         ("按驿站聚合", "平台筛选、单号搜索、标记已取、桌面小组件")],
                        ("express_new.png", 900, 2.0), back=("final_home.png", 740, -6.0), main_c=(1492, 560)))
    scenes.append(Scene(4, 6, durs[3], "03 · 校园生活", "水电余量", "校园网自动连", (110, 231, 183),
                        ((4, 22, 20), (8, 60, 54)),
                        [(0.72, 0.30, 720, (5, 150, 105), 0.42), (0.16, 0.92, 620, (52, 211, 153), 0.16)],
                        [("完美校园 · 智能水电", "电费水费余额、今日用量、逐日明细、充值记录"),
                         ("校园网自动认证", "未联网时自动发现 Captive Portal 并提交认证"),
                         ("前台守护 + 周期重连", "网络变化即触发，账号密码 Keystore 加密")],
                        ("life1.png", 900, -2.0), back=("final_home.png", 740, 6.0), main_c=(1492, 560)))
    scenes.append(Scene(5, 6, durs[4], "04 · 同步与个性化", "实时同步", "五套皮肤随心换", (196, 181, 253),
                        ((18, 10, 42), (52, 26, 104)),
                        [(0.72, 0.30, 720, (109, 40, 217), 0.42), (0.16, 0.92, 620, (167, 139, 250), 0.18)],
                        [("前台实时同步 · 后台周期刷新", "60 秒一轮，JobScheduler 1–12 小时可调"),
                         ("6 款桌面小组件 + 到期提醒", "课表、明日预告、下节提醒、取件码快捷条"),
                         ("五套皮肤 · 自定义头像壁纸", "晴空蓝、樱粉、水墨书香、暮光紫、学院红")],
                        ("home_custom_wall.png", 880, 2.0), back2=("skin_sakura_home.png", 680, -6.0),
                        back=("skin_dusk_home.png", 680, 6.0), main_c=(1492, 560)))
    scenes.append(Outro(durs[5]))
    return scenes


def main():
    starts, durs, total = timeline()
    print("timeline:", [round(x, 2) for x in durs], "total", round(total, 2), "s", flush=True)
    os.makedirs(OUT_DIR, exist_ok=True)
    scenes = build_scenes(durs)
    bgm_path, peak = build_bgm(total)
    print("bgm ready peak", round(peak, 3), flush=True)

    video_only = os.path.join(ROOT, "promo", "_video_only.mp4")
    nframes = int(round(total * FPS))
    cmd = ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", "%dx%d" % (W, H),
           "-r", str(FPS), "-i", "-", "-an", "-c:v", "libx264", "-preset", "medium", "-crf", "19",
           "-pix_fmt", "yuv420p", "-movflags", "+faststart", video_only]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    FADE = 0.5
    preview_times = [1.5, 3.5, starts[1] + 3.0, starts[2] + 3.0, starts[3] + 3.0, starts[4] + 3.0, starts[5] + 2.4]
    preview_set = {}
    for pt in preview_times:
        preview_set.setdefault(int(round(pt * FPS)), pt)
    t_start = time.time()
    for f in range(nframes):
        tg = f / FPS
        idx = len(scenes) - 1
        for i in range(len(scenes)):
            if starts[i] <= tg < starts[i] + durs[i]:
                idx = i
                break
        sc = scenes[idx]
        local = tg - starts[idx]
        img = sc.render(local)
        if idx < len(scenes) - 1 and local > durs[idx] - FADE:
            w = (local - (durs[idx] - FADE)) / FADE
            nxt = scenes[idx + 1].render(max(0.0, tg - starts[idx + 1]))
            img = Image.blend(img, nxt, clamp(w))
        ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        d = ImageDraw.Draw(ov)
        d.rounded_rectangle([88, H - 40, W - 88, H - 34], radius=3, fill=(255, 255, 255, 34))
        acc = getattr(sc, "accent", (147, 197, 253))
        bw = max(8, int((W - 176) * clamp(tg / total)))
        d.rounded_rectangle([88, H - 40, 88 + bw, H - 34], radius=3, fill=acc + (235,))
        img.alpha_composite(ov)
        if tg < 0.35:
            img = Image.blend(Image.new("RGBA", (W, H), (0, 0, 0, 255)), img, ease_out(tg / 0.35))
        if tg > total - 0.85:
            img = Image.blend(img, Image.new("RGBA", (W, H), (0, 0, 0, 255)), ease_io((tg - (total - 0.85)) / 0.85))
        if f in preview_set:
            img.convert("RGB").save(os.path.join(ROOT, "promo", "_preview_%05.1f.png" % tg))
        proc.stdin.write(img.convert("RGB").tobytes())
        if f % 300 == 0:
            print("frame", f, "/", nframes, "elapsed", round(time.time() - t_start, 1), "s", flush=True)
    proc.stdin.close()
    rc = proc.wait()
    print("ffmpeg video rc", rc, "elapsed", round(time.time() - t_start, 1), "s", flush=True)
    if rc != 0:
        sys.exit(rc)
    final = os.path.join(OUT_DIR, "PTU-promo-bgm.mp4")
    mux = ["ffmpeg", "-y", "-loglevel", "error", "-i", video_only, "-i", bgm_path, "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
           "-t", "%.3f" % total, "-movflags", "+faststart", final]
    r = subprocess.run(mux)
    print("mux rc", r.returncode, "->", final, flush=True)


if __name__ == "__main__":
    main()
