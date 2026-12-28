"""Windows Mini SIT controller; never stop a process identified by its name or port alone."""
import argparse
import json
import msvcrt
import subprocess
import sys
import time
from pathlib import Path

import psutil

from catalog import (DATA, DEPENDS, LOGS, PORTS, PROFILES, PYTHON, REMOTE, STATE,
                     TOOLS, command, connect)
from health import drain, probe, remote_change, remote_state, verify_files


def ports():
    return {s.laddr.port: s.pid for s in psutil.net_connections("tcp") if s.status == psutil.CONN_LISTEN}


def identify(name, saved):
    proc = psutil.Process(saved["pid"])
    cwd, argv = command(name)
    if abs(proc.create_time() - saved["created"]) > .00001:
        raise RuntimeError("PID reused")
    if Path(proc.exe()) != Path(argv[0]) or proc.cmdline()[1:] != list(map(str, argv[1:])):
        raise RuntimeError("Executable or arguments changed")
    if name != "mysql" and Path(proc.cwd()) != cwd:
        raise RuntimeError("Working directory changed")
    if name in ("master", "edge"):
        children = [c for c in proc.children() if c.cmdline() == proc.cmdline()
                    and Path(c.exe()) == TOOLS / "Python/py314_x64/python.exe" and Path(c.cwd()) == cwd]
        if len(children) != 1:
            raise RuntimeError("Unexpected Python child")
        return children[0]
    return proc


def inspect(name, listeners=None):
    if name in REMOTE:
        return remote_state(name)
    if listeners is None:
        listeners = ports()
    owners = {listeners.get(port) for port in PORTS[name]} - {None}
    file = STATE / (name + ".json")
    stored = json.loads(file.read_text(encoding="utf-8")) if file.exists() else None
    if not stored or "exit" in stored or not psutil.pid_exists(stored["pid"]):
        if owners:
            return "UNMANAGED", str(sorted(owners))
        if name == "edge":
            for p in psutil.process_iter(["cmdline"]):
                args = p.info["cmdline"] or []
                if "odin_serpent.bootstrap.edge" not in args or "--config" not in args:
                    continue
                paths = args[args.index("--config") + 1:]
                if paths and Path(paths[0]) == command(name)[1][-1]:
                    return "UNMANAGED", str(p.pid)
        return "STOPPED", "-"
    try:
        proc = identify(name, stored)
    except (psutil.Error, RuntimeError):
        return "CONFLICT", str(stored["pid"])
    if owners - {proc.pid}:
        return "CONFLICT", str(sorted(owners))
    if not all(listeners.get(port) == proc.pid for port in PORTS[name]):
        return "STARTING", str(proc.pid)
    return "READY", str(proc.pid)


def ready(name, timeout=95):
    deadline = time.monotonic() + timeout
    reason = "startup timeout"
    while time.monotonic() < deadline:
        state, pid = inspect(name)
        if state == "READY":
            try:
                print(f"{name}: READY {pid} {probe(name)}", flush=True)
                return
            except Exception as exc:
                reason = type(exc).__name__
        if state == "STOPPED" and name not in REMOTE:
            file = STATE / (name + ".json")
            if file.exists() and "exit" in json.loads(file.read_text(encoding="utf-8")):
                reason = "process exited during startup"
                break
        time.sleep(1)
    raise RuntimeError(f"{name}: {reason}; check logs/{name}")


def launch(name):
    state, pid = inspect(name)
    if state in ("READY", "STARTING"):
        ready(name, 95 if state == "STARTING" else 15)
        return
    if state != "STOPPED":
        raise RuntimeError(f"{name} {state} {pid}")
    print(f"Starting {name}", flush=True)
    if name in REMOTE:
        remote_change(name, True)
    else:
        if name == "mysql" and not (DATA / "mysql/primary/auto.cnf").is_file():
            raise RuntimeError("Missing SIT data; no implicit initialization")
        (STATE / (name + ".json")).unlink(missing_ok=True)
        with (LOGS / "worker.log").open("ab") as err:
            worker = subprocess.Popen([PYTHON, "-B", "-X", "utf8", Path(__file__).with_name("worker.py"), name],
                cwd=STATE, stdin=subprocess.DEVNULL, stdout=err, stderr=err,
                creationflags=subprocess.CREATE_NO_WINDOW | subprocess.CREATE_NEW_PROCESS_GROUP)
        time.sleep(.6)
        if worker.poll() is not None:
            raise RuntimeError(f"{name}: worker exited, check logs/worker.log")
    ready(name, 180 if name.endswith("-fe") else 95)


