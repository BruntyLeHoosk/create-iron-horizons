"""Render Create: Iron Horizons artwork with Python 3, Pillow 10.4+ (WebP) and NumPy.

colossus.webp is the 1446x482 crop at (0, 302) of the shader screenshot
stills2/tour-00-colossus-front.png, saved at WebP quality 97, method 6.
Run from the repository root with python3 docs/brand/render.py.
"""
from math import cos, sin, tau
from pathlib import Path

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
IMAGES = ROOT / 'docs/images'
LANCZOS = Image.Resampling.LANCZOS

# Original lettering on a 100-unit cap height. Second contours are counters.
LETTERS = {
    'I': [[(0,0),(58,0),(58,19),(42,19),(42,81),(58,81),(58,100),
           (0,100),(0,81),(16,81),(16,19),(0,19)]],
    'R': [[(0,0),(63,0),(78,15),(78,51),(64,65),(81,100),(52,100),
           (37,67),(26,67),(26,100),(0,100)],
          [(26,20),(48,20),(52,24),(52,43),(48,47),(26,47)]],
    'O': [[(16,0),(64,0),(80,16),(80,84),(64,100),(16,100),(0,84),(0,16)],
          [(31,21),(49,21),(54,26),(54,74),(49,79),(31,79),(26,74),(26,26)]],
    'N': [[(0,0),(25,0),(58,56),(58,0),(82,0),(82,100),(57,100),
           (24,44),(24,100),(0,100)]],
    'H': [[(0,0),(26,0),(26,39),(54,39),(54,0),(80,0),(80,100),
           (54,100),(54,61),(26,61),(26,100),(0,100)]],
    'Z': [[(0,0),(74,0),(74,19),(31,79),(74,79),(74,100),(0,100),
           (0,81),(43,21),(0,21)]],
    'S': [[(15,0),(62,0),(76,14),(76,31),(51,31),(51,24),(47,20),
           (29,20),(25,24),(25,34),(29,38),(62,43),(77,58),(77,85),
           (62,100),(15,100),(0,85),(0,68),(25,68),(25,76),(29,80),
           (48,80),(52,76),(52,65),(48,61),(15,56),(0,41),(0,15)]],
}


def lettering(word, width, height, gap=10):
    mask = Image.new('L', (width * 3, height * 3))
    draw = ImageDraw.Draw(mask)
    advances = [max(x for x, _ in LETTERS[c][0]) + gap for c in word]
    scale = mask.width / (sum(advances) - gap)
    cursor = 0
    for char, advance in zip(word, advances):
        for i, contour in enumerate(LETTERS[char]):
            draw.polygon([((cursor+x)*scale, y*mask.height/100) for x,y in contour],
                         fill=0 if i else 255)
        cursor += advance
    return mask.resize((width, height), LANCZOS)


def prefix():
    font = ImageFont.truetype(str(HERE / 'fonts/OpenSans-ExtraBold.ttf'), 200)
    mask = Image.new('L', (1300, 260))
    draw = ImageDraw.Draw(mask)
    x = 0
    for char in 'CREATE:':
        draw.text((x, 0), char, font=font, fill=255)
        x += round(font.getlength(char)) + 30
    return mask.crop(mask.getbbox()).resize((360, 61), LANCZOS)


def shift(mask, x, y):
    out = Image.new('L', mask.size)
    out.paste(mask, (x, y))
    return out


def rgb(pixels):
    return Image.fromarray(pixels.clip(0, 255).astype('uint8'))


def metal(size, colors):
    """Reflected bands and a fine horizontal grain on the raised faces."""
    w, h = size
    x = np.arange(w)[None, :]
    y = np.arange(h)[:, None]
    rng = np.random.default_rng(411)
    t = y / h + .045 * np.sin(.014*x) + .022 * np.cos(.04*x)
    color = np.stack([np.interp(t, [0,.45,.52,.99], channel)
                      for channel in zip(*colors)], axis=2)
    grain = rng.normal(0, 4, (h, w)) + rng.normal(0, 2, (h, 1))
    return rgb(color + grain[:, :, None])


BRASS = [(255,254,214),(255,222,140),(233,169,74),(255,215,119)]
COPPER = [(255,220,150),(255,172,89),(217,108,49),(246,149,68)]


