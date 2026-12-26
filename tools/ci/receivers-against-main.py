#!/usr/bin/env python3
"""Says for every row of the receiver matrix whether it is the same as on main, better or worse.

receivers-against-main.py <folder of this run> <folder of main's run>, each with <receiver>/table.md in it.
"""
import sys
from pathlib import Path

WORKS = {"✅", "🎉"}
NOT_TRIED = "➖"


def rows(table):
    cells = [[cell.strip() for cell in line.strip().strip("|").split("|")]
             for line in table.splitlines() if line.startswith("|") and not line.startswith("|---")]
    if not cells:
        return {}
    steps = cells[0][1:]
    return {row[0]: dict(zip(steps, row[1:])) for row in cells[1:]}


def against(now, before):
    if before is None:
        return "🆕 main has no such row"
    both = [step for step in now if NOT_TRIED not in (now[step], before.get(step, NOT_TRIED))]
    worse = [step for step in both if before[step] in WORKS and now[step] not in WORKS]
    better = [step for step in both if before[step] not in WORKS and now[step] in WORKS]
    dropped = [step for step in before if before[step] in WORKS and now.get(step, NOT_TRIED) == NOT_TRIED]
    said = [f"❌ worse: {', '.join(worse)}"] if worse else []
    said += [f"⚠️ no longer tried: {', '.join(dropped)}"] if dropped else []
    said += [f"🎉 better: {', '.join(better)}"] if better else []
    return "; ".join(said) or "same as main"


def tables(folder):
    return {path.parent.name: rows(path.read_text(encoding="utf-8")) for path in sorted(Path(folder).glob("**/table.md"))}


def report(now, main):
    lines = ["### Against main", ""]
    if not main:
        return "\n".join(lines + ["main has no run of the matrix to compare with."])
    lines += ["| receiver | what | against main |", "|---|---|---|"]
    for receiver, kinds in now.items():
        for kind, cells in kinds.items():
            lines.append(f"| {receiver} | {kind} | {against(cells, main.get(receiver, {}).get(kind))} |")
    gone = [f"{receiver}, {kind}" for receiver, kinds in main.items() if receiver in now
            for kind in kinds if kind not in now[receiver]]
    lines += [f"| {where.split(', ')[0]} | {where.split(', ', 1)[1]} | ❌ this row is gone |" for where in gone]
    lines += [f"| {receiver} | everything | ❌ did not start |" for receiver in main if receiver not in now]
    return "\n".join(lines)


if __name__ == "__main__":
    print(report(tables(sys.argv[1]), tables(sys.argv[2])))
