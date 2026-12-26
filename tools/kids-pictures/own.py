#!/usr/bin/env python3
"""Writes the kids' corner's own drawings as Android vector drawables into the folder given."""
import pathlib
import sys
import xml.etree.ElementTree as tree

FUR, DARK, PALE, INK = "#e5a03c", "#b8742a", "#ffe8bf", "#3a2e4f"
WHITE = "#fffdf2"

ARMS = {
    "": f'<ellipse cx="72" cy="140" rx="11" ry="20" rotate="-28 72 140" fill="{DARK}"/>'
        f'<ellipse cx="128" cy="140" rx="11" ry="20" rotate="28 128 140" fill="{DARK}"/>',
    "wave": f'<ellipse cx="72" cy="142" rx="11" ry="20" rotate="-28 72 142" fill="{DARK}"/>'
            f'<path d="M134 126Q160 116 160 92" stroke="{DARK}" stroke-width="20"/>',
    "joy": f'<path d="M66 126Q40 116 40 92M134 126Q160 116 160 92" stroke="{DARK}" stroke-width="20"/>',
}
OPEN = (f'<circle cx="74" cy="60" r="7.5" fill="{INK}"/><circle cx="126" cy="60" r="7.5" fill="{INK}"/>'
        '<circle cx="76.6" cy="57" r="2.6" fill="#ffffff"/><circle cx="128.6" cy="57" r="2.6" fill="#ffffff"/>'
        f'<path d="M100 82V88M84 88Q92 98 100 89Q108 98 116 88" stroke="{INK}" stroke-width="3.6"/>')
LAUGHING = (f'<path d="M65 62q9-12 18 0M117 62q9-12 18 0" stroke="{INK}" stroke-width="5"/>'
            '<path d="M86 88Q100 84 114 88Q112 108 100 108Q88 108 86 88Z" fill="#8a3345"/>'
            '<path d="M92 101q8-7 16 0q-3 7-8 7t-8-7" fill="#ff8b8b"/>')
WHISKERS = "".join(
    f"M{100 - side * 30} {84 + row * 6}L{100 - side * 62} {76 + row * 13}" for side in (1, -1) for row in range(3))


def otter(arms, face):
    return f"""
<path d="M108 186Q170 196 194 146Q206 112 190 108Q180 108 176 124Q164 150 124 146Z" fill="{DARK}"/>
<path d="M64 104Q48 176 66 190Q100 200 134 190Q152 176 136 104Z" fill="{FUR}"/>
<path d="M78 118Q66 178 82 187Q100 192 118 187Q134 178 122 118Z" fill="{PALE}"/>
<ellipse cx="74" cy="192" rx="21" ry="8" fill="{DARK}"/><ellipse cx="126" cy="192" rx="21" ry="8" fill="{DARK}"/>
<path d="M62 190v6M72 191v7M82 191v6M118 191v6M128 191v7M138 190v6" stroke="{FUR}" stroke-width="2.5"/>
{ARMS[arms]}
<circle cx="56" cy="32" r="15" fill="{DARK}"/><circle cx="144" cy="32" r="15" fill="{DARK}"/>
<circle cx="57" cy="33" r="8" fill="{PALE}"/><circle cx="143" cy="33" r="8" fill="{PALE}"/>
<path d="M44 66Q42 18 100 16Q158 18 156 66Q156 112 100 112Q44 112 44 66Z" fill="{FUR}"/>
<path d="M50 84Q58 66 80 68Q92 62 100 66Q108 62 120 68Q142 66 150 84Q140 111 100 111Q60 111 50 84Z" fill="{PALE}"/>
<circle cx="60" cy="80" r="8" fill="#ff9d7a" opacity="0.55"/><circle cx="140" cy="80" r="8" fill="#ff9d7a" opacity="0.55"/>
<path d="M88 70Q100 62 112 70Q110 82 100 83Q90 82 88 70Z" fill="{INK}"/>
<ellipse cx="96" cy="71" rx="4" ry="2" fill="#ffffff" opacity="0.6"/>
{face}
<path d="{WHISKERS}" stroke="#7b5a3a" stroke-width="2.4"/>
<path d="M62 108Q100 128 138 108L134 122Q100 140 66 122Z" fill="#3fae62"/>
<path d="M98 126q-24 6-24 34q24-2 24-34" fill="#4fc275"/><path d="M98 126q24 6 26 30q-24 0-26-30" fill="#369c56"/>
<path d="M95 131q-10 10-17 24M102 131q10 9 18 21" stroke="#2c8449" stroke-width="2"/>"""


