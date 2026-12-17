# -*- coding: utf-8 -*-
"""
PTU · 宣传片生成器
用法： python promo/make_video.py
流程： 旁白时长 → 分镜时长 → PIL 逐帧渲染 → ffmpeg 编码 H.264 → numpy 合成配乐 → 混流 MP4
依赖： Pillow、NumPy、ffmpeg（PATH 中）；旁白 WAV 由 promo/make_voice.ps1 用 Windows SAPI 生成
"""
import os, sys, math, wave, subprocess, time
import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SHOTS = os.path.join(ROOT, "shots")
VOICE = os.path.join(ROOT, "promo", "voice")
OUT_DIR = os.path.join(ROOT, "dist")
W, H, FPS = 1920, 1080, 30
SR = 44100

F_B = "C:/Windows/Fonts/msyhbd.ttc"
F_R = "C:/Windows/Fonts/msyh.ttc"

def font(path, size):
    return ImageFont.truetype(path, size)

# ---------------------------------------------------------------- 基础工具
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

def with_alpha(spr, a):
    if a >= 0.997:
        return spr
    r, g, b, al = spr.split()
    al = al.point(lambda v: int(v * a))
    return Image.merge("RGBA", (r, g, b, al))

def blit(dst, spr, x, y, alpha=1.0):
    """把 RGBA 精灵贴到 RGBA 画布 (x,y 为左上角)。"""
    if alpha <= 0.003:
        return
    x = int(round(x)); y = int(round(y))
    if alpha < 0.997:
        spr = with_alpha(spr, alpha)
    sx0 = max(0, -x); sy0 = max(0, -y)
    sx1 = min(spr.width, dst.width - x); sy1 = min(spr.height, dst.height - y)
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
    w = int(bbox[2] - bbox[0]); h = int(bbox[3] - bbox[1])
    extra = shadow[2] * 3 if shadow else 0
    cw = w + pad * 2 + extra * 2; ch = h + pad * 2 + extra * 2
    im = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
    ox = pad + extra - bbox[0]; oy = pad + extra - bbox[1]
    if shadow:
        dx, dy, blur, sa = shadow
        sl = Image.new("RGBA", (cw, ch), (0, 0, 0, 0))
        ImageDraw.Draw(sl).text((ox + dx, oy + dy), text, font=fnt, fill=(0, 0, 0, sa))
        sl = sl.filter(ImageFilter.GaussianBlur(blur))
        im.alpha_composite(sl)
    ImageDraw.Draw(im).text((ox, oy), text, font=fnt, fill=fill)
    return im

def pill_sprite(text, fnt, accent, pad_x=28, pad_y=14, fill_a=40, outline_a=170, text_fill=None):
    tmp = Image.new("RGBA", (8, 8))
    bbox = ImageDraw.Draw(tmp).textbbox((0, 0), text, font=fnt)
    tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
    w, h = int(tw + pad_x * 2), int(th + pad_y * 2)
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, w - 1, h - 1], radius=h // 2, fill=(accent[0], accent[1], accent[2], fill_a),
                        outline=(accent[0], accent[1], accent[2], outline_a), width=2)
    tf = text_fill or (accent[0], accent[1], accent[2], 255)
    d.text((pad_x - bbox[0], pad_y - bbox[1]), text, font=fnt, fill=tf)
    return im

def glass_card(title, sub, accent, tf, sf, pad_x=30, pad_y=24):
    tw = tf.getlength(title); sw = sf.getlength(sub) if sub else 0
    a1, d1 = tf.getmetrics(); a2, d2 = sf.getmetrics()
    w = int(max(tw, sw) + pad_x * 2 + 22)
    h = int(pad_y * 2 + a1 + d1 + ((a2 + d2 + 10) if sub else 0))
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0)); d = ImageDraw.Draw(im)
    d.rounded_rectangle([0, 0, w - 1, h - 1], radius=32, fill=(14, 20, 34, 218), outline=(255, 255, 255, 120), width=2)
    d.rounded_rectangle([pad_x - 10, pad_y + 2, pad_x - 4, h - pad_y - 2], radius=3, fill=(accent[0], accent[1], accent[2], 255))
    d.text((pad_x + 14, pad_y), title, font=tf, fill=(255, 255, 255, 255))
    if sub:
        d.text((pad_x + 14, pad_y + a1 + d1 + 10), sub, font=sf, fill=(226, 232, 240, 235))
    return im

