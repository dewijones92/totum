#!/usr/bin/env python3
"""Move a Matroska file's Tracks element to where some torrent releases keep it.

Reports 20261107 to 20261111 (diagnostics #187): a 5.5 GB MKV whose Tracks element came after its first cluster,
reached only through the SeekHead, left Media3 with no tracks. ffmpeg and mkvmerge always write Tracks first, so
the awkward layout is made here by moving the element in an ordinary file:

  tracks-end             Segment: SeekHead, Void, Info, Void(was Tracks), Cluster..., Tracks, Cues
  tracks-after-cluster1  Segment: SeekHead, Void, Info, Void(was Tracks), Cluster 1, Tracks, Cluster 2..., Cues

The old Tracks is replaced by a Void of the same size so the clusters before the new place do not move. After
`tracks-after-cluster1` the later clusters shift, so the Cues are rewritten with their new cluster positions. The
SeekHead is patched to point at everything's new place, and the Segment's size is rewritten. Nothing else changes:
the same frames, in the same clusters.

Usage: mkv_relayout.py MODE IN.mkv OUT.mkv
"""
import sys
from pathlib import Path

import ebml

MODES = ("tracks-end", "tracks-after-cluster1")


def _first(kids, element_id):
    return next((k for k in kids if k.id == element_id), None)


def _reencode_cues(data: bytes, cues: ebml.Element, moved: dict) -> bytes:
    """Rewrites every CueClusterPosition through `moved` ({old position: new position}, Segment-relative)."""

    def walk(element_id: int, start: int, end: int, width: int) -> bytes:
        masters = (ebml.CUES, ebml.CUE_POINT, ebml.CUE_TRACK_POSITIONS)
        body = b""
        for child in ebml.children(data, start, end):
            if child.id in masters:
                body += walk(child.id, child.data_start, child.data_end, child.size_width)
            elif child.id == ebml.CUE_CLUSTER_POSITION:
                old = int.from_bytes(data[child.data_start:child.data_end], "big")
                new = moved.get(old, old)
                body += ebml.element(child.id, ebml.encode_uint(new), child.size_width)
            else:
                body += data[child.start:child.data_end]
        return ebml.element(element_id, body, width)

    return walk(ebml.CUES, cues.data_start, cues.data_end, cues.size_width)


def _rewrite_seek_head(data: bytes, parts: list, placed: dict) -> None:
    """Points every SeekHead entry at its element's new place, in 8-byte positions.

    ffmpeg writes positions in as few bytes as they need, so a position that grows would not fit. The SeekHead
    is rebuilt wider and the Void behind it shrinks by the same amount, so nothing after them moves.
    """
    if parts[0][0] != ebml.SEEK_HEAD or parts[1][0] != ebml.VOID:
        raise ValueError("expected the Segment to start with a SeekHead and then a Void, as ffmpeg writes it")
    old = ebml.element_at(parts[0][1], 0)
    targets = ebml.seek_targets(parts[0][1], old)
    entries = b""
    for target, position in targets.items():
        entries += ebml.element(
            ebml.SEEK,
            ebml.element(ebml.SEEK_ID, ebml.encode_id(target))
            + ebml.element(ebml.SEEK_POSITION, placed.get(target, position).to_bytes(8, "big")),
        )
    seek_head = ebml.element(ebml.SEEK_HEAD, entries)
    room = len(parts[1][1]) - (len(seek_head) - len(parts[0][1]))
    if room != 0 and room < 2:
        raise ValueError("the Void behind the SeekHead is too small for the wider SeekHead")
    parts[0][1] = seek_head
    parts[1][1] = ebml.void(room) if room else b""


def relayout(data: bytes, mode: str) -> bytes:
    if mode not in MODES:
        raise ValueError("mode is one of %s" % ", ".join(MODES))
    segment = ebml.segment_of(data)
    kids = ebml.children(data, segment.data_start, segment.data_end)
    tracks = _first(kids, ebml.TRACKS)
    if tracks is None:
        raise ValueError("this file has no Tracks element")
    if sum(1 for k in kids if k.id == ebml.SEEK_HEAD) != 1:
        raise ValueError("expected exactly one SeekHead (ffmpeg writes one)")
    cluster_ids = [k for k in kids if k.id == ebml.CLUSTER]
    if not cluster_ids:
        raise ValueError("this file has no Cluster")
    tracks_raw = data[tracks.start:tracks.data_end]

    parts = []
    for k in kids:
        raw = data[k.start:k.data_end]
        if k is tracks:
            parts.append([ebml.VOID, ebml.void(len(raw)), None])
        else:
            parts.append([k.id, raw, k.start - segment.data_start])
    moved_tracks = [ebml.TRACKS, tracks_raw, None]
    cues_at = next((i for i, p in enumerate(parts) if p[0] == ebml.CUES), len(parts))
    first_cluster_at = next(i for i, p in enumerate(parts) if p[0] == ebml.CLUSTER)
    parts.insert(cues_at if mode == "tracks-end" else first_cluster_at + 1, moved_tracks)

    moved = {}
    offset = 0
    for part in parts:
        if part[0] == ebml.CLUSTER:
            moved[part[2]] = offset
        offset += len(part[1])

    cues_part = next((p for p in parts if p[0] == ebml.CUES), None)
    if cues_part is not None and any(old != new for old, new in moved.items()):
        cues_part[1] = _reencode_cues(data, _first(kids, ebml.CUES), moved)

    placed = {}
    offset = 0
    for part in parts:
        placed.setdefault(part[0], offset)
        offset += len(part[1])

    _rewrite_seek_head(data, parts, placed)
    body = b"".join(p[1] for p in parts)

    head = data[:segment.start] + ebml.encode_id(ebml.SEGMENT)
    if segment.unknown_size:
        head += bytes([0x01]) + b"\xff" * 7
    else:
        head += ebml.encode_size(len(body), segment.size_width)
    return head + bytes(body) + data[segment.data_end:]


def layout_report(data: bytes) -> dict:
    """Facts about where things are, to check a file really has the layout it is meant to."""
    segment = ebml.segment_of(data)
    kids = ebml.children(data, segment.data_start, segment.data_end)
    names = [k.name for k in kids]
    tracks_at = names.index("Tracks") if "Tracks" in names else None
    cluster_at = [i for i, n in enumerate(names) if n == "Cluster"]
    seek = _first(kids, ebml.SEEK_HEAD)
    targets = ebml.seek_targets(data, seek) if seek else {}
    by_start = {k.start - segment.data_start: k.id for k in kids}
    seek_ok = all(by_start.get(position) == target for target, position in targets.items())
    return {
        "order": names,
        "segment_size_unknown": segment.unknown_size,
        "has_cues": "Cues" in names,
        "has_seek_head": seek is not None,
        "seek_head_points_at_the_right_elements": seek_ok,
        "seek_head_names_tracks": ebml.TRACKS in targets,
        "tracks_before_first_cluster": tracks_at is not None and bool(cluster_at) and tracks_at < cluster_at[0],
        "tracks_after_first_cluster": tracks_at is not None and bool(cluster_at) and tracks_at > cluster_at[0],
        "tracks_after_last_cluster": tracks_at is not None and bool(cluster_at) and tracks_at > cluster_at[-1],
        "clusters": len(cluster_at),
    }


def main(argv: list) -> int:
    if len(argv) != 4 or argv[1] not in MODES:
        print(__doc__)
        return 2
    source, target = Path(argv[2]), Path(argv[3])
    target.write_bytes(relayout(source.read_bytes(), argv[1]))
    print("%s: %s" % (target, layout_report(target.read_bytes())["order"][:12]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
