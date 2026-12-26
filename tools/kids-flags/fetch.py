#!/usr/bin/env python3
"""Fetches the flags of the kids' corner and writes them as Android vector drawables into the folder given."""
import hashlib
import pathlib
import re
import sys
import urllib.request

REVISION = "a5c42303493da4afb43613011795c7910e115e0e"
FLAGS = {
    "tw": "57fd98b4333c71cc6a84f733a0ae03db264cf72b",
    "gb-wls": "039e21fc368e1af6f90c70980732f064f8cbff53",
    "gb": "c51ab25a7e466bf17f4d606830bf1f5d51095a70",
}
COLOURS = {"red": "#ff0000", "#000": "#000000", "#fff": "#ffffff"}
TAG = re.compile(r"<(/?)(\w+)([^>]*?)/?>")
GIVEN = re.compile(r'([\w-]+)="([^"]*)"')
MATRIX = re.compile(r"matrix\(([\d.]+) 0 0 1 ([-\d.]+) ([-\d.]+)\)")


def fetched(name):
    with urllib.request.urlopen(f"https://raw.githubusercontent.com/lipis/flag-icons/{REVISION}/flags/4x3/{name}.svg") as got:
        drawn = got.read()
    if hashlib.sha1(b"blob %d\0" % len(drawn) + drawn).hexdigest() != FLAGS[name]:
        sys.exit(f"{name} is not the flag it was")
    return drawn.decode()


def around(circle):
    x, y, r = (float(circle[part]) for part in ("cx", "cy", "r"))
    return f"M{x - r:g} {y:g}a{r:g} {r:g} 0 1 0 {2 * r:g} 0a{r:g} {r:g} 0 1 0 {-2 * r:g} 0z"


def shapes(drawing):
    outer, clipping = [{}], False
    for closes, tag, rest in TAG.findall(drawing):
        given = {**outer[-1], **dict(GIVEN.findall(rest))}
        if tag == "clipPath":
            clipping = not closes
        elif tag == "g":
            outer.pop() if closes else outer.append(given)
        elif tag in ("path", "circle") and not clipping:
            yield given.get("d") or around(given), given


def path(line, given):
    fill = given.get("fill", "#000")
    paint = [("fillColor", COLOURS.get(fill, fill))] if fill != "none" else []
    if "stroke" in given:
        stroke = given["stroke"]
        paint += [("strokeColor", COLOURS.get(stroke, stroke)), ("strokeWidth", given["stroke-width"])]
        paint += [("strokeLineJoin", given["stroke-linejoin"])] if "stroke-linejoin" in given else []
    told = "".join(f'\n        android:{name}="{value}"' for name, value in paint)
    drawn = f'    <path{told}\n        android:pathData="{line}" />\n'
    if "transform" not in given:
        return drawn
    wide, right, down = MATRIX.fullmatch(given["transform"]).groups()
    return (f'    <group\n        android:scaleX="{wide}"\n        android:translateX="{right}"\n'
            f'        android:translateY="{down}">\n{drawn}    </group>\n')


def vector(name):
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- flags/4x3/{name}.svg of flag-icons (MIT, copyright 2013 Panayiotis Lipiridis), written by tools/kids-flags/fetch.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    android:width="64dp"
    android:height="48dp"
    android:viewportWidth="640"
    android:viewportHeight="480"
    tools:ignore="VectorPath">
{"".join(path(*shape) for shape in shapes(fetched(name)))}</vector>
"""


for flag in FLAGS:
    (pathlib.Path(sys.argv[1]) / f"kids_flag_{flag.replace('-', '_')}.xml").write_text(vector(flag))
