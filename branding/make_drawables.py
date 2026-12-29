#!/usr/bin/env python3
"""Makes the drawables of the launcher and notification icons from the brand package. See README.md beside this file.

The launcher's vector drawables have the package's exact paths and gradients, and the mark a little smaller (MARK_SIZE). They cannot
blur, so the soft shadow below the mark is a small image of its own: only its alpha counts, and each flavor gives it its
strength. The notification icon has a simpler mark of its own, as it is so much smaller.
"""

import json
import math
import re
import struct
import zlib
from pathlib import Path
from xml.etree import ElementTree

ROOT = Path(__file__).resolve().parent
PACKAGE = ROOT / "swell-brand"
SOURCES = ROOT.parent / "app/src"
SVG = "{http://www.w3.org/2000/svg}"

# The flavors' source sets, and the package's channels for them. The app has no preview.
CHANNELS = {"main": "stable", "dev": "dev"}

# The package draws on 1024 units. A launcher shows the shadow blurred over dozens of pixels, so this is plenty.
CANVAS = 1024
SHADOW_SIZE = 216
SCANLINES = 8

# Of the size that the package's launcher layers have it in, around the center. There it nearly touches the edge of a
# round icon, so the owner decided on 2026-12-29 to make it smaller.
MARK_SIZE = 0.85

# The notification icon, in dp: its size, and the mark's width in it, which leaves the usual margin of 1 dp. A status bar
# draws it at 16 dp or so, where the package's gap between the ribbons blurs shut, so they are moved apart by NOTIFICATION_GAP.
# NOTIFICATION_TOLERANCE is how far its outline may be from the exact one: less than a tenth of a pixel on any phone.
NOTIFICATION_SIZE = 24
NOTIFICATION_MARK = 22
NOTIFICATION_GAP = 1
NOTIFICATION_TOLERANCE = 0.02

HEADER = """<?xml version="1.0" encoding="utf-8"?>
<!-- Made by branding/make_drawables.py. Change it there, or in the brand package. -->
"""
VECTOR = """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:{namespace}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="1024"
    android:viewportHeight="1024"{more}>
"""


def svg(channel: str, layer: str) -> ElementTree.Element:
    return ElementTree.parse(PACKAGE / channel / f"swell-adaptive-{channel}-{layer}.svg").getroot()


def argb(color: str, opacity: float = 1) -> str:
    return f"#{round(opacity * 255):02X}{color.removeprefix('#').upper()}"


def background(channel: str) -> str:
    gradient = svg(channel, "background").find(f".//{SVG}linearGradient")
    stops = "".join(
        f"""                <item
                    android:color="{argb(stop.get("stop-color"))}"
                    android:offset="{float(stop.get("offset").rstrip("%")) / 100:g}" />
"""
        for stop in gradient
    )
    return (
        HEADER
        + VECTOR.format(namespace='aapt="http://schemas.android.com/aapt"', more="")
        + f"""    <path android:pathData="M0,0H1024V1024H0Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:endX="{gradient.get("x2")}"
                android:endY="{gradient.get("y2")}"
                android:startX="{gradient.get("x1")}"
                android:startY="{gradient.get("y1")}"
                android:type="linear">
{stops}            </gradient>
        </aapt:attr>
    </path>
</vector>
"""
    )


def mark(channel: str, layer: str = "foreground") -> tuple[float, float, list[ElementTree.Element]]:
    """The ribbons, the rear one first, after the offset and scale that they are drawn with in every launcher layer."""
    group = svg(channel, layer).find(f"{SVG}g")
    x, y, scale = re.fullmatch(r"translate\(([\d.]+),([\d.]+)\) scale\(([\d.]+)\)", group.get("transform")).groups()
    if x != y:
        raise ValueError("The mark is not centered")
    center = CANVAS / 2
    return center - (center - float(x)) * MARK_SIZE, float(scale) * MARK_SIZE, group.findall(f"{SVG}path")


def shape(channel: str, layer: str) -> tuple:
    """All but the color, which a themed icon gets from the launcher."""
    offset, scale, ribbons = mark(channel, layer)
    return offset, scale, [(ribbon.get("d"), float(ribbon.get("fill-opacity", 1))) for ribbon in ribbons]


