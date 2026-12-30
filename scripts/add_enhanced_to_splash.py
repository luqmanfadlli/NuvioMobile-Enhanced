#!/usr/bin/env python3

import json

from fontTools.pens.basePen import BasePen
from fontTools.ttLib import TTFont

from generate_app_icon_assets import ROOT, SPLASH_ANIMATION, VARIANTS, launch_animation

FONT = ROOT / "composeApp/src/commonMain/composeResources/font/jetbrains_sans_bold.ttf"
WORD = "ENHANCED"
LAYER_PREFIX = "Enhanced "
BRAND_LAYERS = ("N", "U", "V", "I", "O")
BASE_END = 72
END = 102
LIFT_START = 58
LIFT_END = 76
LIFT = 46
FONT_SIZE = 84
CAP_TOP = 48
REVEAL_START = 64
REVEAL_STAGGER = 2
REVEAL_FRAMES = 14
REVEAL_RISE = 34
CENTER = 768
GRADIENT = [0, 0.224, 0.776, 0.89, 0.5, 0.396, 0.369, 0.89, 1, 0.718, 0.302, 0.961]
EASE_OUT = ({"x": 0.3, "y": 1}, {"x": 0.2, "y": 0})


class LottiePen(BasePen):
    def __init__(self, glyphs, scale, dx, dy):
        super().__init__(glyphs)
        self.scale, self.dx, self.dy = scale, dx, dy
        self.paths = []

    def point(self, p):
        return [round(p[0] * self.scale + self.dx, 2), round(self.dy - p[1] * self.scale, 2)]

    def _moveTo(self, p):
        self.paths.append({"i": [[0, 0]], "o": [[0, 0]], "v": [self.point(p)], "c": True})

    def _lineTo(self, p):
        path = self.paths[-1]
        path["i"].append([0, 0])
        path["o"].append([0, 0])
        path["v"].append(self.point(p))

    def _curveToOne(self, p1, p2, p3):
        path = self.paths[-1]
        last, c1, c2, end = path["v"][-1], self.point(p1), self.point(p2), self.point(p3)
        path["o"][-1] = [round(c1[0] - last[0], 2), round(c1[1] - last[1], 2)]
        path["i"].append([round(c2[0] - end[0], 2), round(c2[1] - end[1], 2)])
        path["o"].append([0, 0])
        path["v"].append(end)

    def _closePath(self):
        path = self.paths[-1]
        if len(path["v"]) > 1 and path["v"][0] == path["v"][-1]:
            path["i"][0] = path["i"][-1]
            for values in (path["i"], path["o"], path["v"]):
                values.pop()


def tween(start, end, first, last):
    ease_in, ease_out = EASE_OUT
    return [{"t": start, "s": first, "i": ease_in, "o": ease_out}, {"t": end, "s": last}]


def brand_bounds(layers):
    xs = [
        point[0]
        for layer in layers
        if layer["nm"] in BRAND_LAYERS
        for shape in layer["shapes"]
        if shape["ty"] == "sh"
        for point in shape["ks"]["k"][-1]["s"][0]["v"]
    ]
    return min(xs), max(xs)


def height_at(keys, frame):
    for before, after in zip(keys, keys[1:]):
        if before["t"] <= frame <= after["t"]:
            part = (frame - before["t"]) / (after["t"] - before["t"])
            return before["s"][1] + (after["s"][1] - before["s"][1]) * part
    return keys[-1]["s"][1]


def lift(layer):
    position = layer["ks"]["p"]
    source = position["k"]
    keys = [key for key in source if key["t"] < LIFT_START]
    for frame in range(LIFT_START, LIFT_END + 1):
        part = (frame - LIFT_START) / (LIFT_END - LIFT_START)
        raised = LIFT * part * part * (3 - 2 * part)
        keys.append({
            "t": frame, "s": [CENTER, round(height_at(source, frame) - raised, 2), 0],
            "i": {"x": 0.67, "y": 0.67}, "o": {"x": 0.33, "y": 0.33},
        })
    for name in ("i", "o"):
        del keys[-1][name]
    position["k"] = keys


def letters(left, right):
    font = TTFont(FONT)
    glyphs, names, metrics = font.getGlyphSet(), font.getBestCmap(), font["hmtx"]
    scale = FONT_SIZE / font["head"].unitsPerEm
    baseline = CAP_TOP + font["OS/2"].sCapHeight * scale
    outlines = []
    for letter in WORD:
        pen = LottiePen(glyphs, scale, 0, baseline)
        glyphs[names[ord(letter)]].draw(pen)
        xs = [point[0] for path in pen.paths for point in path["v"]]
        outlines.append((letter, min(xs), max(xs)))
    ink = sum(high - low for _, low, high in outlines)
    gap = (right - left - ink) / (len(WORD) - 1)
    cursor = left
    for index, (letter, low, high) in enumerate(outlines):
        pen = LottiePen(glyphs, scale, cursor - low, baseline)
        glyphs[names[ord(letter)]].draw(pen)
        cursor += high - low + gap
        yield index, letter, pen.paths


def letter_layer(index, letter, paths, layer_index, left, right):
    start = REVEAL_START + index * REVEAL_STAGGER
    end = start + REVEAL_FRAMES
    shapes = [
        {"ty": "sh", "nm": letter, "ks": {"a": 0, "k": path}}
        for path in paths
    ]
    shapes.append({
        "ty": "gf", "nm": "Gradient", "o": {"a": 0, "k": 100}, "r": 1, "t": 1,
        "s": {"a": 0, "k": [round(left, 2), 0]}, "e": {"a": 0, "k": [round(right, 2), 0]},
        "g": {"p": 3, "k": {"a": 0, "k": list(GRADIENT)}},
    })
    return {
        "ddd": 0, "ind": layer_index, "ty": 4, "nm": f"{LAYER_PREFIX}{index + 1}", "sr": 1,
        "ks": {
            "a": {"a": 0, "k": [0, 0, 0]},
            "o": {"a": 1, "k": tween(start, end, [0], [100])},
            "r": {"a": 0, "k": 0},
            "s": {"a": 0, "k": [100, 100, 100]},
            "p": {"a": 1, "k": tween(start, end, [CENTER, CENTER + REVEAL_RISE, 0], [CENTER, CENTER, 0])},
        },
        "ao": 0, "shapes": shapes, "ip": 0, "op": END, "st": 0, "bm": 0,
    }


def main():
    animation = json.loads(SPLASH_ANIMATION.read_text(encoding="utf-8"))
    layers = animation["layers"]
    if animation["op"] != BASE_END or any(layer["nm"].startswith(LAYER_PREFIX) for layer in layers):
        raise SystemExit("splash.json must be the upstream animation without the Enhanced letters")
    left, right = brand_bounds(layers)
    for layer in layers:
        layer["op"] = END
        if layer["nm"] in BRAND_LAYERS:
            lift(layer)
    first_index = max(layer["ind"] for layer in layers) + 1
    added = [
        letter_layer(index, letter, paths, first_index + index, left, right)
        for index, letter, paths in letters(left, right)
    ]
    animation["op"] = END
    animation["layers"] = added + layers
    SPLASH_ANIMATION.write_text(json.dumps(animation, separators=(",", ":")), encoding="utf-8")
    for key, *_ in VARIANTS:
        if key != "original":
            SPLASH_ANIMATION.with_name(f"splash_{key}.json").write_text(launch_animation(key), encoding="utf-8")


if __name__ == "__main__":
    main()
