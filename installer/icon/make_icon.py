"""LiquidGboard app icon as adaptive-icon layers (108 dp canvas, drawn at 4x and downsampled).

Outputs (432x432, nodpi): background, foreground (glass keycap inside the 66 dp safe zone),
monochrome (for themed / tinted icon modes). Used by the installer app and, through the
installer's assets, as the patched keyboard's own launcher icon.
Run: python3 installer/icon/make_icon.py
"""
import os
from PIL import Image, ImageDraw, ImageFilter

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(HERE, '..', 'app')
S = 432           # 108 dp at xxxhdpi
K = 4             # supersampling
W = S * K


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(len(a)))


def background():
    top, bottom = (43, 71, 187), (99, 86, 150)
    im = Image.new('RGB', (S, S))
    px = im.load()
    for y in range(S):
        c = lerp(top, bottom, y / (S - 1))
        for x in range(S):
            px[x, y] = c
    # a soft light from the top left, like light through glass
    glow = Image.new('L', (S, S), 0)
    ImageDraw.Draw(glow).ellipse((-S * 0.35, -S * 0.45, S * 0.75, S * 0.55), fill=70)
    glow = glow.filter(ImageFilter.GaussianBlur(S * 0.12))
    im = Image.composite(Image.new('RGB', (S, S), (150, 170, 240)), im, glow)
    return im.convert('RGBA')


def keycap_box():
    w, h = 232 * K, 176 * K                     # ~58 x 44 dp: inside the 66 dp safe circle
    x0, y0 = (W - w) // 2, (W - h) // 2
    return x0, y0, x0 + w, y0 + h, 44 * K


def foreground():
    x0, y0, x1, y1, r = keycap_box()
    im = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    # soft shadow under the glass
    sh = Image.new('L', (W, W), 0)
    ImageDraw.Draw(sh).rounded_rectangle((x0, y0 + 14 * K, x1, y1 + 14 * K), r, fill=90)
    sh = sh.filter(ImageFilter.GaussianBlur(14 * K))
    im.paste(Image.new('RGBA', (W, W), (20, 24, 70, 255)), (0, 0), sh)
    # glass body: brighter at the top, clearer at the bottom
    mask = Image.new('L', (W, W), 0)
    ImageDraw.Draw(mask).rounded_rectangle((x0, y0, x1, y1), r, fill=255)
    body = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    bd = ImageDraw.Draw(body)
    for y in range(y0, y1):
        t = (y - y0) / (y1 - y0)
        bd.line((x0, y, x1, y), fill=(255, 255, 255, int(92 - 52 * t)))
    clear = Image.new('RGBA', (W, W), (0, 0, 0, 0))
    im = Image.alpha_composite(im, Image.composite(body, clear, mask))
    # inner highlight band along the top edge
    hl = Image.new('L', (W, W), 0)
    ImageDraw.Draw(hl).rounded_rectangle((x0 + 26 * K, y0 + 14 * K, x1 - 70 * K, y0 + 46 * K), 16 * K, fill=120)
    hl = hl.filter(ImageFilter.GaussianBlur(7 * K))
    hl = Image.composite(hl, Image.new('L', (W, W), 0), mask)
    im = Image.alpha_composite(im, Image.merge('RGBA', (Image.new('L', (W, W), 255),) * 3 + (hl,)))
    # rim: bright on top, softer below (light catching the glass edge)
    rim = Image.new('L', (W, W), 0)
    rd = ImageDraw.Draw(rim)
    rd.rounded_rectangle((x0, y0, x1, y1), r, outline=255, width=5 * K)
    grad = Image.new('L', (W, W), 0)
    gd = ImageDraw.Draw(grad)
    for y in range(y0, y1 + 1):
        t = (y - y0) / (y1 - y0)
        gd.line((0, y, W, y), fill=int(235 - 120 * t))
    rim = Image.composite(grad, Image.new('L', (W, W), 0), rim)
    im = Image.alpha_composite(im, Image.merge('RGBA', (Image.new('L', (W, W), 255),) * 3 + (rim,)))
    # the key press: a white dot
    cx, cy, dr = W // 2, (y0 + y1) // 2 + 6 * K, 27 * K
    dot = Image.new('L', (W, W), 0)
    ImageDraw.Draw(dot).ellipse((cx - dr, cy - dr, cx + dr, cy + dr), fill=245)
    im = Image.alpha_composite(im, Image.merge('RGBA', (Image.new('L', (W, W), 255),) * 3 + (dot,)))
    return im.resize((S, S), Image.LANCZOS)