def mark_drawable(channel: str) -> str:
    if shape(channel, "monochrome") != shape(channel, "foreground"):
        raise ValueError(f"The themed icon of {channel} has a mark of its own, and needs a drawable of its own")
    offset, scale, ribbons = mark(channel)
    paths = "".join(
        f"""        <path
            android:fillColor="{argb(ribbon.get("fill"), float(ribbon.get("fill-opacity", 1)))}"
            android:pathData="{ribbon.get("d")}" />
"""
        for ribbon in ribbons
    )
    return (
        HEADER
        + "<!-- Also the themed icon, of which launchers take only the alpha. -->\n"
        + VECTOR.format(namespace='tools="http://schemas.android.com/tools"', more='\n    tools:ignore="VectorPath"')
        + f"""    <group
        android:scaleX="{scale:g}"
        android:scaleY="{scale:g}"
        android:translateX="{offset:g}"
        android:translateY="{offset:g}">
{paths}    </group>
</vector>
"""
    )


def foreground(channel: str) -> str:
    opacity = json.loads((PACKAGE / channel / "tokens.json").read_text(encoding="utf-8"))["shadowOpacity"]
    return (
        HEADER
        + f"""<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item>
        <bitmap
            android:src="@drawable/ic_launcher_shadow"
            android:tint="{argb("#000000", opacity)}" />
    </item>
    <item android:drawable="@drawable/ic_launcher_mark" />
</layer-list>
"""
    )


def outline(path: str) -> list[tuple[float, float]]:
    """A ribbon as a polygon. It consists of one move and cubic curves, which are short enough for a few steps each."""
    if not re.fullmatch(r"M[^A-Za-z]+( C[^A-Za-z]+)+ ?Z", path):
        raise ValueError("The ribbon has other commands than M, C and Z")
    numbers = [float(number) for number in re.findall(r"-?\d+(?:\.\d+)?", path)]
    points = list(zip(numbers[::2], numbers[1::2], strict=True))
    polygon = points[:1]
    for i in range(1, len(points), 3):
        curve = (polygon[-1], *points[i : i + 3])
        for step in range(1, 5):
            t = step / 4
            weights = ((1 - t) ** 3, 3 * t * (1 - t) ** 2, 3 * t**2 * (1 - t), t**3)
            polygon.append(tuple(sum(w * point[axis] for w, point in zip(weights, curve, strict=True)) for axis in (0, 1)))
    return polygon


def simplified(line: list[tuple[float, float]], tolerance: float) -> list[tuple[float, float]]:
    """The fewest of the line's points that it needs to stay this close to all of them (Ramer-Douglas-Peucker)."""
    (x1, y1), (x2, y2) = line[0], line[-1]
    length = math.dist(line[0], line[-1])
    distances = [abs((x2 - x1) * (y - y1) - (y2 - y1) * (x - x1)) / length for x, y in line]
    farthest = max(range(len(line)), key=distances.__getitem__)
    if distances[farthest] <= tolerance:
        return [line[0], line[-1]]
    return simplified(line[: farthest + 1], tolerance)[:-1] + simplified(line[farthest:], tolerance)


