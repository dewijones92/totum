"""Just enough EBML (Matroska) to read a file's top-level layout and to rewrite it.

Used by `mkv_relayout.py` (move a Matroska file's Tracks) and `corpus.py` (check that a file really has the
awkward layout it claims). Elements are read from a bytes object; the corpus files are a few megabytes.
"""
from dataclasses import dataclass

EBML_HEADER = 0x1A45DFA3
SEGMENT = 0x18538067
SEEK_HEAD = 0x114D9B74
SEEK = 0x4DBB
SEEK_ID = 0x53AB
SEEK_POSITION = 0x53AC
INFO = 0x1549A966
TRACKS = 0x1654AE6B
CLUSTER = 0x1F43B675
CUES = 0x1C53BB6B
CUE_POINT = 0xBB
CUE_TIME = 0xB3
CUE_TRACK_POSITIONS = 0xB7
CUE_CLUSTER_POSITION = 0xF1
TAGS = 0x1254C367
CHAPTERS = 0x1043A770
ATTACHMENTS = 0x1941A469
VOID = 0xEC

NAMES = {
    EBML_HEADER: "EBML",
    SEGMENT: "Segment",
    SEEK_HEAD: "SeekHead",
    INFO: "Info",
    TRACKS: "Tracks",
    CLUSTER: "Cluster",
    CUES: "Cues",
    TAGS: "Tags",
    CHAPTERS: "Chapters",
    ATTACHMENTS: "Attachments",
    VOID: "Void",
}

UNKNOWN = None


@dataclass(frozen=True)
class Element:
    id: int
    start: int
    data_start: int
    data_end: int
    size_width: int
    unknown_size: bool

    @property
    def name(self) -> str:
        return NAMES.get(self.id, hex(self.id))

    @property
    def total(self) -> int:
        return self.data_end - self.start


def read_id(buf: bytes, pos: int) -> tuple:
    first = buf[pos]
    width = 1
    mask = 0x80
    while width <= 4 and not first & mask:
        width += 1
        mask >>= 1
    if width > 4:
        raise ValueError("bad element id at %d" % pos)
    return int.from_bytes(buf[pos:pos + width], "big"), pos + width


def read_size(buf: bytes, pos: int) -> tuple:
    first = buf[pos]
    width = 1
    mask = 0x80
    while width <= 8 and not first & mask:
        width += 1
        mask >>= 1
    if width > 8:
        raise ValueError("bad element size at %d" % pos)
    value = first & (mask - 1)
    for byte in buf[pos + 1:pos + width]:
        value = (value << 8) | byte
    unknown = value == (1 << (7 * width)) - 1
    return (UNKNOWN if unknown else value), pos + width, width


def children(buf: bytes, start: int, end: int) -> list:
    out = []
    pos = start
    while pos < end:
        element_id, after_id = read_id(buf, pos)
        size, data_start, width = read_size(buf, after_id)
        data_end = end if size is UNKNOWN else min(data_start + size, end)
        out.append(Element(element_id, pos, data_start, data_end, width, size is UNKNOWN))
        pos = data_end
    return out


def encode_id(element_id: int) -> bytes:
    length = (element_id.bit_length() + 7) // 8
    return element_id.to_bytes(length, "big")


def encode_size(size: int, width: int = 0) -> bytes:
    needed = 1
    while size >= (1 << (7 * needed)) - 1:
        needed += 1
    width = max(width, needed)
    if width > 8:
        raise ValueError("size %d does not fit EBML" % size)
    return ((1 << (7 * width)) | size).to_bytes(width, "big")


def encode_uint(value: int) -> bytes:
    length = max(1, (value.bit_length() + 7) // 8)
    return value.to_bytes(length, "big")


def element(element_id: int, payload: bytes, size_width: int = 0) -> bytes:
    return encode_id(element_id) + encode_size(len(payload), size_width) + payload


def void(total: int) -> bytes:
    """A Void element that is exactly `total` bytes, header included."""
    if total < 2:
        raise ValueError("a Void is at least 2 bytes")
    for size_width in range(1, 9):
        data = total - 1 - size_width
        if data >= 0 and data < (1 << (7 * size_width)) - 1:
            return encode_id(VOID) + encode_size(data, size_width) + bytes(data)
    raise ValueError("cannot make a %d byte Void" % total)


def segment_of(buf: bytes) -> Element:
    top = children(buf, 0, len(buf))
    found = [e for e in top if e.id == SEGMENT]
    if not found:
        raise ValueError("no Segment in this file")
    return found[0]


def top_level_names(buf: bytes) -> list:
    """Names of the Segment's children in file order, e.g. ['SeekHead','Void','Info','Tracks','Cluster',...]."""
    segment = segment_of(buf)
    return [e.name for e in children(buf, segment.data_start, segment.data_end)]


def seek_targets(buf: bytes, seek_head: Element) -> dict:
    """{element id: position relative to the Segment's data} from a SeekHead."""
    found = {}
    for seek in children(buf, seek_head.data_start, seek_head.data_end):
        if seek.id != SEEK:
            continue
        fields = {c.id: c for c in children(buf, seek.data_start, seek.data_end)}
        if SEEK_ID in fields and SEEK_POSITION in fields:
            target = int.from_bytes(buf[fields[SEEK_ID].data_start:fields[SEEK_ID].data_end], "big")
            found[target] = int.from_bytes(buf[fields[SEEK_POSITION].data_start:fields[SEEK_POSITION].data_end], "big")
    return found


def element_at(buf: bytes, pos: int) -> Element:
    """The element that starts at `pos`."""
    return children(buf, pos, len(buf))[0]