def stop(name):
    state, pid = inspect(name)
    if state == "STOPPED":
        return
    if state not in ("READY", "STARTING"):
        raise RuntimeError(f"Refusing to stop {name}: {state}")
    print(f"Stopping {name} {pid}", flush=True)
    if name in REMOTE:
        remote_change(name, False)
    else:
        file = STATE / (name + ".json")
        saved = json.loads(file.read_text(encoding="utf-8"))
        process = identify(name, saved)
        if process.pid != int(pid):
            raise RuntimeError("Process changed")
        if name == "mysql":
            with connect() as db, db.cursor() as cur:
                cur.execute("SHUTDOWN")
        else:
            process.terminate()
        process.wait(timeout=40)
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline and "exit" not in json.loads(file.read_text(encoding="utf-8")):
            time.sleep(.2)
    if inspect(name)[0] != "STOPPED":
        raise RuntimeError(f"Not stopped: {name}")


def closure(names):
    selected = set(names)
    for name in reversed(PORTS):
        if name in selected:
            selected.update(DEPENDS[name])
    return [n for n in PORTS if n in selected]


def status(names, doctor):
    listeners = ports()
    online = set()
    failed = False
    for name in names:
        detail = ""
        try:
            state, pid = inspect(name, listeners)
            if state == "READY":
                online.add(name)
                try:
                    detail = probe(name)
                except Exception as exc:
                    state, detail = "DEGRADED", type(exc).__name__
        except Exception as exc:
            state, pid, detail = "UNKNOWN", "-", type(exc).__name__
        failed |= state not in ("READY", "STOPPED")
        print(f"{name:12s} {state:10s} {pid:8s} {','.join(map(str, PORTS[name])):19s} {detail}", flush=True)
    if doctor:
        verify_files()
        drain(online)
        print("Configuration and drain checks passed")
    return int(failed)


def execute(args):
    names = [args.service] if args.service else closure(PROFILES[args.profile])
    if args.action == "gc":
        from cleanup import collect
        collect(args.apply)
        return 0
    if args.action in ("status", "doctor"):
        return status(names, args.action == "doctor")
    if args.action in ("restart", "start"):
        verify_files()
    if args.action in ("restart", "stop"):
        listeners = ports()
        states = {n: inspect(n, listeners)[0] for n in PORTS}
        for n, state in states.items():
            if n in names and state not in ("READY", "STOPPED", "STARTING"):
                raise RuntimeError(f"Unverified service: {n} {state}")
            if n not in names and state != "STOPPED" and set(closure([n])).intersection(names):
                raise RuntimeError(f"Stop dependent {n} first")
        online = {n for n in PORTS if states[n] == "READY"}
        drain(online)
        for n in reversed(names):
            if n in ("processor", "edge", "shadow") and n in online:
                drain(online)
            stop(n)
            online.discard(n)
    if args.action in ("start", "restart"):
        for n in closure(names):
            launch(n)
    return 0


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("action", type=str.lower, choices="status start stop restart doctor gc".split())
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--profile", default="full", type=str.lower, choices=PROFILES)
    group.add_argument("--service", choices=PORTS)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with (STATE / "manager.lock").open("a+b") as lock:
        lock.seek(0)
        msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
        return execute(args)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as error:
        print("SIT:", str(error) if isinstance(error, RuntimeError) else type(error).__name__, file=sys.stderr)
        sys.exit(1)
