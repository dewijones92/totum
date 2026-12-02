#!/usr/bin/env python3
"""The photo half of the format corpus: stills in the formats a phone, a camera and the web produce.

Every picture is drawn here (a gradient, corner marks, a big F that is asymmetric both ways, so a wrong rotation or a
mirror shows at a glance, and its own name), so it is copyright-free and nothing personal is in it. `corpus.py` calls
`build_all` and `verify`; this file holds the table and the recipes.

What cannot be made: Apple's Live Photo (a HEIC plus a separate MOV, paired by an identifier Apple's software writes),
JPEG XL and RAW. A motion photo here is the Google format: a JPEG whose XMP says a short MP4 follows it in the same file.
"""
import json
import shutil
import struct
import subprocess
import tempfile
from dataclasses import dataclass, field
from pathlib import Path

import make_heif

try:
    from PIL import Image, ImageDraw, ImageFont
except ImportError:
    Image = None

LANDSCAPE = (1600, 1200)
PHONE_12MP = (4032, 3024)
SMALL = (480, 320)
FRAMES = 12
MOTION_SECONDS = 1.5
MOTION_TIMESTAMP_US = 750_000
SWAPPING = {5, 6, 7, 8}


@dataclass
class Photo:
    id: str
    ext: str
    kind: str
    size: tuple = LANDSCAPE
    orientation: int = 1
    frames: int = 1
    alpha: bool = False
    why: str = ""
    extra: dict = field(default_factory=dict)

    @property
    def file(self) -> str:
        return "%s.%s" % (self.id, self.ext)

    @property
    def shown(self) -> tuple:
        width, height = self.size
        return (height, width) if self.orientation in SWAPPING else (width, height)


def photos() -> list:
    return [
        Photo("p-jpeg", "jpg", "jpeg", why="the commonest photo there is"),
        Photo("p-jpeg-12mp", "jpg", "jpeg", PHONE_12MP, why="a 12 megapixel phone photo: decode size, memory"),
        Photo("p-jpeg-progressive", "jpg", "jpeg", extra={"progressive": True}, why="a progressive JPEG, common from the web"),
        Photo("p-jpeg-exif3", "jpg", "jpeg", orientation=3, why="EXIF orientation 3: stored upside down, shown upright"),
        Photo("p-jpeg-exif6", "jpg", "jpeg", orientation=6, why="EXIF orientation 6: a phone held upright, the commonest rotated photo"),
        Photo("p-jpeg-exif8", "jpg", "jpeg", orientation=8, why="EXIF orientation 8: a phone turned the other way"),
        Photo("p-png", "png", "png", (1200, 800), alpha=True, why="PNG with transparency (a screenshot, a sticker)"),
        Photo("p-webp", "webp", "webp", why="WebP still"),
        Photo("p-webp-anim", "webp", "webp", SMALL, frames=FRAMES, why="animated WebP (a sticker, a short loop)"),
        Photo("p-gif-anim", "gif", "gif", SMALL, frames=FRAMES, why="animated GIF, the web's loop"),
        Photo("p-apng-anim", "png", "apng", SMALL, frames=FRAMES, why="animated PNG"),
        Photo("p-avif", "avif", "avif", why="AVIF still (Android 12 and later decode it)"),
        Photo("p-heic", "heic", "heic", why="HEIC/HEIF still: what an iPhone and many Samsungs write"),
        Photo("p-motion", "jpg", "motion", why="a Google motion photo: a JPEG with a short MP4 inside the same file",
              extra={"motion_seconds": MOTION_SECONDS}),
    ]


def font(size: int):
    try:
        return ImageFont.load_default(size=size)
    except TypeError:
        return ImageFont.load_default()