def make_bg(c1, c2, glows=(), decor=True, accent=(255, 255, 255)):
    yy = np.linspace(0, 1, H, dtype=np.float32)[:, None]
    xx = np.linspace(0, 1, W, dtype=np.float32)[None, :]
    t = np.clip(0.55 * yy + 0.45 * xx, 0, 1)[..., None]
    a1 = np.array(c1, dtype=np.float32)[None, None, :]; a2 = np.array(c2, dtype=np.float32)[None, None, :]
    arr = a1 + (a2 - a1) * t
    for (gx, gy, rad, color, strength) in glows:
        d2 = ((xx - gx) * W / rad) ** 2 + ((yy - gy) * H / rad) ** 2
        g = np.exp(-d2 * 1.6) * strength
        arr = arr * (1 - g[..., None]) + np.array(color, dtype=np.float32)[None, None, :] * g[..., None]
    im = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
    if decor:
        # 柔光斑块
        layer = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(layer)
        d.ellipse([W - 760, -260, W + 300, 520], fill=(accent[0], accent[1], accent[2], 26))
        d.ellipse([-320, H - 520, 520, H + 260], fill=(accent[0], accent[1], accent[2], 18))
        layer = layer.filter(ImageFilter.GaussianBlur(120))
        im.alpha_composite(layer)
        # 点阵
        dots = Image.new("RGBA", (W, H), (0, 0, 0, 0)); dd = ImageDraw.Draw(dots)
        for y in range(54, H, 58):
            for x in range(58, W, 58):
                dd.ellipse([x - 1, y - 1, x + 1, y + 1], fill=(255, 255, 255, 16))
        im.alpha_composite(dots)
        # 细网格斜线光带
        band = Image.new("RGBA", (W, H), (0, 0, 0, 0)); db = ImageDraw.Draw(band)
        db.polygon([(W * 0.52, 0), (W * 0.70, 0), (W * 0.46, H), (W * 0.28, H)], fill=(255, 255, 255, 7))
        im.alpha_composite(band)
    return im

def rounded_mask(size, radius):
    m = Image.new("L", size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size[0] - 1, size[1] - 1], radius=radius, fill=255)
    return m

def make_phone(path, height, tilt=0.0, bezel=13, outer_r=68, inner_r=54, shadow=True, border=(110, 125, 160, 120)):
    shot = Image.open(path).convert("RGB")
    sw = int(round(height * shot.width / shot.height))
    screen = shot.resize((sw, height), Image.LANCZOS)
    sw_, sh_ = sw + bezel * 2, height + bezel * 2
    pad = 92 if shadow else 10
    canvas = Image.new("RGBA", (sw_ + pad * 2, sh_ + pad * 2), (0, 0, 0, 0))
    if shadow:
        sl = Image.new("RGBA", canvas.size, (0, 0, 0, 0)); d = ImageDraw.Draw(sl)
        d.rounded_rectangle([pad + 8, pad + 40, pad + sw_ - 8, pad + sh_ + 40], radius=outer_r, fill=(0, 0, 0, 175))
        sl = sl.filter(ImageFilter.GaussianBlur(38)); canvas.alpha_composite(sl)
    body = Image.new("RGBA", (sw_, sh_), (0, 0, 0, 0)); d = ImageDraw.Draw(body)
    d.rounded_rectangle([0, 0, sw_ - 1, sh_ - 1], radius=outer_r, fill=(12, 15, 24, 255))
    # 侧键
    d.rounded_rectangle([sw_ - 3, int(sh_ * 0.20), sw_ + 5, int(sh_ * 0.30)], radius=4, fill=(40, 46, 62, 255))
    d.rounded_rectangle([-5, int(sh_ * 0.17), 3, int(sh_ * 0.24)], radius=4, fill=(40, 46, 62, 255))
    d.rounded_rectangle([1, 1, sw_ - 2, sh_ - 2], radius=outer_r - 1, outline=border, width=2)
    sm = rounded_mask((sw, height), inner_r)
    body.paste(screen, (bezel, bezel), sm)
    d = ImageDraw.Draw(body)
    # 屏幕顶部挖孔
    cx = sw_ // 2; cy = bezel + 24
    d.ellipse([cx - 12, cy - 12, cx + 12, cy + 12], fill=(5, 7, 13, 255))
    canvas.alpha_composite(body, (pad, pad))
    if abs(tilt) > 0.01:
        canvas = canvas.rotate(tilt, resample=Image.BICUBIC, expand=True)
    return canvas

