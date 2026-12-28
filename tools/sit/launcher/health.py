"""Readiness and drain checks for WOLF Mini SIT only."""
import http.client
import json
import subprocess
from pathlib import Path

from catalog import CONFIG, DATA, PORTS, PROCESSORS, REMOTE, SETUP, config, connect


def api(port, path):
    client = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
    try:
        client.request("GET", path)
        response = client.getresponse()
        if response.status != 200:
            raise RuntimeError(f"HTTP {port}: {response.status}")
        body = json.loads(response.read())
        return body.get("data", body)
    finally:
        client.close()


def processors():
    data = api(11183, "/api/v2/task/processors?page=1&limit=100")
    if len(data["records"]) != data["total"]:
        raise RuntimeError("Incomplete Odin processor list")
    return {p["processorName"]: p for p in data["records"]}


def kernel():
    return api(16799, "/api/hercules/system/kernel")


def route(port):
    url = api(port, "/__RED__/locate?path=/root-hypha/artifacts")["targetBaseUrl"]
    if url != "http://127.0.0.1:15481":
        raise RuntimeError(f"Unexpected storage destination on {port}")
    return url


def verify_files():
    for role in ("shuttle", "shadow"):
        cfg = config(CONFIG / role / "system/setup/spartanian/RedShuttleKernel.json5")
        if {v["baseUrl"] for v in cfg["targets"]} != {"http://127.0.0.1:15481"}:
            raise RuntimeError(f"Invalid {role} storage route")
    for role in ("shadow", "titan"):
        cfg = config(CONFIG / role / "system/setup/config.json5")
        for db in cfg["System"]["Middleware"]["RDBs"]["Databases"].values():
            if (db["host"], db["port"]) != ("127.0.0.1", 13371):
                raise RuntimeError(f"Unexpected {role} database")
    hc = config(CONFIG / "hercules/config.json5")["system"]
    db = hc["datasource"]["mysql"]
    if (db["host"], db["port"]) != ("127.0.0.1", 13371):
        raise RuntimeError("Unexpected Hercules database")
    prefix = "uofs://b-serverwolf:15477/root-hypha/artifacts/"
    roots = config(SETUP / "lords/odin.json5")["executionAdapters"]
    for eng, task in (("hercules", "SPARK_JAR"), ("serpent", "PY_DATA_PROC_PACKAGE")):
        root = roots[eng]["processing"]["tasks"][task]["packageRoot"]
        if root != prefix + eng:
            raise RuntimeError(f"Invalid {eng} package root")
        if eng == "hercules":
            if hc["packageStorage"]["root"] != root or hc["packageStorage"]["allowedRoots"] != [root]:
                raise RuntimeError("Inconsistent Hercules package roots")
        else:
            for fn in ("serpent.json5", "edge.json5"):
                proc = config(SETUP / fn)["System"]["Serpent"]["Processing"]
                if proc["packageStorage"]["allowedRoots"] != [root] or not (
                        DATA in Path(proc["root"]).resolve().parents):
                    raise RuntimeError("Inconsistent Serpent package paths")


def drain(online):
    if "mysql" in online:
        with connect() as db, db.cursor() as cur:
            for sql in ("SELECT COUNT(*) FROM hydranium.hydra_task_instances WHERE finish_time IS NULL",
                        "SELECT COUNT(*) FROM hydranium.odin_task_instance_exec WHERE finish_time IS NULL",
                        "SELECT COUNT(*) FROM hydranium.hydra_task_task_node WHERE enable=1 AND schedule_type='Cycle'",
                        "SELECT COUNT(*) FROM hydranium.hydra_uofs_journal "
                        "WHERE journal_status NOT IN ('COMMITTED','FAILED','ABORTED')"):
                cur.execute(sql)
                if cur.fetchone()[0]:
                    raise RuntimeError("SIT work in flight or periodic scheduling enabled; drain first")
    if "shadow" in online and any(p["queueUsedCapacity"] != 0 for p in processors().values()):
        raise RuntimeError("SIT queue not empty")
    if "hercules" in online:
        data = kernel()
        if (any(data["ledger"][k] != 0 for k in ("unfinished", "claimed", "review"))
                or (data["report"] is None and "processor" in online)
                or (data["report"] is not None and any(
                    data["report"][k] != 0 for k in ("active", "pending", "review")))
                or api(16799, "/api/hercules/compute/overview")["running"] != 0
                or data["titan"]["counts"]["runningTaskCount"] != 0):
            raise RuntimeError("Hercules or Titan has pending work")


