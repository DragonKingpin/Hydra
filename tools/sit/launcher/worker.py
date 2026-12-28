"""Drain stdout/stderr separately, including very long SQL messages, without unbounded files."""
import json
import os
import subprocess
import sys
from pathlib import Path
from threading import Thread

import psutil

from catalog import LOGS, STATE, command, environment

LIMIT = 64 * 1024 * 1024


def rotate(path):
    previous = path.with_suffix(".log.1")
    if previous.exists():
        previous.replace(path.with_suffix(".log.2"))
    if path.exists():
        path.replace(previous)


def capture(pipe, path, limit=LIMIT):
    while True:
        chunk = pipe.read1(65536)
        if not chunk:
            return
        while chunk:
            size = path.stat().st_size if path.exists() else 0
            if size >= limit:
                rotate(path)
                size = 0
            count = min(len(chunk), limit - size)
            with path.open("ab") as log:
                log.write(chunk[:count])
            chunk = chunk[count:]


def record(name, process, **extra):
    value = dict(pid=process.pid, created=process.create_time(), **extra)
    target = STATE / (name + ".json")
    tmp = target.with_suffix(".tmp")
    tmp.write_text(json.dumps(value), encoding="utf-8")
    tmp.replace(target)


def main(name):
    cwd, args = command(name)
    directory = LOGS / name
    directory.mkdir(exist_ok=True)
    env = environment(name)
    with subprocess.Popen(args, cwd=cwd, env=env, stdin=subprocess.DEVNULL,
                          stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                          creationflags=subprocess.CREATE_NO_WINDOW) as child:
        proc = psutil.Process(child.pid)
        record(name, proc, worker=os.getpid())
        threads = [Thread(target=capture, args=(src, directory / (kind + ".log")))
                   for src, kind in ((child.stdout, "stdout"), (child.stderr, "stderr"))]
        for thread in threads:
            thread.start()
        code = child.wait()
        for thread in threads:
            thread.join()
        record(name, proc, exit=code)


if __name__ == "__main__":
    main(sys.argv[1])