def notification_drawable() -> str:
    """Both ribbons are opaque: Android takes only the alpha, and a paler one looks switched off at this size."""
    rear, front = (outline(ribbon.get("d")) for ribbon in mark("stable")[2])
    left, right = min(x for x, _ in rear + front), max(x for x, _ in rear + front)
    scale = NOTIFICATION_MARK / (right - left)
    rear = [(x, y + NOTIFICATION_GAP / scale) for x, y in rear]
    top, bottom = min(y for _, y in rear + front), max(y for _, y in rear + front)
    paths = ""
    for ribbon in (rear, front):
        points = [
            ((x - (left + right) / 2) * scale + NOTIFICATION_SIZE / 2, (y - (top + bottom) / 2) * scale + NOTIFICATION_SIZE / 2)
            for x, y in ribbon
        ]
        # It is closed, so it is simplified in two halves, from its first point to the farthest one and back.
        half = max(range(len(points)), key=lambda i: math.dist(points[0], points[i]))
        points = simplified(points[: half + 1], NOTIFICATION_TOLERANCE)[:-1] + simplified(points[half:], NOTIFICATION_TOLERANCE)[:-1]
        data = "L".join(f"{round(x, 2):g},{round(y, 2):g}" for x, y in points)
        paths += f"""    <path
        android:fillColor="#FFFFFFFF"
        android:pathData="M{data}Z" />
"""
    return (
        HEADER
        + f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{NOTIFICATION_SIZE}dp"
    android:height="{NOTIFICATION_SIZE}dp"
    android:viewportWidth="{NOTIFICATION_SIZE}"
    android:viewportHeight="{NOTIFICATION_SIZE}">
{paths}</vector>
"""
    )


def fill(image: list[list[float]], polygon: list[tuple[float, float]], opacity: float):
    """Adds how much of each pixel the polygon covers."""
    edges = list(zip(polygon, polygon[1:] + polygon[:1], strict=True))
    for line in range(len(image) * SCANLINES):
        y = (line + 0.5) / SCANLINES
        crossings = sorted(
            (x1 + (y - y1) * (x2 - x1) / (y2 - y1), 1 if y2 > y1 else -1)
            for (x1, y1), (x2, y2) in edges
            if (y1 <= y) != (y2 <= y)
        )
        row, winding = image[line // SCANLINES], 0
        for (start, direction), (end, _) in zip(crossings, crossings[1:], strict=False):
            winding += direction
            if winding:
                for x in range(max(0, int(start)), min(len(row), math.ceil(end))):
                    row[x] += opacity * max(0, min(end, x + 1) - max(start, x)) / SCANLINES


def blurred(rows: list[list[float]], deviation: float) -> list[list[float]]:
    """Along the rows, and turned, so that doing it twice blurs both ways."""
    reach = math.ceil(3 * deviation)
    kernel = [math.exp(-(i**2) / (2 * deviation**2)) for i in range(-reach, reach + 1)]
    total = sum(kernel)
    padded = [[0.0] * reach + row + [0.0] * reach for row in rows]
    return [
        [sum(k * v for k, v in zip(kernel, row[x : x + len(kernel)], strict=True)) / total for row in padded]
        for x in range(len(rows[0]))
    ]


def shadow() -> list[bytes]:
    """The alpha of the mark's shadow at full strength, by rows. It is the same for every channel."""
    settings = json.loads((PACKAGE / "shared/shared-tokens.json").read_text(encoding="utf-8"))["shadow"]
    offset, scale, ribbons = mark("stable")
    pixels = SHADOW_SIZE / CANVAS
    image = [[0.0] * SHADOW_SIZE for _ in range(SHADOW_SIZE)]
    for ribbon in ribbons:
        polygon = [
            ((offset + (x + settings["dx"]) * scale) * pixels, (offset + (y + settings["dy"]) * scale) * pixels)
            for x, y in outline(ribbon.get("d"))
        ]
        fill(image, polygon, float(ribbon.get("fill-opacity", 1)))
    deviation = settings["stdDeviation"] * scale * pixels
    return [bytes(round(255 * min(1, value)) for value in row) for row in blurred(blurred(image, deviation), deviation)]


def png(alpha: list[bytes]) -> bytes:
    """White with this [alpha], as gray and alpha of 8 bits each."""

    def chunk(kind: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))

    header = struct.pack(">IIBBBBB", len(alpha[0]), len(alpha), 8, 4, 0, 0, 0)
    rows = b"".join(b"\0" + b"".join(b"\xff" + bytes([value]) for value in row) for row in alpha)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b"")


def drawables() -> dict[str, str]:
    """All but the shadow, by their path in the app's sources."""
    made = {
        "main/res/drawable/ic_launcher_mark.xml": mark_drawable("stable"),
        "main/res/drawable/ic_notification.xml": notification_drawable(),
    }
    for source_set, channel in CHANNELS.items():
        if mark_drawable(channel) != made["main/res/drawable/ic_launcher_mark.xml"]:
            raise ValueError(f"{channel} has a mark of its own, which the flavors cannot share")
        made[f"{source_set}/res/drawable/ic_launcher_background.xml"] = background(channel)
        made[f"{source_set}/res/drawable/ic_launcher_foreground.xml"] = foreground(channel)
    return made


SHADOW = "main/res/drawable-nodpi/ic_launcher_shadow.png"


def main():
    files = {path: text.encode() for path, text in drawables().items()} | {SHADOW: png(shadow())}
    for path, content in files.items():
        (SOURCES / path).parent.mkdir(parents=True, exist_ok=True)
        (SOURCES / path).write_bytes(content)
        print(f"app/src/{path}")


if __name__ == "__main__":
    main()