def temple(light):
    red, shade = "#e2583e", "#b93f2d"
    return f"""
<rect x="20" y="176" width="160" height="18" rx="4" fill="#cfc3b0"/><rect x="34" y="112" width="132" height="66" fill="#fff0d2"/>
<rect x="84" y="124" width="32" height="54" rx="16" fill="{light}"/><rect x="48" y="128" width="22" height="26" rx="4" fill="{light}"/>
<rect x="130" y="128" width="22" height="26" rx="4" fill="{light}"/>
<path d="M30 112h8v66h-8zM162 112h8v66h-8z" fill="{shade}"/>
<path d="M2 100Q28 112 48 92L62 72H138L152 92Q172 112 198 100Q188 126 160 122H40Q12 126 2 100Z" fill="{red}"/>
<path d="M40 122H160l4-8H36z" fill="{shade}"/><rect x="66" y="50" width="68" height="24" fill="#fff0d2"/>
<path d="M34 42Q52 52 68 36L78 24H122L132 36Q148 52 166 42Q158 64 136 60H64Q42 64 34 42Z" fill="{red}"/>
<circle cx="100" cy="18" r="8" fill="#ffd84d"/>"""


def castle():
    wall, shade = "#d9cdb8", "#b9ab94"
    teeth = "".join(f'<rect x="{42 + nth * 15}" y="60" width="9" height="12" fill="{wall}"/>' for nth in range(8))
    top = "".join(f'<rect x="{x}" y="34" width="8" height="12" fill="{shade}"/>' for x in (60, 73, 86))
    return f"""
<path d="M0 200Q100 80 200 200Z" fill="#6cc257"/><path d="M96 130h20l14 70h-48z" fill="#e6d8b8"/>
<rect x="42" y="70" width="116" height="66" fill="{wall}"/>{teeth}<rect x="60" y="44" width="34" height="92" fill="{shade}"/>{top}
<path d="M96 136v-24a12 12 0 0 1 24 0v24z" fill="#5b4636"/><rect x="70" y="66" width="8" height="18" rx="4" fill="#5b4636"/>
<rect x="134" y="88" width="8" height="18" rx="4" fill="#5b4636"/>
<path d="M77 34V4" stroke="#8d5b43" stroke-width="4"/><path d="M79 4h36l-8 11l8 11h-36z" fill="#f2583e"/>"""


def barn():
    return f"""
<path d="M20 90L100 24L180 90V196H20Z" fill="#d9503f"/><path d="M12 96L100 22L188 96" stroke="{WHITE}" stroke-width="12"/>
<rect x="66" y="112" width="68" height="84" fill="{WHITE}"/><path d="M70 116L130 192M130 116L70 192" stroke="#d9503f" stroke-width="7"/>
<circle cx="100" cy="76" r="13" fill="#5b4636"/>"""


def pumpkin():
    return """
<path d="M100 52q-8-36 24-48l14 12q-18 12-14 36z" fill="#4c8a3a"/><path d="M116 40q44-28 64 4q-36 20-64-4" fill="#6cc257"/>
<ellipse cx="52" cy="124" rx="50" ry="66" fill="#f08a24"/><ellipse cx="148" cy="124" rx="50" ry="66" fill="#f08a24"/>
<ellipse cx="72" cy="124" rx="44" ry="72" fill="#f79a35"/><ellipse cx="128" cy="124" rx="44" ry="72" fill="#f79a35"/>
<ellipse cx="100" cy="124" rx="34" ry="75" fill="#ffb14e"/><ellipse cx="88" cy="88" rx="10" ry="20" fill="#ffffff" opacity="0.35"/>"""


def plane():
    windows = "".join(f'<circle cx="{60 + nth * 28}" cy="92" r="9" fill="#58bdf6"/>' for nth in range(4))
    return f"""
<path d="M26 88L2 42h26l38 38z" fill="#f2583e"/>
<path d="M12 101Q16 73 82 71H144Q188 74 193 104Q188 129 135 131H64Q22 129 12 101Z" fill="{WHITE}"/>
<path d="M14 106H193Q186 129 135 131H64Q24 129 14 106Z" fill="#ffd84d"/>
<path d="M112 110L70 160h-27l21-50z" fill="#f2583e"/>{windows}<path d="M161 82Q181 87 186 101H161Z" fill="#58bdf6"/>"""


def stall():
    cloth = "".join(
        f'<path d="M{nth * 25} 50h25v22a12.5 12.5 0 0 1-25 0z" fill="{"#f2583e" if nth % 2 == 0 else WHITE}"/>' for nth in range(8))
    return f"""
<rect x="10" y="60" width="9" height="138" fill="#8d5b43"/><rect x="181" y="60" width="9" height="138" fill="#8d5b43"/>
<path d="M15 22H185L200 52H0Z" fill="#f2583e"/>{cloth}<rect x="5" y="135" width="190" height="63" rx="8" fill="#c98850"/>
<rect x="0" y="127" width="200" height="15" rx="6" fill="#e0a56a"/>"""


def trailer():
    return """
<path d="M10 150V90H176V150Z" fill="#b9773f"/><path d="M10 110H176M10 130H176" stroke="#8d5b43" stroke-width="5"/>
<path d="M176 140H198" stroke="#3a2e4f" stroke-width="9"/><circle cx="50" cy="164" r="27" fill="#3a2e4f"/><circle cx="134" cy="164" r="27" fill="#3a2e4f"/>
<circle cx="50" cy="164" r="11" fill="#ffd84d"/><circle cx="134" cy="164" r="11" fill="#ffd84d"/>"""


