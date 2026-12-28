"""Explicitly opted-in scratch directories and inactive log segments only."""
import stat
import time
import psutil

from catalog import LOGS, PORTS, REMOTE, ROOT


def plain(path):
    return not (path.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT)


def safe_tree(path):
    if not plain(path) or path.resolve() != path:
        raise RuntimeError(f"Unexpected link: {path}")
    if path.is_dir():
        for child in path.iterdir():
            yield from safe_tree(child)
    yield path


def candidates():
    now = time.time()
    total = 0
    history = []
    for name in PORTS.keys() - REMOTE.keys():
        folder = LOGS / name
        if not folder.is_dir() or folder.resolve() != folder:
            continue
        for kind in ("stdout", "stderr"):
            for suffix in ("", ".1", ".2"):
                file = folder / (kind + ".log" + suffix)
                if file.is_file() and plain(file):
                    item = file.stat()
                    total += item.st_size
                    if suffix:
                        history.append((item.st_mtime, file, item.st_size, 7 if kind == "stderr" else 3))
    for stamp, file, size, days in sorted(history):
        if now - stamp > days * 86400 or total > 1024**3:
            total -= size
            yield file
    for pattern in ("temp/*/*/.reclaimable", "tests/*/*/*/.reclaimable"):
        for marker in ROOT.glob(pattern):
            if marker.resolve() != marker or not plain(marker) or not marker.is_file() or marker.stat().st_size:
                continue
            if now - marker.stat().st_mtime < 3600:
                continue
            target = marker.parent
            if any(str(target).lower() in " ".join([proc.info["cwd"] or "", *(proc.info["cmdline"] or [])]).lower()
                   for proc in psutil.process_iter(["cwd", "cmdline"])):
                continue
            yield target


def collect(apply):
    total = 0
    for target in candidates():
        entries = list(safe_tree(target))
        size = sum(p.stat().st_size for p in entries if p.is_file())
        print("REMOVE" if apply else "PLAN", target.relative_to(ROOT), size)
        if apply:
            for path in entries:
                if path.is_dir():
                    path.rmdir()
                else:
                    path.unlink()
        total += size
    print("Removed" if apply else "Candidates", f"{total / 1024**2:.2f} MiB")