def raised(canvas, face, center, top, colors, bevel=4, depth=10):
    """Build the dark keyline, relief and directional highlights locally."""
    pad = 32
    mask = Image.new('L', (face.width + 2*pad, face.height + 2*pad))
    mask.paste(face, (pad, pad))
    pos = (center - mask.width//2, top - pad)
    base = shift(mask, 0, depth)
    silhouette = ImageChops.lighter(mask, base)
    keyline = silhouette.filter(ImageFilter.MaxFilter(11))
    shadow = shift(keyline, 0, 8).filter(ImageFilter.GaussianBlur(8))
    canvas.paste('#080c12', pos, shadow)
    canvas.paste('#181317', pos, keyline)
    for offset in range(depth, 0, -1):
        color = '#6b301b' if offset > depth//2 else '#ad5628'
        canvas.paste(color, pos, shift(mask, 0, offset))
    canvas.paste(metal(face.size, colors), (pos[0]+pad, top), face)
    for dx, dy, color in [(bevel, bevel, '#fff3bb'),(-bevel,-bevel,'#a04c21'),
                          (0,1,'#ffffea'),(0,-1,'#562814')]:
        edge = ImageChops.subtract(mask, shift(mask, dx, dy))
        canvas.paste(color, pos, edge)


def scene():
    photo = Image.open(HERE / 'colossus.webp').convert('RGB').resize((1920,640), LANCZOS)
    y, x = np.mgrid[0:640, 0:1920]
    # Fade into blue-black iron behind the lettering, keeping the headlamp clear.
    vignette = .17*((x-1040)/1050)**2 + .24*((y-310)/350)**2
    fade = .82/(1+np.exp((x-874)/105))
    top = 1 / (1 + np.exp((y + .30*x - 431) / 17))
    top *= np.exp(-((x - 1000) / 370)**4)
    fade += (1-fade)*top
    light = ((1-vignette)*(1-fade))[:, :, None]
    pixels = (np.asarray(photo, float)-100)*1.09+100
    shade = [8,19,25] + np.exp(-((x-1310)/480)**2)[:, :, None] * [62,54,49]
    return rgb(pixels*light + shade*(1-light))


def banner():
    art = scene()
    cx = 496
    wings = Image.new('L', (812, 113))
    draw = ImageDraw.Draw(wings)
    for i in range(3):
        x, y = 27*i, 39*i
        points = [(x,y),(92,y),(92,y+24),(x+18,y+24)]
        draw.polygon(points, fill=255)
        draw.polygon([(811-u,v) for u,v in points], fill=255)
    raised(art, wings, cx, 217, COPPER, 3, 6)
    raised(art, prefix(), cx, 77, BRASS, 1, 4)
    raised(art, lettering('IRON', 584, 183), cx, 172, BRASS)
    raised(art, lettering('HORIZONS', 812, 147), cx, 393, COPPER)
    for x, y in [(222,189),(288,189),(222,337),(288,337),
                 (346,191),(346,336),(423,195),(433,336),(507,205),(603,205),
                 (507,322),(603,322),(665,191),(665,336),(767,191),(767,336)]:
        rivet(art, x, y)
    return art


def rivet(art, x, y):
    detail = Image.new('RGBA', (72, 72))
    draw = ImageDraw.Draw(detail)
    for dx, dy, r, color in [(0,1,7,'#fff3ba'), (0,0,7,'#9b521e'),
                             (0,0,5,'#c27a2d'), (-.5,-1,4.5,'#ffce67'),
                             (-1,-2,3,'#fff5cd')]:
        draw.circle((36+dx*4,36+dy*4),4*r,fill=color)
    detail = detail.resize((18,18), LANCZOS)
    art.paste(detail, (x-9,y-9), detail)


def icon():
    size = 512
    cx = size//2
    y, x = np.mgrid[-cx:cx, -cx:cx]
    d = np.hypot(x, y)
    art = rgb(np.array([37,53,60]) - (d/13 + y/38)[:,:,None])
    gear = Image.new('L', (size*3, size*3))
    draw = ImageDraw.Draw(gear)
    points = []
    for tooth in range(16):
        for offset, radius in [(-.36,203),(-.24,232),(.24,232),(.36,203)]:
            angle = tau*(tooth+offset)/16
            points.append((3*(cx+radius*cos(angle)),3*(cx+radius*sin(angle))))
    draw.polygon(points, fill=255)
    draw.circle((cx*3,cx*3), 174*3, fill=0)
    raised(art, gear.resize(art.size, LANCZOS), cx, -5, COPPER, 5, 9)
    raised(art, lettering('IH', 245, 180, 13), cx, 161, BRASS, 5, 10)
    for i in range(8):
        angle = tau*i/8
        rivet(art, round(cx+189*cos(angle)), round(cx-5+189*sin(angle)))
    return art


if __name__ == '__main__':
    IMAGES.mkdir(exist_ok=True)
    hero = banner()
    hero.save(IMAGES / 'hero.webp', quality=94, method=6)
    logo = hero.resize((960, 320), LANCZOS)
    # Round RGB channels independently to reduce PNG size without palette banding.
    logo = logo.point([3 * round(value / 3) for value in range(256)] * 3)
    logo.save(ROOT / 'src/main/resources/railgen.png', optimize=True)
    icon().save(IMAGES / 'icon.png', optimize=True)