def bowl():
    return """
<path d="M4 60H196Q186 190 100 190T4 60Z" fill="#58b7e8"/><ellipse cx="100" cy="60" rx="96" ry="26" fill="#8fd6fb"/>
<ellipse cx="100" cy="62" rx="85" ry="21" fill="#3f93c4"/><path d="M30 110Q40 150 66 168" stroke="#ffffff" stroke-width="8" opacity="0.4"/>"""


def oven(fire):
    return f"""
<rect x="6" y="10" width="188" height="186" rx="20" fill="#f2583e"/><rect x="26" y="64" width="148" height="108" rx="14" fill="{INK}"/>
<rect x="36" y="74" width="128" height="88" rx="10" fill="{fire}"/><path d="M36 122H164" stroke="{INK}" stroke-width="5"/>
<circle cx="42" cy="37" r="10" fill="{WHITE}"/><circle cx="72" cy="37" r="10" fill="{WHITE}"/>
<rect x="118" y="29" width="56" height="16" rx="8" fill="{WHITE}"/>"""


def shell():
    return """
<path d="M30 104l18-24l18 24l17-24l17 24l17-24l17 24l18-24l18 24q0 70-70 70t-70-70z" fill="#ffe9c9"/>
<path d="M46 124q6 28 32 38" stroke="#ffffff" stroke-width="9" opacity="0.7"/>"""


DRAWINGS = {
    "mango": otter("", OPEN),
    "mango_wave": otter("wave", OPEN),
    "mango_joy": otter("joy", LAUGHING),
    "temple": temple("#7a4a34"),
    "temple_lit": temple("#ffe08a"),
    "castle": castle(),
    "barn": barn(),
    "pumpkin": pumpkin(),
    "plane": plane(),
    "stall": stall(),
    "trailer": trailer(),
    "bowl": bowl(),
    "oven": oven("#6b4a5e"),
    "oven_hot": oven("#ffb347"),
    "shell": shell(),
}


def oval(x, y, wide, high):
    return f"M{x - wide:g} {y:g}a{wide:g} {high:g} 0 1 0 {2 * wide:g} 0a{wide:g} {high:g} 0 1 0 {-2 * wide:g} 0z"


def box(x, y, wide, high, round_):
    if not round_:
        return f"M{x:g} {y:g}h{wide:g}v{high:g}h{-wide:g}z"
    corner = f"a{round_:g} {round_:g} 0 0 1"
    across, down = wide - 2 * round_, high - 2 * round_
    return (f"M{x + round_:g} {y:g}h{across:g}{corner} {round_:g} {round_:g}v{down:g}{corner} {-round_:g} {round_:g}"
            f"h{-across:g}{corner} {-round_:g} {-round_:g}v{-down:g}{corner} {round_:g} {-round_:g}z")


def line(shape):
    def number(name):
        return float(shape.get(name, 0))
    if shape.tag == "path":
        return shape.get("d")
    if shape.tag == "rect":
        return box(*map(number, ("x", "y", "width", "height", "rx")))
    if shape.tag == "circle":
        return oval(number("cx"), number("cy"), number("r"), number("r"))
    return oval(*map(number, ("cx", "cy", "rx", "ry")))


def path(shape):
    paint = []
    if "fill" in shape.attrib:
        paint.append(("fillColor", shape.get("fill")))
        if "opacity" in shape.attrib:
            paint.append(("fillAlpha", shape.get("opacity")))
    if "stroke" in shape.attrib:
        paint += [("strokeColor", shape.get("stroke")), ("strokeWidth", shape.get("stroke-width")),
                  ("strokeLineCap", "round"), ("strokeLineJoin", "round")]
        if "opacity" in shape.attrib:
            paint.append(("strokeAlpha", shape.get("opacity")))
    told = "".join(f'\n        android:{name}="{value}"' for name, value in paint)
    drawn = f'    <path{told}\n        android:pathData="{line(shape)}" />\n'
    if "rotate" not in shape.attrib:
        return drawn
    turned, x, y = shape.get("rotate").split()
    return (f'    <group\n        android:pivotX="{x}"\n        android:pivotY="{y}"\n'
            f'        android:rotation="{turned}">\n{drawn}    </group>\n')


def vector(name):
    shapes = "".join(map(path, tree.fromstring(f"<g>{DRAWINGS[name]}</g>")))
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Drawn for Totum; written by tools/kids-pictures/own.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools"
    android:width="200dp"
    android:height="200dp"
    android:viewportWidth="200"
    android:viewportHeight="200"
    tools:ignore="VectorPath,VectorRaster">
{shapes}</vector>
"""


def main():
    out = pathlib.Path(sys.argv[1])
    for name in DRAWINGS:
        (out / f"kids_{name}.xml").write_text(vector(name), encoding="utf-8")


if __name__ == "__main__":
    main()
