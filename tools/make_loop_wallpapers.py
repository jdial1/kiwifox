"""Looping live wallpapers for KiwiFox (Settings > Customize > Homepage wallpaper > Live wallpaper).

Converts the looping GIFs in tools/loop-src/ to animated WebP at a phone's width (1080 px, Lanczos, aspect
ratio kept), so the phone draws them 1:1, and prints each loop's top and bottom edge colors (the mean of the
outer rows over all frames: the per-channel median, so small bright spots such as lamps do not
lighten it; the mean for grainy loops in MEAN_EDGE). KiwiLiveWallpapers.kt fills the screen above and below the loop with those colors.

  python tools/make_loop_wallpapers.py [NAME ...]
"""
import os
import statistics
import sys
from pathlib import Path

from PIL import Image, ImageSequence

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "tools/loop-src"
OUT = ROOT / "kiwifox-src/mobile/android/fenix/app/src/main/assets/kiwifox/loops"
WIDTH = 1080
QUALITY = 80
# Lower quality for loops with fine grain, which compresses badly.
QUALITY_FOR = {"violet_cube": 40}
EDGE_ROWS = 3
# Grainy loops: the mean is the color the eye sees.
MEAN_EDGE = {"violet_cube"}


def mean(colors):
    n = len(colors)
    return tuple(round(sum(c[i] for c in colors) / n) for i in range(3))


def median(colors):
    return tuple(int(statistics.median(c[i] for c in colors)) for i in range(3))


def convert(src: Path):
    im = Image.open(src)
    size = (WIDTH, round(im.height * WIDTH / im.width))
    frames, durations, tops, bottoms = [], [], [], []
    for frame in ImageSequence.Iterator(im):
        rgb = frame.convert("RGB")
        w, h = rgb.size
        tops += list(rgb.crop((0, 0, w, EDGE_ROWS)).get_flattened_data())
        bottoms += list(rgb.crop((0, h - EDGE_ROWS, w, h)).get_flattened_data())
        frames.append(rgb.resize(size, Image.LANCZOS) if size != rgb.size else rgb)
        durations.append(frame.info.get("duration", im.info.get("duration", 50)) or 50)
    dest = OUT / f"{src.stem}.webp"
    frames[0].save(dest, save_all=True, append_images=frames[1:], duration=durations, loop=0,
                   quality=QUALITY_FOR.get(src.stem, QUALITY), method=5)
    edge = mean if src.stem in MEAN_EDGE else median
    top, bottom = edge(tops), edge(bottoms)
    hexc = lambda c: "0xFF%02X%02X%02X" % c
    print(f"{src.stem}: {im.size} x{len(frames)} -> {size}, {os.path.getsize(dest) / 1e6:.2f} MB, "
          f"top {hexc(top)} bottom {hexc(bottom)}")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    only = set(sys.argv[1:])
    for f in sorted(SRC.glob("*.gif")):
        if not only or f.stem in only:
            convert(f)


if __name__ == "__main__":
    main()