def monochrome():
    x0, y0, x1, y1, r = keycap_box()
    a = Image.new('L', (W, W), 0)
    d = ImageDraw.Draw(a)
    d.rounded_rectangle((x0, y0, x1, y1), r, outline=255, width=14 * K)
    cx, cy, dr = W // 2, (y0 + y1) // 2 + 6 * K, 30 * K
    d.ellipse((cx - dr, cy - dr, cx + dr, cy + dr), fill=255)
    a = a.resize((S, S), Image.LANCZOS)
    return Image.merge('RGBA', (Image.new('L', (S, S), 255),) * 3 + (a,))


def legacy(bg, fg):
    """Pre-adaptive fallback: layers flattened into a rounded square."""
    full = Image.alpha_composite(bg, fg)
    # adaptive canvas shows the middle 72 of 108 dp
    c = int(S * 18 / 108)
    full = full.crop((c, c, S - c, S - c)).resize((192, 192), Image.LANCZOS)
    m = Image.new('L', (192 * 4, 192 * 4), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, 192 * 4 - 1, 192 * 4 - 1), 44 * 4, fill=255)
    m = m.resize((192, 192), Image.LANCZOS)
    out = Image.new('RGBA', (192, 192), (0, 0, 0, 0))
    out.paste(full, (0, 0), m)
    return out


def main():
    bg, fg, mono = background(), foreground(), monochrome()
    nod = os.path.join(APP, 'res', 'drawable-nodpi')
    ast = os.path.join(APP, 'assets', 'icon')
    os.makedirs(nod, exist_ok=True)
    os.makedirs(ast, exist_ok=True)
    for name, im in (('bg', bg), ('fg', fg), ('mono', mono)):
        im.save(os.path.join(nod, 'ic_lgb_%s.png' % name), optimize=True)
        im.save(os.path.join(ast, '%s.png' % name), optimize=True)
    legacy(bg, fg).save(os.path.join(APP, 'res', 'mipmap-xxxhdpi', 'ic_launcher.png'), optimize=True)
    # the keyboard app: same keycap on a clear background, so the launcher's own surface (MagicOS's
    # glass tile) is its background and it reads apart from the installer's blue icon
    Image.new('RGBA', (S, S), (0, 0, 0, 0)).save(os.path.join(ast, 'kb_bg.png'), optimize=True)
    # previews: circle and squircle masks, as launchers show it
    prev = Image.new('RGBA', (2 * 216 + 30, 216), (240, 240, 240, 255))
    full = Image.alpha_composite(bg, fg).resize((216, 216), Image.LANCZOS)
    c = int(216 * 18 / 108)
    for i, shape in enumerate(('circle', 'squircle')):
        m = Image.new('L', (216 * 4, 216 * 4), 0)
        box = (c * 4, c * 4, (216 - c) * 4, (216 - c) * 4)
        if shape == 'circle':
            ImageDraw.Draw(m).ellipse(box, fill=255)
        else:
            ImageDraw.Draw(m).rounded_rectangle(box, 60 * 4, fill=255)
        m = m.resize((216, 216), Image.LANCZOS)
        prev.paste(full, (i * 246, 0), m)
    prev.save(os.path.join(HERE, 'preview.png'))
    print('icon layers written')


if __name__ == '__main__':
    main()
