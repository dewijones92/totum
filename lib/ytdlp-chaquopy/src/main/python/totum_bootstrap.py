"""Runs before totum_ytdlp imports yt-dlp, to optionally shadow the bundled
yt-dlp with a newer wheel downloaded at runtime (see YtDlpUpdater).

yt-dlp is pure Python and breaks whenever YouTube changes, but ships fixes
almost daily. Prepending a downloaded wheel to sys.path lets a fix take effect
on the next app start without rebuilding the app.
"""
import importlib
import json
import sys

_SHADOWED = ("yt_dlp", "yt_dlp_ejs", "totum_ytdlp")


def activate(wheel_path, solver_wheel_path=None):
    """Prepend a yt-dlp wheel (and optionally its yt-dlp-ejs wheel) so `import
    yt_dlp` resolves to it instead of the bundled copy. Returns JSON: `active`
    says whether the update is now in use, `detail` why not, and `yt_dlp`,
    `solver`, `required` the versions involved. Either way the bundled copy
    stays importable.
    """
    if not wheel_path:
        return _answer(False, "no update is cached")
    added = [wheel_path] + ([solver_wheel_path] if solver_wheel_path else [])
    for path in reversed(added):
        sys.path.insert(0, path)
    try:
        bridge = importlib.import_module("totum_ytdlp")
        support = bridge.solver_support(fresh=True)
        if support["ok"]:
            return _answer(True, "", support)
        return _rollback(added, support["detail"], support)
    except Exception as e:  # noqa: BLE001
        return _rollback(added, "the update does not import: {}: {}".format(type(e).__name__, e))


def _rollback(added, detail, support=None):
    for path in added:
        if path in sys.path:
            sys.path.remove(path)
    for name in [n for n in sys.modules if n in _SHADOWED or n.split(".")[0] in _SHADOWED]:
        del sys.modules[name]
    return _answer(False, detail, support)


def _answer(active, detail, support=None):
    support = support or {}
    return json.dumps({
        "active": active,
        "detail": detail,
        "yt_dlp": support.get("yt_dlp"),
        "solver": support.get("solver"),
        "required": support.get("required"),
    })