# ---------------------------------------------------------------- 音频时间线
LEAD = [0.85, 0.75, 0.75, 0.75, 0.75, 0.65]
TAIL = [0.85, 0.85, 0.85, 0.85, 0.85, 1.35]

def wav_dur(path):
    w = wave.open(path, "rb"); d = w.getnframes() / w.getframerate(); w.close(); return d

def timeline():
    durs = []; starts = []; acc = 0.0
    for i in range(6):
        vd = wav_dur(os.path.join(VOICE, "s%d.wav" % (i + 1)))
        d = LEAD[i] + vd + TAIL[i]
        starts.append(acc); durs.append(d); acc += d
    return starts, durs, acc

# ---------------------------------------------------------------- 场景
class Slide:
    """左文右机的主视觉场景。"""
    def __init__(self, idx, total, dur, kicker, t1, t2, accent, bg, glows, feats,
                 main=None, back=None, chips=(), skins=None):
        self.idx, self.total, self.dur = idx, total, dur
        self.accent = accent
        self.bg = make_bg(bg[0], bg[1], glows, accent=accent)
        self.kicker = pill_sprite(kicker, font(F_B, 34), accent, pad_x=30, pad_y=14)
        self.t1 = text_sprite(t1, font(F_B, 126), (255, 255, 255, 255), shadow=(0, 10, 14, 150))
        self.t2 = text_sprite(t2, font(F_B, 112), (accent[0], accent[1], accent[2], 255), shadow=(0, 10, 14, 150))
        ft = font(F_B, 42); fs = font(F_R, 30)
        self.feats = []
        for (title, sub) in feats:
            self.feats.append((text_sprite(title, ft, (255, 255, 255, 255), shadow=(0, 4, 6, 120)),
                               text_sprite(sub, fs, (214, 224, 238, 255), shadow=None)))
        self.main = make_phone(os.path.join(SHOTS, main[0]), main[1], tilt=main[2]) if main else None
        self.main_c = main[3] if main else (1460, 540)
        self.back = make_phone(os.path.join(SHOTS, back[0]), back[1], tilt=back[2]) if back else None
        self.back_c = back[3] if back else (1120, 590)
        self.chips = []
        ctf = font(F_B, 32); csf = font(F_R, 25)
        for (title, sub, cx, cy, phase) in chips:
            self.chips.append((glass_card(title, sub, accent, ctf, csf), cx, cy, phase))
        self.skins = None
        if skins:
            self.skins = []
            for (name, fn) in skins:
                spr = make_phone(os.path.join(SHOTS, fn), 690, tilt=-4)
                lab = pill_sprite(name, font(F_B, 32), accent, pad_x=26, pad_y=12, fill_a=70, outline_a=190)
                self.skins.append((spr, lab))
        self.wm = text_sprite("PTU · PTU Campus", font(F_R, 26), (255, 255, 255, 150), shadow=None)
        self.page = text_sprite("%02d / %02d" % (idx, total - 1), font(F_B, 26), (255, 255, 255, 170), shadow=None)

    def render(self, t):
        im = self.bg.copy()
        # 手机（右侧入场 + 悬浮）
        if self.back is not None:
            p = anim(t, 0.18, 1.0)
            a = clamp((t - 0.18) / 0.5)
            cx, cy = self.back_c
            cx += (1 - p) * 260
            cy += math.sin(t * 1.05 + 0.8) * 7 + 18
            blit_c(im, self.back, cx, cy, a * 0.96)
        if self.main is not None:
            p = anim(t, 0.0, 1.05)
            a = clamp(t / 0.5)
            cx, cy = self.main_c
            cx += (1 - p) * 460
            cy += math.sin(t * 1.15) * 8
            blit_c(im, self.main, cx, cy, a)
        # 皮肤轮播（场景 5）
        if self.skins:
            n = len(self.skins); interval = 2.05; fade = 0.42
            a_in = clamp((t - 0.25) / 0.6)
            cx, cy = 1150, 520 + math.sin(t * 1.05 + 0.8) * 7 + (1 - anim(t, 0.25, 0.9)) * 40
            k = int(max(0.0, t) / interval) % n
            frac = t - int(t / interval) * interval
            blit_c(im, self.skins[k][0], cx, cy, a_in)
            if frac > interval - fade:
                blit_c(im, self.skins[(k + 1) % n][0], cx, cy, a_in * (frac - (interval - fade)) / fade)
            la = anim(t, 0.8, 0.5)
            blit_c(im, self.skins[k][1], cx, 946, la)
            if frac > interval - fade:
                blit_c(im, self.skins[(k + 1) % n][1], cx, 946, la * (frac - (interval - fade)) / fade)
        # 悬浮玻璃卡
        for (spr, cx, cy, phase) in self.chips:
            p = anim(t, 0.75 + phase, 0.6)
            if p <= 0:
                continue
            y = cy + math.sin(t * 1.3 + phase * 3) * 9 + (1 - p) * 26
            blit(im, spr, cx - spr.width + 20 + (1 - p) * 46, y, clamp((t - 0.75 - phase) / 0.4))
        # 文案
        x0 = 132
        a = anim(t, 0.0, 0.45)
        blit(im, self.kicker, x0 - 10, 190 + (1 - a) * 16, a)
        a = anim(t, 0.12, 0.55)
        blit(im, self.t1, x0 - 10, 268 + (1 - a) * 34, a)
        a = anim(t, 0.26, 0.55)
        blit(im, self.t2, x0 - 10, 418 + (1 - a) * 34, a)
        # 分隔光条
        p = anim(t, 0.42, 0.6)
        ov = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(ov)
        d.rounded_rectangle([x0 + 4, 580, x0 + 4 + int(120 * p), 586], radius=3, fill=(self.accent[0], self.accent[1], self.accent[2], 220))
        im.alpha_composite(ov)
        for i, (ts, ss) in enumerate(self.feats):
            t0 = 0.55 + i * 0.17
            a = anim(t, t0, 0.5)
            if a <= 0:
                continue
            dx = (1 - a) * -34
            y = 622 + i * 122
            bar = Image.new("RGBA", (10, 74), (0, 0, 0, 0))
            ImageDraw.Draw(bar).rounded_rectangle([0, 0, 7, 73], radius=4, fill=(self.accent[0], self.accent[1], self.accent[2], 255))
            blit(im, bar, x0 + 2 + dx, y + 6, a)
            blit(im, ts, x0 + 34 + dx, y - 10, a)
            blit(im, ss, x0 + 34 + dx, y + 60, a)
        # 页脚
        blit(im, self.wm, 88, H - 92, 0.9)
        blit(im, self.page, W - 88 - self.page.width, H - 92, 0.9)
        return im