def ssh(*args):
    result = subprocess.run(["ssh.exe", "-o", "BatchMode=yes", "-o", "StrictHostKeyChecking=yes",
                             "-o", "ConnectTimeout=5", "b-lizard-dw-master", *args],
                            capture_output=True, text=True, timeout=40, creationflags=subprocess.CREATE_NO_WINDOW)
    if result.returncode:
        raise RuntimeError("Lizard command failed; check the SIT user unit")
    return result.stdout.strip()


def remote_state(name):
    unit, directory = REMOTE[name]
    output = ssh("systemctl --user show", unit, "-p Id -p LoadState -p WorkingDirectory -p ActiveState",
                 "-p MainPID -p Transient -p ExecStart || test $? = 4")
    props = dict(line.split("=", 1) for line in output.splitlines() if "=" in line)
    if props.get("LoadState") == "not-found":
        return "STOPPED", "-"
    if (props.get("Id") != unit or props.get("WorkingDirectory") != directory
            or props.get("Transient") != "yes" or "HerculesProcessorBoot" not in props.get("ExecStart", "")
            or ("--sentinel-only" in props["ExecStart"]) != (name == "sentinel")):
        return "CONFLICT", "-"
    return ("READY" if props["ActiveState"] == "active" else "DEGRADED"), props["MainPID"]


def remote_change(name, start):
    unit, directory = REMOTE[name]
    state, _ = remote_state(name)
    if start and state == "STOPPED":
        options = "-Xmx512m -Dfile.encoding=UTF-8" if name == "processor" else "-Xmx128m"
        ssh("systemd-run --user --quiet --unit=" + unit, "--working-directory=" + directory,
            "--collect", "--property=SuccessExitStatus=143",
            "/usr/bin/java", options, "-cp 'app/host.jar:lib/*'",
            "com.walnut.hercules.processor.boot.HerculesProcessorBoot",
            "--sentinel-only" if name == "sentinel" else "")
    elif not start and state == "READY":
        ssh("systemctl --user stop", unit)
    else:
        raise RuntimeError(f"{name} state changed: {state}")


def probe(name):
    if name == "mysql":
        connect().close()
        return "UUID OK"
    if name == "titan":
        mounts = api(15480, "/api/storage/mount-point/list")["records"]
        paths = {m["path"] for m in mounts if m["status"] == "READY"}
        if not {"/root@titan-dw-lab/warehouse", "/root@hypha/artifacts"} <= paths:
            raise RuntimeError("Missing expected SIT mounts")
        return f"mounts={len(paths)}"
    if name in ("shadow", "shuttle"):
        if name == "shadow":
            processors()
        return route(15477 if name == "shadow" else 25477)
    if name == "hercules":
        data = kernel()
        if data["report"] is None:
            return "waiting for processor"
        return " ".join(f"{k}={data['report'][k]}" for k in ("active", "pending", "review"))
    if name == "master":
        v = api(16783, "/api/serpent/overview")
        if v["master"]["status"] != "Running":
            raise RuntimeError("Serpent not ready")
        return f"online={v['edges']['online']}"
    if name in PROCESSORS:
        row = processors()[PROCESSORS[name]]
        if row["rpcReadyStatusName"] != "Running" or row["sessionCount"] < 1:
            raise RuntimeError("Waiting for Odin session")
        return f"sessions={row['sessionCount']} queue={row['queueUsedCapacity']}"
    if name.endswith("-fe"):
        conn = http.client.HTTPConnection("127.0.0.1", PORTS[name][0], timeout=6)
        try:
            conn.request("GET", "/")
            if conn.getresponse().status != 200:
                raise RuntimeError("Dev server starting")
        finally:
            conn.close()
    return ""