def art(size: tuple, label: str, step: int = 0, frames: int = 1, alpha: bool = False):
    width, height = size
    image = Image.new("RGBA" if alpha else "RGB", size, (0, 0, 0, 0) if alpha else (30, 60, 110))
    draw = ImageDraw.Draw(image)
    for y in range(0, height, 4):
        shade = int(40 + 160 * y / height)
        draw.rectangle([0, y, width, y + 4], fill=(shade, 80 + shade // 3, 255 - shade // 2, 255))
    short = min(width, height)
    draw.ellipse([width * 0.55, height * 0.12, width * 0.55 + short * 0.4, height * 0.12 + short * 0.4],
                 fill=(250, 200, 40, 255 if not alpha else 200))
    draw.text((short * 0.08, short * 0.04), "F", fill=(255, 255, 255, 255), font=font(int(short * 0.6)))
    mark = max(8, short // 14)
    draw.rectangle([0, 0, mark, mark], fill=(255, 0, 0, 255))
    draw.rectangle([width - mark, 0, width, mark], fill=(0, 200, 0, 255))
    draw.rectangle([0, height - mark, mark, height], fill=(0, 0, 255, 255))
    draw.rectangle([width - mark, height - mark, width, height], fill=(255, 255, 255, 255))
    draw.text((short * 0.06, height - short * 0.2), label, fill=(255, 255, 255, 255), font=font(max(12, int(short * 0.07))))
    if frames > 1:
        travel = (width - mark * 3) * step // max(1, frames - 1)
        draw.ellipse([travel, height * 0.5, travel + mark * 3, height * 0.5 + mark * 3], fill=(255, 255, 255, 255))
        draw.text((width - short * 0.25, height - short * 0.2), "%d/%d" % (step + 1, frames), fill=(255, 255, 255, 255),
                  font=font(max(12, int(short * 0.08))))
    return image


def exif_bytes(orientation: int):
    exif = Image.Exif()
    exif[0x0112] = orientation
    exif[0x010F] = "Totum corpus"
    exif[0x0110] = "synthetic"
    return exif


def build(photo: Photo, work: Path, out_dir: Path) -> None:
    target = out_dir / photo.file
    if photo.kind == "jpeg":
        image = art(photo.size, photo.id)
        keep = {"quality": 85, "progressive": bool(photo.extra.get("progressive"))}
        if photo.orientation != 1:
            keep["exif"] = exif_bytes(photo.orientation)
        image.save(target, "JPEG", **keep)
    elif photo.kind == "png":
        art(photo.size, photo.id, alpha=photo.alpha).save(target, "PNG")
    elif photo.kind == "webp":
        build_animated(photo, target, "WEBP", {"lossless": False, "quality": 80})
    elif photo.kind == "gif":
        build_animated(photo, target, "GIF", {"loop": 0})
    elif photo.kind == "apng":
        build_animated(photo, target, "PNG", {"loop": 0})
    elif photo.kind == "avif":
        source = work / (photo.id + ".png")
        art(photo.size, photo.id).save(source)
        subprocess.run(
            ["ffmpeg", "-y", "-v", "error", "-i", str(source), "-frames:v", "1", "-c:v", "libaom-av1", "-crf", "30",
             "-cpu-used", "8", "-still-picture", "1", "-pix_fmt", "yuv420p", "-f", "avif", str(target)],
            check=True,
        )
    elif photo.kind == "heic":
        source = work / (photo.id + ".png")
        art(photo.size, photo.id).save(source)
        make_heif.main(["make_heif.py", str(source), str(target)])
    elif photo.kind == "motion":
        build_motion(photo, work, target)
    else:
        raise ValueError("unknown photo kind %s" % photo.kind)


def build_animated(photo: Photo, target: Path, fmt: str, options: dict) -> None:
    if photo.frames <= 1:
        art(photo.size, photo.id).save(target, fmt, **options)
        return
    frames = [art(photo.size, photo.id, step, photo.frames) for step in range(photo.frames)]
    frames[0].save(target, fmt, save_all=True, append_images=frames[1:], duration=100, **options)


def xmp(video_length: int) -> bytes:
    text = (
        '<?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?>'
        '<x:xmpmeta xmlns:x="adobe:ns:meta/" x:xmptk="Totum corpus">'
        '<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">'
        '<rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" '
        'xmlns:Container="http://ns.google.com/photos/1.0/container/" '
        'xmlns:Item="http://ns.google.com/photos/1.0/container/item/" '
        'GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1" '
        'GCamera:MotionPhotoPresentationTimestampUs="%d">'
        '<Container:Directory><rdf:Seq>'
        '<rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" '
        'Item:Padding="0"/></rdf:li>'
        '<rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" '
        'Item:Length="%d" Item:Padding="0"/></rdf:li>'
        '</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta><?xpacket end="w"?>'
    ) % (MOTION_TIMESTAMP_US, video_length)
    return b"http://ns.adobe.com/xap/1.0/\x00" + text.encode("utf-8")


def build_motion(photo: Photo, work: Path, target: Path) -> None:
    still = work / (photo.id + "-still.jpg")
    art(photo.size, photo.id).save(still, "JPEG", quality=85, exif=exif_bytes(1))
    clip = work / (photo.id + "-clip.mp4")
    subprocess.run(
        ["ffmpeg", "-y", "-v", "error", "-f", "lavfi", "-i", "testsrc2=size=1280x960:rate=30:duration=%s" % MOTION_SECONDS,
         "-f", "lavfi", "-i", "anullsrc=r=48000:cl=stereo", "-t", str(MOTION_SECONDS), "-c:v", "libx264", "-preset",
         "veryfast", "-crf", "30", "-pix_fmt", "yuv420p", "-c:a", "aac", "-shortest", "-movflags", "+faststart", str(clip)],
        check=True,
    )
    video = clip.read_bytes()
    jpeg = still.read_bytes()
    segment = xmp(len(video))
    app1 = b"\xff\xe1" + struct.pack(">H", len(segment) + 2) + segment
    if jpeg[:2] != b"\xff\xd8":
        raise ValueError("the still is not a JPEG")
    target.write_bytes(jpeg[:2] + app1 + jpeg[2:] + video)


def build_all(chosen: list, work: Path, out_dir: Path) -> list:
    problems = []
    for photo in chosen:
        try:
            build(photo, work, out_dir)
            problems += ["%s: %s" % (photo.id, p) for p in verify(photo, out_dir / photo.file)]
        except (subprocess.CalledProcessError, ValueError, OSError) as error:
            problems.append("%s: %s" % (photo.id, error))
    return problems


def identify(path: Path) -> dict:
    if shutil.which("identify") is None:
        return {}
    text = subprocess.run(["identify", "-format", "%m %w %h %n", str(path) + "[0]"], capture_output=True, text=True).stdout.split()
    return {"format": text[0], "width": int(text[1]), "height": int(text[2])} if len(text) >= 3 else {}


def verify(photo: Photo, path: Path) -> list:
    problems = []
    if not path.exists() or path.stat().st_size == 0:
        return ["no file"]
    data = path.read_bytes()
    if photo.kind in ("jpeg", "motion"):
        with Image.open(path) as image:
            if image.format != "JPEG" or image.size != photo.size:
                problems.append("is %s %s, expected JPEG %s" % (image.format, image.size, photo.size))
            orientation = image.getexif().get(0x0112, 1)
            if orientation != photo.orientation:
                problems.append("EXIF orientation %s, expected %s" % (orientation, photo.orientation))
        if photo.extra.get("progressive") and b"\xff\xc2" not in data[:4096] and b"\xff\xc2" not in data:
            problems.append("not progressive")
    elif photo.kind in ("webp", "gif", "apng", "png"):
        with Image.open(path) as image:
            want = {"webp": "WEBP", "gif": "GIF", "apng": "PNG", "png": "PNG"}[photo.kind]
            frames = getattr(image, "n_frames", 1)
            if image.format != want or image.size != photo.size or frames != photo.frames:
                problems.append("is %s %s with %d frame(s), expected %s %s with %d" % (
                    image.format, image.size, frames, want, photo.size, photo.frames))
            if photo.alpha and "A" not in image.mode and "transparency" not in image.info:
                problems.append("no transparency")
    elif photo.kind in ("avif", "heic"):
        if data[4:8] != b"ftyp":
            problems.append("not an ISO base media file")
        brand = data[8:12]
        if brand not in (b"avif", b"heic"):
            problems.append("brand %r" % brand)
        found = identify(path)
        if found and (found["width"], found["height"]) != photo.size:
            problems.append("ImageMagick reads %s %sx%s, expected %s" % (found["format"], found["width"], found["height"], photo.size))
        if not found and shutil.which("identify"):
            problems.append("ImageMagick could not read it")
    if photo.kind == "motion":
        offset = data.rfind(b"ftyp") - 4
        length = len(data) - offset
        if b'Item:Length="%d"' % length not in data[:4096 + 1024]:
            problems.append("the XMP says another video length than the %d bytes appended" % length)
        with tempfile.TemporaryDirectory() as folder:
            tail = Path(folder) / "tail.mp4"
            tail.write_bytes(data[offset:])
            probed = subprocess.run(
                ["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_entries", "stream=codec_name", "-of", "csv=p=0",
                 str(tail)], capture_output=True, text=True)
        if "h264" not in probed.stdout:
            problems.append("the appended MP4 is not readable as H.264 (%s)" % probed.stderr.strip()[:80])
    return problems


def expectation(photo: Photo) -> dict:
    shown = photo.shown
    want = {"format": photo.kind if photo.kind != "motion" else "jpeg", "width": photo.size[0], "height": photo.size[1],
            "shown_width": shown[0], "shown_height": shown[1], "orientation": photo.orientation, "frames": photo.frames,
            "alpha": photo.alpha, "motion_video": photo.kind == "motion"}
    return want


def manifest_entry(photo: Photo) -> dict:
    return {"id": photo.id, "file": photo.file, "why": photo.why, "expect": expectation(photo)}


def manifest() -> list:
    return [manifest_entry(photo) for photo in photos()]


if __name__ == "__main__":
    print(json.dumps(manifest(), indent=1))