class Intro:
    idx, total = 1, 5
    def __init__(self, dur):
        self.dur = dur
        accent = (96, 165, 250)
        self.accent = accent
        self.bg = make_bg((7, 14, 36), (13, 40, 96), [(0.72, 0.30, 720, (59, 130, 246), 0.42), (0.20, 0.95, 640, (34, 211, 238), 0.20)], accent=(96, 165, 250))
        self.back = make_phone(os.path.join(SHOTS, "skin_dusk_home.png"), 770, tilt=7)
        self.main = make_phone(os.path.join(SHOTS, "final_home.png"), 900, tilt=-3)
        # 品牌标
        self.mark = self._mark(132)
        self.t_a = text_sprite("莆院", font(F_B, 176), (255, 255, 255, 255), shadow=(0, 12, 16, 150))
        self.t_b = text_sprite("助手", font(F_B, 176), (147, 197, 253, 255), shadow=(0, 12, 16, 150))
        self.sub1 = text_sprite("PTU CAMPUS", font(F_B, 40), (147, 197, 253, 255), shadow=None)
        self.sub2 = text_sprite("莆田学院校园生活一站式应用", font(F_B, 50), (235, 244, 255, 255), shadow=(0, 6, 8, 120))
        self.chips = []
        cf = font(F_B, 30)
        for i, s in enumerate(["原生 Kotlin + Compose", "五套皮肤", "桌面小组件", "开源 MIT"]):
            self.chips.append(pill_sprite(s, cf, accent, pad_x=26, pad_y=13, fill_a=46, outline_a=170, text_fill=(219, 234, 254, 255)))
        self.wm = text_sprite("PTU · PTU Campus", font(F_R, 26), (255, 255, 255, 150), shadow=None)
        self.page = text_sprite("01 / 05", font(F_B, 26), (255, 255, 255, 170), shadow=None)

    def _mark(self, size):
        m = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        grad = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        px = grad.load()
        for y in range(size):
            for x in range(size):
                f = (x + y) / (2.0 * size)
                r = int(59 + (99 - 59) * f); g = int(130 + (102 - 130) * f); b = int(246 + (241 - 246) * f)
                px[x, y] = (r, g, b, 255)
        mask = rounded_mask((size, size), size // 4)
        m.paste(grad, (0, 0), mask)
        d = ImageDraw.Draw(m)
        f = font(F_B, int(size * 0.62))
        txt = "莆"
        bb = d.textbbox((0, 0), txt, font=f)
        d.text(((size - (bb[2] - bb[0])) / 2 - bb[0], (size - (bb[3] - bb[1])) / 2 - bb[1]), txt, font=f, fill=(255, 255, 255, 255))
        # 高光边
        d.rounded_rectangle([1, 1, size - 2, size - 2], radius=size // 4, outline=(255, 255, 255, 70), width=2)
        return m

    def render(self, t):
        im = self.bg.copy()
        # 右侧手机
        p = anim(t, 0.15, 1.1)
        blit_c(im, self.back, 1215 + (1 - p) * 420, 475 + math.sin(t * 1.0 + 0.9) * 8 + 16, clamp((t - 0.15) / 0.55) * 0.97)
        p = anim(t, 0.0, 1.15)
        blit_c(im, self.main, 1500 + (1 - p) * 560, 520 + math.sin(t * 1.15) * 9, clamp(t / 0.55))
        # 左侧文案
        x0 = 132
        a = anim(t, 0.05, 0.5)
        blit(im, self.mark, x0, 170 + (1 - a) * 18, a)
        # 标题两色
        a = anim(t, 0.22, 0.6)
        dy = (1 - a) * 40
        adv = font(F_B, 176).getlength("莆院")
        blit(im, self.t_a, x0 - 10, 322 + dy, a)
        blit(im, self.t_b, x0 - 10 + adv, 322 + dy, a)
        a = anim(t, 0.45, 0.55)
        blit(im, self.sub1, x0 - 4, 590 + (1 - a) * 20, a)
        # 副标题下方短光条
        ov = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(ov)
        p = anim(t, 0.5, 0.6)
        d.rounded_rectangle([x0 + 4, 648, x0 + 4 + int(74 * p), 654], radius=3, fill=(96, 165, 250, 230))
        im.alpha_composite(ov)
        a = anim(t, 0.62, 0.55)
        blit(im, self.sub2, x0 - 6, 682 + (1 - a) * 24, a)
        for i, spr in enumerate(self.chips):
            t0 = 0.86 + i * 0.11
            a = anim(t, t0, 0.5)
            col = i % 2; row = i // 2
            blit(im, spr, x0 + col * 300, 800 + row * 72 + (1 - a) * 18, a)
        blit(im, self.wm, 88, H - 92, 0.9)
        blit(im, self.page, W - 88 - self.page.width, H - 92, 0.9)
        return im

class Outro:
    def __init__(self, dur):
        self.dur = dur
        accent = (165, 180, 252)
        self.accent = accent
        self.bg = make_bg((6, 10, 28), (22, 22, 74), [(0.50, 0.30, 760, (79, 70, 229), 0.42), (0.15, 0.85, 560, (34, 211, 238), 0.16), (0.86, 0.82, 560, (168, 85, 247), 0.20)], accent=(129, 140, 248))
        self.mark = Intro._mark(None, 172)
        f = font(F_B, 164)
        self.t_a = text_sprite("莆院", f, (255, 255, 255, 255), shadow=(0, 12, 16, 150))
        self.t_b = text_sprite("助手", f, (165, 180, 252, 255), shadow=(0, 12, 16, 150))
        self.adv = f.getlength("莆院")
        self.sub = text_sprite("PTU CAMPUS  ·  让校园生活更简单", font(F_B, 46), (219, 234, 254, 255), shadow=(0, 6, 8, 120))
        self.chips = []
        cf = font(F_B, 30)
        for s in ["原生 Android", "Jetpack Compose", "MIT License"]:
            self.chips.append(pill_sprite(s, cf, accent, pad_x=28, pad_y=13, fill_a=46, outline_a=170, text_fill=(224, 231, 255, 255)))
        self.wm = text_sprite("PTU · PTU Campus", font(F_R, 26), (255, 255, 255, 150), shadow=None)

    def render(self, t):
        im = self.bg.copy()
        a = anim(t, 0.0, 0.5)
        blit_c(im, self.mark, W / 2, 288 + (1 - a) * 16, a)
        a = anim(t, 0.12, 0.6)
        dy = (1 - a) * 36
        total_w = self.adv + font(F_B, 164).getlength("助手")
        x0 = (W - total_w) / 2
        blit(im, self.t_a, x0 - 10, 402 + dy, a)
        blit(im, self.t_b, x0 - 10 + self.adv, 402 + dy, a)
        a = anim(t, 0.32, 0.55)
        blit_c(im, self.sub, W / 2, 690 + (1 - a) * 22, a)
        widths = [c.width for c in self.chips]
        gap = 18
        cx = (W - (sum(widths) + gap * (len(widths) - 1))) / 2
        for i, spr in enumerate(self.chips):
            t0 = 0.5 + i * 0.12
            a = anim(t, t0, 0.5)
            blit(im, spr, cx, 780 + (1 - a) * 18, a)
            cx += spr.width + gap
        blit_c(im, self.wm, W / 2, H - 62, 0.85)
        return im

# ---------------------------------------------------------------- 旁白与配乐
def read_wav(path):
    w = wave.open(path, "rb")
    n = w.getnframes(); sr = w.getframerate(); ch = w.getnchannels()
    data = np.frombuffer(w.readframes(n), dtype=np.int16).astype(np.float32) / 32768.0
    w.close()
    if ch > 1:
        data = data.reshape(-1, ch).mean(axis=1)
    return data, sr

def build_audio(starts, durs, total):
    N = int(total * SR) + SR
    music = np.zeros((N, 2), dtype=np.float32)
    chords = [
        ([220.00, 261.63, 329.63, 493.88], 110.00),
        ([174.61, 220.00, 261.63, 329.63], 87.31),
        ([196.00, 246.94, 293.66, 392.00], 98.00),
        ([164.81, 196.00, 246.94, 329.63], 82.41),
        ([146.83, 220.00, 261.63, 329.63, 392.00], 73.42),
        ([220.00, 277.18, 329.63, 440.00, 554.37], 110.00),
    ]
    rng = np.random.default_rng(7)
    for i, (st, du) in enumerate(zip(starts, durs)):
        tones, bass = chords[i]
        n0 = int(st * SR); n = int(du * SR)
        tt = np.arange(n, dtype=np.float32) / SR
        # 包络
        env = np.minimum(1.0, tt / 0.9) * np.minimum(1.0, (du - tt) / 0.6)
        env = np.clip(env, 0, 1)
        pad = np.zeros(n, dtype=np.float32)
        for k, f in enumerate(tones):
            det = 1.0 + (k - 1.5) * 0.0016
            lfo = 1.0 + 0.12 * np.sin(2 * np.pi * (0.11 + 0.03 * k) * tt + k)
            pad += (np.sin(2 * np.pi * f * det * tt + k * 0.7) + 0.35 * np.sin(2 * np.pi * 2 * f * det * tt + k * 1.3)) * lfo / len(tones)
        pad = pad * env * 0.085
        # 低音
        sub = np.sin(2 * np.pi * bass * tt) * env * (0.075 + 0.02 * np.sin(2 * np.pi * 0.25 * tt))
        # 琶音
        arp = np.zeros(n, dtype=np.float32)
        step = 0.3125
        seq = [tones[0] * 2, tones[1] * 2, tones[2] * 2, tones[3] * 2, tones[2] * 2, tones[1] * 2]
        k = 0; pos = 0.0
        while pos < du - 0.1:
            f = seq[k % len(seq)]
            ln = min(1.1, du - pos)
            tl = np.arange(int(ln * SR), dtype=np.float32) / SR
            tone = (np.sin(2 * np.pi * f * tl) + 0.28 * np.sin(2 * np.pi * 2 * f * tl) * np.exp(-tl * 9)) * np.exp(-tl * 5.2) * (1 - np.exp(-tl * 400))
            s0 = int(pos * SR); s1 = min(n, s0 + len(tone))
            arp[s0:s1] += tone[: s1 - s0] * 0.055 * (0.8 if k % 2 else 1.0)
            pos += step * (1.0 if k % 4 != 3 else 1.0); k += 1
        # 声像：pad/sub 居中，arp 轻微左右摆动
        pL = pad + sub; pR = pad + sub
        music[n0:n0 + n, 0] += pL * 1.0
        music[n0:n0 + n, 1] += pR * 1.0
        # arp 立体声：按步交替
        arpL = arp * 0.95; arpR = arp * 0.95
        # 轻混响（两路延时）
        d1 = int(0.19 * SR); d2 = int(0.31 * SR)
        rev = np.zeros(n + d2 + 8, dtype=np.float32)
        rev[:n] += arp
        rev[d1:d1 + n] += arp * 0.36
        rev[d2:d2 + n] += arp * 0.22
        rev = rev[:n]
        music[n0:n0 + n, 0] += arpL * 0.7 + rev * 0.35
        music[n0:n0 + n, 1] += arpR * 0.5 + rev * 0.45
    # 旁白
    voice = np.zeros(N, dtype=np.float32)
    for i in range(6):
        data, sr = read_wav(os.path.join(VOICE, "s%d.wav" % (i + 1)))
        assert sr == SR, "voice sample rate must be 44100"
        s0 = int((starts[i] + LEAD[i]) * SR)
        voice[s0:s0 + len(data)] += data[: max(0, min(len(data), N - s0))]
    out = music * 0.82
    out[:, 0] += voice * 1.0
    out[:, 1] += voice * 1.0
    # 首尾淡入淡出
    fin = int(0.6 * SR); fout = int(1.4 * SR)
    out[:fin] *= np.linspace(0, 1, fin, dtype=np.float32)[:, None]
    out[-fout:] *= np.linspace(1, 0, fout, dtype=np.float32)[:, None]
    out = out[: int(total * SR)]
    peak = float(np.max(np.abs(out)))
    if peak > 0.98:
        out = out * (0.98 / peak)
    pcm = (np.clip(out, -1, 1) * 32767.0).astype(np.int16)
    path = os.path.join(ROOT, "promo", "mix.wav")
    w = wave.open(path, "wb"); w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR)
    w.writeframes(pcm.tobytes()); w.close()
    return path, peak

# ---------------------------------------------------------------- 场景装配
def build_scenes(durs):
    scenes = []
    scenes.append(Intro(durs[0]))
    scenes.append(Slide(2, 6, durs[1], "01 · 学习", "课表作业", "一屏掌握", (147, 197, 253),
                        ((7, 20, 48), (16, 50, 118)), [(0.70, 0.32, 720, (59, 130, 246), 0.40), (0.16, 0.92, 620, (56, 189, 248), 0.16)],
                        [("正方教务 · 自动同步", "单双周、散周、考试、实践课、空教室"),
                         ("学习通 · 作业与考试", "截止时间本地缓存，增量刷新不漏交"),
                         ("到期提醒", "作业与开考前 1 小时通知，点击直达")],
                        main=("course_new.png", 860, 2.0, (1470, 540)), back=("final_home.png", 720, -6.0, (1120, 600))))
    scenes.append(Slide(3, 6, durs[2], "02 · 快递", "全平台包裹", "自动到驿站", (94, 234, 212),
                        ((4, 24, 32), (8, 66, 86)), [(0.72, 0.30, 720, (20, 184, 166), 0.42), (0.18, 0.92, 620, (45, 212, 191), 0.16)],
                        [("快递 100 · 账号同步", "短信登录，一次拉取淘宝、拼多多、京东、顺丰包裹"),
                         ("轨迹自动判「待取件」", "到驿站、菜鸟、丰巢即提醒，取件码全屏条码"),
                         ("按驿站聚合", "平台筛选、单号搜索、标记已取、桌面小组件")],
                        main=("express_new.png", 870, 2.0, (1450, 545)),
                        chips=[("待取件 · 菜鸟驿站", "到驿站自动判定，取件码亮屏出示", 1700, 900, 0.0)]))
    scenes.append(Slide(4, 6, durs[3], "03 · 校园生活", "水电余量", "校园网自动连", (110, 231, 183),
                        ((4, 22, 20), (8, 60, 54)), [(0.72, 0.30, 720, (5, 150, 105), 0.42), (0.16, 0.92, 620, (52, 211, 153), 0.16)],
                        [("完美校园 · 智能水电", "电费水费余额、今日用量、逐日明细、充值记录"),
                         ("校园网自动认证", "未联网时自动发现 Captive Portal 并提交认证"),
                         ("前台守护 + 周期重连", "网络变化即触发，账号密码 Keystore 加密")],
                        main=("life1.png", 870, -2.0, (1455, 545)),
                        chips=[("完美校园 · 智能水电", "短信登录一次，电费水费全同步", 1700, 900, 0.0),
                               ("Captive Portal", "自动发现认证页 · 自动提交", 1700, 250, 0.3)]))
    scenes.append(Slide(5, 6, durs[4], "04 · 同步与个性化", "实时同步", "五套皮肤随心换", (196, 181, 253),
                        ((18, 10, 42), (52, 26, 104)), [(0.72, 0.30, 720, (109, 40, 217), 0.42), (0.16, 0.92, 620, (167, 139, 250), 0.18)],
                        [("前台实时同步 · 后台周期刷新", "60 秒一轮，JobScheduler 1–12 小时可调"),
                         ("6 款桌面小组件 + 到期提醒", "课表、明日预告、下节提醒、取件码快捷条"),
                         ("五套皮肤 · 自定义头像壁纸", "晴空蓝、樱粉、水墨书香、暮光紫、学院红")],
                        main=("home_custom_wall.png", 850, 2.0, (1560, 540)),
                        skins=[("樱粉", "skin_sakura_home.png"), ("暮光紫", "skin_dusk_home.png"), ("学院红", "skin_campus_home.png"),
                               ("水墨书香 · 深色", "skin_ink_dark_home.png"), ("晴空蓝", "final_home.png")]))
    scenes.append(Outro(durs[5]))
    return scenes

# ---------------------------------------------------------------- 主流程
def main():
    starts, durs, total = timeline()
    print("timeline:", [round(x, 2) for x in durs], "total", round(total, 2), "s")
    os.makedirs(OUT_DIR, exist_ok=True)
    scenes = build_scenes(durs)

    # ---- 音频
    mix_path, peak = build_audio(starts, durs, total)
    print("audio mixed, peak", round(peak, 3))

    # ---- 渲染视频
    video_only = os.path.join(ROOT, "promo", "video_only.mp4")
    nframes = int(round(total * FPS))
    cmd = ["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", "%dx%d" % (W, H),
           "-r", str(FPS), "-i", "-", "-an", "-c:v", "libx264", "-preset", "medium", "-crf", "19",
           "-pix_fmt", "yuv420p", "-movflags", "+faststart", video_only]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    FADE = 0.5
    preview_times = [1.5, 6.0, 11.0, starts[1] + 4.5, starts[1] + 10.0, starts[2] + 5.0, starts[2] + 10.5,
                     starts[3] + 5.0, starts[4] + 4.0, starts[4] + 9.5, starts[5] + 2.2]
    preview_set = {}
    for pt in preview_times:
        preview_set.setdefault(int(round(pt * FPS)), pt)
    t_start = time.time()
    for f in range(nframes):
        tg = f / FPS
        # 当前场景
        idx = len(scenes) - 1
        for i in range(len(scenes)):
            if starts[i] <= tg < starts[i] + durs[i]:
                idx = i; break
        sc = scenes[idx]
        local = tg - starts[idx]
        img = sc.render(local)
        # 场景末尾交叉淡化
        if idx < len(scenes) - 1 and local > durs[idx] - FADE:
            w = (local - (durs[idx] - FADE)) / FADE
            nxt = scenes[idx + 1].render(max(0.0, tg - starts[idx + 1]))
            img = Image.blend(img, nxt, clamp(w))
        # 进度条
        ov = Image.new("RGBA", (W, H), (0, 0, 0, 0)); d = ImageDraw.Draw(ov)
        d.rounded_rectangle([88, H - 40, W - 88, H - 34], radius=3, fill=(255, 255, 255, 34))
        acc = scenes[idx].accent if hasattr(scenes[idx], "accent") else (147, 197, 253)
        bw = max(8, int((W - 176) * clamp(tg / total)))
        d.rounded_rectangle([88, H - 40, 88 + bw, H - 34], radius=3, fill=(acc[0], acc[1], acc[2], 235))
        img.alpha_composite(ov)
        # 首尾黑场
        if tg < 0.35:
            img = Image.blend(Image.new("RGBA", (W, H), (0, 0, 0, 255)), img, ease_out(tg / 0.35))
        if tg > total - 0.85:
            img = Image.blend(img, Image.new("RGBA", (W, H), (0, 0, 0, 255)), ease_io((tg - (total - 0.85)) / 0.85))
        if f in preview_set:
            img.convert("RGB").save(os.path.join(ROOT, "promo", "preview_%05.1f.png" % tg))
        proc.stdin.write(img.convert("RGB").tobytes())
        if f % 300 == 0:
            print("frame", f, "/", nframes, "elapsed", round(time.time() - t_start, 1), "s", flush=True)
    proc.stdin.close()
    rc = proc.wait()
    print("ffmpeg video rc", rc, "elapsed", round(time.time() - t_start, 1), "s")
    if rc != 0:
        sys.exit(rc)
    final = os.path.join(OUT_DIR, "PTU-Campus-promo.mp4")
    mux = ["ffmpeg", "-y", "-loglevel", "error", "-i", video_only, "-i", mix_path, "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
           "-t", "%.3f" % total, "-movflags", "+faststart", final]
    r = subprocess.run(mux)
    print("mux rc", r.returncode, "->", final)

if __name__ == "__main__":
    main()
