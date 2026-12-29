#!/usr/bin/env python3
"""Draws all of Shadow Lamp's animated pixel art. Needs Pillow and numpy.

    python3 branding/make_art.py [output folder] [name ...]

Every scene is lit for real: light leaves the lamp, stops at whatever stands in the way, and a wall block opens when
its face goes dark. That is the same rule the mod uses.
"""
import math
import pathlib
import sys

import numpy as np
from PIL import GifImagePlugin, Image

BLOCK = 16
BAYER = np.array([[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]) / 16.0


def ramp(*colors):
    return np.array([[int(c[i:i + 2], 16) for i in (0, 2, 4)] for c in colors], dtype=np.uint8)


# Each material goes from unlit to fully lit.
BRICK = ramp('120e1a', '1a1526', '251d35', '352945', '4d3a55', '6f5160', '9a7466')
STONE = ramp('1b1723', '262033', '3a3148', '544863', '776680', 'a3907f', 'd9bd8c')
GRASS = ramp('15121c', '1e1a2a', '2d2a3b', '40414a', '5f6350', '8c8a5c', 'c4b873')
CLOTH = ramp('1d1230', '2c1a49', '432669', '5f378f', '8250b4', 'a974cf', 'd6a6e2')
SKIN = ramp('2a1a22', '412932', '6b4440', '996352', 'c48a68', 'e6b585', 'ffdcaa')
BOOT = ramp('0f0c16', '19131f', '2a1f2a', '40302f', '5c4537', '7d6043', 'a58154')
SLIME = ramp('0d1f1c', '14322a', '1f4f3b', '2f754c', '4fa35a', '86cf6c', 'c9f29a')
GOLD = ramp('2e1f16', '4a3019', '7a4e1f', 'b07a2a', 'dca63c', 'f7d264', 'fff3b0')
CASING = ramp('17131f', '221d2c', '322b3e', '463d57', '5f5476', '7f7299', 'a99bc4')
VOID = np.array([5, 4, 8], dtype=np.uint8)
RIM = [np.array(c, dtype=np.uint8) for c in ((58, 32, 92), (86, 46, 130), (120, 70, 168), (86, 46, 130))]
GLOW = ramp('b0713a', 'e8a94c', 'ffd36e', 'fff0b3', 'fffdf0')

HERO = ['''
....pppp....
...pppppp...
..ppppppp...
..pppsssp...
..ppseses...
..ppsssss...
...pppss....
..pppppp....
.pppppppp...
.pppppppgp..
.ppppppppp..
.pppppppsp..
.pppppppp...
.pppppppp...
.pppppppp...
..pppppppp..
..pppppppp..
..ppppppp...
''', '''
...bbb.bbb..
...bb...bb..
..bbb...bbb.
..bb.....bb.
..bbb....bbb
''', '''
....bbbbb...
....bbbb....
....bb.bb...
...bb...bb..
...bbb..bbb.
''', '''
....bbbb....
.....bbb....
.....bbb....
.....bb.....
.....bbb....
''', '''
....bbbbb...
....bbbb....
...bb.bbb...
...bb..bb...
...bbb..bbb.
''']
BLOB = ['''
................
................
....gggggggg....
..gggggggggggg..
.gggggggggggggg.
.ggggwkggggwkgg.
gggggkkggggkkggg
gggggggggggggggg
ggggggggkkgggggg
gggggggggggggggg
.gggggggggggggg.
''', '''
.....gggggg.....
...gggggggggg...
..gggggggggggg..
..gggggggggggg..
..ggwkgggggwkg..
..ggkkgggggkkg..
..gggggggggggg..
..gggggggkkggg..
..gggggggggggg..
..gggggggggggg..
...gggggggggg...
''']
MATERIAL = {'p': CLOTH, 's': SKIN, 'b': BOOT, 'g': GOLD}
LETTERS = {
    'S': '.######|##....|##....|.#####|....##|....##|######.', 'H': '##..##|##..##|##..##|######|##..##|##..##|##..##',
    'A': '.####.|##..##|##..##|######|##..##|##..##|##..##', 'D': '#####.|##..##|##..##|##..##|##..##|##..##|#####.',
    'O': '.####.|##..##|##..##|##..##|##..##|##..##|.####.', 'W': '##...##|##...##|##...##|##.#.##|#######|###.###|##...##',
    'L': '##....|##....|##....|##....|##....|##....|######', 'M': '##...##|###.###|#######|##.#.##|##...##|##...##|##...##',
    'P': '#####.|##..##|##..##|#####.|##....|##....|##....',
}


def sprite(text):
    rows = [r for r in text.strip('\n').split('\n')]
    width = max(map(len, rows))
    return [r.ljust(width, '.') for r in rows]


class Scene:
    """A side view. Shade everything by how much lamp light reaches it, then snap that to a few colors."""

    def __init__(self, width, height, floor):
        self.w, self.h, self.floor = width, height, floor
        self.y, self.x = np.mgrid[0:height, 0:width]
        self.dither = np.tile(BAYER, (height // 4 + 1, width // 4 + 1))[:height, :width]
        self.base = np.zeros((height, width, 3), dtype=np.uint8)
        self.begin(None)

    def begin(self, lamp, facing=0.0, power=1.0, ambient=0.10):
        """Starts a frame. The lamp is (x, y); facing is in radians, 0 is right and pi/2 is down."""
        self.lamp, self.facing, self.power, self.ambient = lamp, facing, power, ambient
        self.solid = np.zeros((self.h, self.w), dtype=bool)
        self.layers = []

    def put(self, mask, material, shade=0.0, glow=False):
        self.layers.append((mask, material, shade, glow))

    def box(self, x, y, w, h):
        return (self.x >= x) & (self.x < x + w) & (self.y >= y) & (self.y < y + h)

    def draw(self, rows, x, y, flip=False, material=None, casts=True):
        masks = {}
        for r, row in enumerate(rows):
            row = row[::-1] if flip else row
            for c, key in enumerate(row):
                px, py = int(x) + c, int(y) + r
                if key != '.' and 0 <= px < self.w and 0 <= py < self.h:
                    masks.setdefault(key, np.zeros((self.h, self.w), dtype=bool))[py, px] = True
        for key, mask in masks.items():
            if casts:
                self.solid |= mask
            if key == 'k' or key == 'e':
                self.put(mask, np.tile(VOID, (7, 1)))
            elif key == 'w':
                self.put(mask, GLOW[-3:], glow=True)
            else:
                self.put(mask, material if material is not None and key == 'g' else MATERIAL[key], shade=0.12)

    def light(self, spread=0.62, reach=260.0):
        """0 to 1 for every pixel: inside the cone, fading with distance, and not behind anything solid."""
        if self.lamp is None:
            return np.zeros((self.h, self.w))
        lx, ly = self.lamp
        dx, dy = self.x + 0.5 - lx, self.y + 0.5 - ly
        along = dx * math.cos(self.facing) + dy * math.sin(self.facing)
        across = np.abs(-dx * math.sin(self.facing) + dy * math.cos(self.facing))
        edge = np.clip((spread * along + 3 - across) / 5.0, 0, 1) * (along > 0)
        fade = np.clip(1.0 - np.hypot(dx, dy) / reach, 0, 1) ** 0.8
        lit = np.ones((self.h, self.w), dtype=bool)
        steps = int(max(self.w, self.h) * 0.9)
        for i in range(2, steps):
            t = i / steps
            sx = np.clip((lx + dx * t).astype(int), 0, self.w - 1)
            sy = np.clip((ly + dy * t).astype(int), 0, self.h - 1)
            # Something never shades itself: only count what is clearly in front of this pixel.
            lit &= ~(self.solid[sy, sx] & (np.hypot(dx * (1 - t), dy * (1 - t)) > 9))
        self.lit = lit
        return edge * fade * lit * self.power

    def is_dark(self, x, y):
        """Whether something stands between the lamp and this point."""
        lx, ly = self.lamp
        for i in range(1, 160):
            t = i / 160
            px, py = int(lx + (x - lx) * t), int(ly + (y - ly) * t)
            if 0 <= px < self.w and 0 <= py < self.h and self.solid[py, px]:
                return True
        return False

    def finish(self):
        light = self.light()
        image = np.zeros((self.h, self.w, 3), dtype=np.uint8)
        for mask, material, shade, glow in self.layers:
            if material.ndim == 1:
                image[mask] = material
                continue
            top = len(material) - 1
            level = np.full((self.h, self.w), float(top)) if glow else (self.ambient + shade + light * 0.85) * top
            index = np.clip(np.floor(level + self.dither * 0.95), 0, top).astype(int)
            image[mask] = material[index][mask]
        return image


def bricks(scene, x0, y0, x1, y1, w=16, h=8):
    """Mortar lines of a brick wall, as a mask."""
    row = (scene.y - y0) // h
    inside = scene.box(x0, y0, x1 - x0, y1 - y0)
    return inside & (((scene.y - y0) % h == h - 1) | ((scene.x - x0 + row % 2 * (w // 2)) % w == w - 1))


def backdrop(scene, top=0):
    scene.put(scene.box(0, top, scene.w, scene.floor - top), BRICK, shade=0.02)
    scene.put(bricks(scene, 0, top, scene.w, scene.floor), BRICK, shade=-0.09)


def block(scene, x, y, material=STONE, shade=0.10, casts=False):
    """One wall block with a bevel."""
    scene.put(scene.box(x, y, BLOCK, BLOCK), material, shade)
    scene.put(scene.box(x, y, BLOCK, 1) | scene.box(x, y, 1, BLOCK), material, shade + 0.12)
    scene.put(scene.box(x, y + BLOCK - 1, BLOCK, 1) | scene.box(x + BLOCK - 1, y, 1, BLOCK), material, shade - 0.12)
    scene.put(scene.box(x + 3, y + 4, 4, 1) | scene.box(x + 9, y + 10, 3, 1), material, shade - 0.08)
    if casts:
        scene.solid |= scene.box(x, y, BLOCK, BLOCK)


def hole(scene, x, y, time):
    scene.put(scene.box(x, y, BLOCK, BLOCK), VOID)
    spark = RIM[time // 2 % 4]
    scene.put(scene.box(x, y, BLOCK, BLOCK) & ((scene.x * 7 + scene.y * 13 + time // 2 * 5) % 41 == 0), spark)


def lamp(scene, x, y, facing='right', time=0):
    """The lamp block, seen from the side, with its lens on one face."""
    scene.put(scene.box(x, y, BLOCK, BLOCK), CASING, shade=0.28)
    scene.put(scene.box(x, y, BLOCK, 1) | scene.box(x, y, 1, BLOCK), CASING, shade=0.50)
    scene.put(scene.box(x, y + BLOCK - 1, BLOCK, 1) | scene.box(x + BLOCK - 1, y, 1, BLOCK), CASING, shade=0.02)
    for i in range(3):
        scene.put(scene.box(x + 4, y + 5 + i * 3, 7, 1), CASING, shade=0.0)
    for rx, ry in ((2, 2), (13, 2), (2, 13), (13, 13)):
        scene.put(scene.box(x + rx, y + ry, 1, 1), CASING, shade=0.75)
    if facing == 'right':
        scene.put(scene.box(x + 14, y + 3, 3, 10), GLOW[1:4], glow=True)
        scene.put(scene.box(x + 15, y + 5, 2, 6), GLOW[-2:], glow=True)
    else:
        scene.put(scene.box(x + 3, y + 14, 10, 3), GLOW[1:4], glow=True)
        scene.put(scene.box(x + 5, y + 15, 6, 2), GLOW[-2:], glow=True)


def ground(scene, x0=0, x1=None, material=STONE):
    for x in range(x0, scene.w if x1 is None else x1, BLOCK):
        block(scene, x, scene.floor, material, shade=0.06)
        if scene.floor + BLOCK < scene.h:
            block(scene, x, scene.floor + BLOCK, material, shade=-0.02)


def hero(scene, x, time, moving=True, flip=False, floor=None):
    frame = 1 + (time // 2) % 4 if moving else 3
    bob = 1 if moving and frame in (2, 4) else 0
    body, legs = sprite(HERO[0]), sprite(HERO[frame])
    y = (scene.floor if floor is None else floor) - len(body) - len(legs)
    scene.draw(legs, x, y + len(body), flip)
    scene.draw(body, x, y + bob, flip)


def motes(scene, time, count=14, seed=3):
    """Dust that shows up where the light is."""
    rng = np.random.default_rng(seed)
    start, speed, height = rng.random(count) * scene.w, 0.3 + rng.random(count) * 0.5, rng.random(count)
    light = scene.light()
    for i in range(count):
        x = int((start[i] + time * speed[i]) % scene.w)
        y = int(height[i] * scene.floor * 0.9 + 3 * math.sin(time / 9 + i))
        if 0 <= y < scene.h and light[y, x] > 0.18:
            yield x, y


def flicker(time):
    return 1.0 if time % 26 < 22 else 0.93


def write_gif(out, images, clear, duration):
    """Pillow redraws whole frames when they contain transparency, so put the file together here."""
    for i, image in enumerate(images):
        if i == 0:
            for part in GifImagePlugin.getheader(image, info={'loop': 0, 'version': b'89a'})[0]:
                out.write(part)
            out.write(b'\x21\xff\x0bNETSCAPE2.0\x03\x01\x00\x00\x00')
            box = (0, 0, *image.size)
        else:
            box = Image.fromarray((np.asarray(image) != clear).astype(np.uint8)).getbbox() or (0, 0, 1, 1)
        for part in GifImagePlugin.getdata(image.crop(box), box[:2], duration=duration, transparency=clear, disposal=1, include_color_table=False):
            out.write(part)
    out.write(b';')


def save(frames, path, scale, duration=70):
    """One shared palette and only the changed pixels per frame, which keeps the files small."""
    stack = np.concatenate([f.reshape(-1, 3) for f in frames])
    colors = np.unique(stack, axis=0)
    assert len(colors) < 255, f'{path}: {len(colors)} colors'
    lookup = {tuple(c): i for i, c in enumerate(colors.tolist())}
    keys = colors.astype(int) @ np.array([65536, 256, 1])
    order = np.argsort(keys)
    clear, images, before = len(colors), [], None
    for f in frames:
        index = order[np.searchsorted(keys[order], f.astype(int) @ np.array([65536, 256, 1]))].astype(np.uint8)
        # Leave out every pixel that is the same as in the frame before.
        changed = index if before is None else np.where(index == before, clear, index).astype(np.uint8)
        before = index
        image = Image.fromarray(changed, 'P').resize((f.shape[1] * scale, f.shape[0] * scale), Image.NEAREST)
        image.putpalette(colors.astype(np.uint8).tobytes() + b'\0\0\0')
        images.append(image)
    with open(path, 'wb') as out:
        write_gif(out, images, clear, duration)
    print(f'{path}: {len(frames)} frames, {len(lookup)} colors, {pathlib.Path(path).stat().st_size // 1024} KB')


def title(image, text, x, y, scale, time):
    """Lettering lit from the top left, with a long shadow and a glint that runs across it."""
    h, w = image.shape[:2]
    cells = []
    for letter in text:
        if letter == ' ':
            x += 4 * scale
            continue
        rows = LETTERS[letter].split('|')
        cells += [(x + c * scale, y + r * scale, r) for r, row in enumerate(rows) for c, k in enumerate(row) if k == '#']
        x += (max(map(len, rows)) + 1) * scale
    face = np.zeros((h, w), dtype=int)
    for cx, cy, r in cells:
        face[cy:cy + scale, cx:cx + scale] = r + 1
    solid = face > 0
    for depth in range(scale + 3, 0, -1):
        image[np.roll(solid, (depth, depth), (0, 1)) & ~solid] = VOID if depth > 2 else CLOTH[1]
    for i, color in enumerate((GLOW[4], GLOW[3], GLOW[3], GLOW[2], GLOW[2], GLOW[1], GLOW[0])):
        image[face == i + 1] = color
    yy, xx = np.mgrid[0:h, 0:w]
    top = solid & ~np.roll(solid, 1, 0)
    image[top] = GLOW[4]
    glint = (xx + yy - (time * 9) % 560)
    image[solid & (glint >= 0) & (glint < 7)] = (255, 255, 255)
    return x


# ---------------------------------------------------------------------------------------------------------- the pieces


def banner():
    scene = Scene(320, 128, 112)
    wall_x, frames = 224, []
    path = list(range(-14, 322, 3))
    opened = {}
    for time, x in enumerate(path):
        scene.begin((34, 88), power=flicker(time), ambient=0.12)
        backdrop(scene)
        ground(scene)
        block(scene, 16, 96, shade=0.05)
        lamp(scene, 16, 80, time=time)
        # What is behind the wall: treasure.
        for gx, gy, gw in ((270, 104, 22), (274, 101, 14), (278, 98, 6)):
            scene.put(scene.box(gx, gy, gw, 8 if gy == 104 else 3), GOLD, shade=0.52)
        scene.put(scene.box(0, 0, 320, 128) & ((scene.x * 5 + scene.y * 3 + time // 3) % 37 == 0) & scene.box(270, 98, 22, 14), GLOW[-2:], glow=True)
        layers, scene.layers = scene.layers, []
        hero(scene, x, time)
        body, scene.layers = scene.layers, []
        inside = wall_x - 12 < x < wall_x + BLOCK
        for y in range(16, 112, BLOCK):
            dark = 34 < x and x + 6 < wall_x + 8 and scene.is_dark(wall_x - 1, y + 8)
            if dark or (inside and y >= 80):
                opened[y] = time
        walls = [(y, time - opened.get(y, -99) <= 1) for y in range(16, 112, BLOCK)]
        for y, is_open in walls:
            if is_open:
                hole(scene, wall_x, y, time)
            else:
                block(scene, wall_x, y)
                scene.solid |= scene.box(wall_x + 2, y, BLOCK - 2, BLOCK)
        scene.layers = layers + scene.layers + body
        frame = scene.finish()
        for mx, my in motes(scene, time):
            frame[my, mx] = GLOW[3]
        title(frame, 'SHADOW LAMP', 54, 14, 3, time)
        frames.append(frame)
    return frames, 4


def secret_door():
    scene = Scene(176, 96, 80)
    wall_x, frames, opened = 112, [], {}
    path = [-14] * 4 + list(range(-14, 178, 3)) + [190] * 8
    for time, x in enumerate(path):
        scene.begin((18, 56), power=flicker(time), ambient=0.12)
        backdrop(scene)
        ground(scene)
        block(scene, 0, 64, shade=0.05)
        lamp(scene, 0, 48, time=time)
        layers = scene.layers
        scene.layers = []
        hero(scene, x, time)
        body, scene.layers = scene.layers, []
        for y in range(0, 80, BLOCK):
            if (18 < x and x + 6 < wall_x + 8 and scene.is_dark(wall_x - 1, y + 8)) or (wall_x - 12 < x < wall_x + BLOCK and y >= 48):
                opened[y] = time
        for y in range(0, 80, BLOCK):
            if time - opened.get(y, -99) <= 1:
                hole(scene, wall_x, y, time)
            else:
                block(scene, wall_x, y)
                scene.solid |= scene.box(wall_x + 2, y, BLOCK - 2, BLOCK)
        scene.layers = layers + scene.layers + body
        frame = scene.finish()
        for mx, my in motes(scene, time, 8):
            frame[my, mx] = GLOW[3]
        frames.append(frame)
    return frames, 3


def mob_trap():
    scene = Scene(176, 96, 48)
    frames, opened = [], {}
    y, fall, x, squash = 48.0, 0.0, -18.0, 0
    for time in range(74):
        scene.begin((88, 17), facing=math.pi / 2, power=flicker(time), ambient=0.12)
        scene.floor = 96
        backdrop(scene)
        scene.floor = 48
        lamp(scene, 80, 0, 'down', time)
        for bx in range(0, 176, BLOCK):
            if bx != 80:
                block(scene, bx, 0, shade=0.02)
        for bx in range(0, 176, BLOCK):
            block(scene, bx, 80, shade=0.02)
        for by in (64,):
            block(scene, 0, by, shade=0.02)
            block(scene, 160, by, shade=0.02)
        if y <= 48 and x < 70:
            x += 2
        rows = sprite(BLOB[time // 3 % 2 if y <= 48 else 1])
        layers, scene.layers = scene.layers, []
        scene.draw(rows, x, y - len(rows), material=SLIME)
        body, scene.layers = scene.layers, []
        for bx in range(0, 176, BLOCK):
            under = x + 14 > bx and x + 2 < bx + BLOCK
            if y - len(rows) < 62 and abs(bx + 8 - 88) < 26 and (scene.is_dark(bx + 8, 47) or (under and abs(x + 8 - 88) < 28)):
                opened[bx] = time
        support = any(time - opened.get(bx, -99) > 0 for bx in range(0, 176, BLOCK) if x + 14 > bx and x + 2 < bx + BLOCK)
        if x > 0 and not support or y > 48:
            fall = min(fall + 0.9, 6)
            y = min(y + fall, 80)
        for bx in range(0, 176, BLOCK):
            if time - opened.get(bx, -99) <= 1:
                hole(scene, bx, 48, time)
            else:
                block(scene, bx, 48)
                scene.solid |= scene.box(bx, 50, BLOCK, BLOCK - 2)
        scene.layers = layers + scene.layers + body
        frames.append(scene.finish())
    return frames, 3


def lock_and_key():
    scene = Scene(176, 96, 80)
    wall_x, frames = 144, []
    # A block of gold moves closer to the lamp, and its shadow grows.
    stops = [None, 112, None, 80, None, 48]
    for time in range(len(stops) * 12):
        key = stops[time // 12]
        scene.begin((18, 40), power=flicker(time), ambient=0.12)
        backdrop(scene)
        ground(scene)
        for y in (48, 64):
            block(scene, 0, y, shade=0.05)
        lamp(scene, 0, 32, time=time)
        if key is not None:
            drop = max(0, 6 - time % 12 * 3)
            scene.put(scene.box(key + 6, 48 - drop, 4, 32 + drop), BOOT, shade=0.1)
            block(scene, key, 32 - drop, GOLD, shade=0.22, casts=drop == 0)
        for y in range(0, 80, BLOCK):
            if key is not None and drop == 0 and scene.is_dark(wall_x - 1, y + 8):
                hole(scene, wall_x, y, time)
            else:
                block(scene, wall_x, y)
                scene.solid |= scene.box(wall_x + 2, y, BLOCK - 2, BLOCK)
        frame = scene.finish()
        for mx, my in motes(scene, time, 8):
            frame[my, mx] = GLOW[3]
        frames.append(frame)
    return frames, 3


def logo(size=64, count=32):
    """The lamp seen from the front, with someone standing in its light."""
    y, x = np.mgrid[0:size, 0:size]
    dither = np.tile(BAYER, (size // 4 + 1, size // 4 + 1))[:size, :size]
    frames = []
    for time in range(count):
        phase = time / count * 2 * math.pi
        image = np.zeros((size, size, 3), dtype=np.uint8)
        # Casing
        level = 2.2 + ((x * 3 + y * 5) % 11 == 0) * 0.8
        level = np.where((x < 3) | (y < 3), 4.6, level)
        level = np.where((x >= size - 3) | (y >= size - 3), 0.4, level)
        level = np.where((np.minimum(x, y) == 3) | (np.maximum(x, y) == size - 4), 1.2, level)
        d = np.hypot(x - size / 2 + 0.5, y - size / 2 + 0.5)
        level = level + np.clip(1 - (d - 25) / 16, 0, 1) * (1.5 + 0.5 * math.sin(phase))
        image[:] = CASING[np.clip(np.floor(level + dither * 0.9), 0, 6).astype(int)]
        for rx, ry in ((7, 7), (size - 10, 7), (7, size - 10), (size - 10, size - 10)):
            image[ry:ry + 3, rx:rx + 3] = CASING[1]
            image[ry:ry + 2, rx:rx + 2] = CASING[6]
        # Lens
        image[d < 26] = CASING[0]
        angle = np.arctan2(y - size / 2 + 0.5, x - size / 2 + 0.5)
        rays = 0.45 * np.sin(angle * 8 + phase) + 0.25 * np.sin(angle * 5 - phase * 2)
        warm = 4.6 - d / 24 * 3.9 + rays * np.clip(d / 16, 0, 1) + 0.25 * math.sin(phase * 2)
        lens = d < 24
        image[lens] = GLOW[np.clip(np.floor(warm + dither * 0.9), 0, 4).astype(int)][lens]
        # Figure: a head, a cloak, and a shadow that falls toward you.
        cx = x - size / 2 + 0.5
        bob = 1 if math.sin(phase * 2) > 0.3 else 0
        head = np.hypot(cx, (y - 23 - bob) * 1.05) < 5.6
        cloak = (y >= 26 + bob) & (y < 43) & (np.abs(cx) < 4.2 + (y - 26 - bob) * 0.28)
        fall = (y >= 43) & (np.abs(cx) < 8.6 + (y - 43) * 0.55) & (d < 24)
        image[(head | cloak | fall) & (d < 24)] = VOID
        rim = fall & ((x * 7 + y * 13 + time // 2 * 5) % 47 == 0)
        image[rim] = RIM[time // 2 % 4]
        if time % count not in (20, 21):
            for ex in (-3, 2):
                image[22 + bob:24 + bob, size // 2 + ex:size // 2 + ex + 1] = GLOW[3]
        frames.append(image)
    return frames, 8


def divider():
    """A thin line of dark stone with a light running along it."""
    w, h, count = 240, 6, 48
    y, x = np.mgrid[0:h, 0:w]
    dither = np.tile(BAYER, (h // 4 + 1, w // 4 + 1))[:h, :w]
    frames = []
    for time in range(count):
        center = time / count * w
        away = np.minimum(np.abs(x - center), w - np.abs(x - center))
        level = 0.6 + ((y == 1) * 1.0) - ((y == h - 1) * 0.6) - ((x % 16 == 15) * 0.6) + np.clip(1 - away / 34, 0, 1) * 5.2
        frames.append(STONE[np.clip(np.floor(level + dither * 0.9), 0, 6).astype(int)])
    return frames, 4


ART = {'banner': banner, 'logo': logo, 'secret-door': secret_door, 'mob-trap': mob_trap, 'lock-and-key': lock_and_key, 'divider': divider}

if __name__ == '__main__':
    folder = pathlib.Path(sys.argv[1] if len(sys.argv) > 1 else pathlib.Path(__file__).parent)
    folder.mkdir(parents=True, exist_ok=True)
    for name in sys.argv[2:] or ART:
        frames, scale = ART[name]()
        save(frames, folder / f'{name}.gif', scale)
        if name == 'logo':
            still = Image.fromarray(frames[4])
            still.resize((512, 512), Image.NEAREST).save(folder / 'logo.png', optimize=True)
