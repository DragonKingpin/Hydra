"""The local SIT catalog. Paths are relative to the installed launcher."""
import json
import os
import subprocess
from pathlib import Path

import json5
import pymysql

ROOT = Path(__file__).resolve().parents[1]
if ROOT.name != "__sit__" or ROOT.is_junction():
    raise RuntimeError("Install with bootstrap.ps1 before running")
PROJECT = ROOT.parent
RUNTIME = ROOT / "runtime"
CONFIG = ROOT / "config"
STATE = ROOT / "state"
DATA = ROOT / "data"
LOGS = ROOT / "logs"
TOOLS = Path("D:/ProgramFiles/ToolChains")
MYSQL = Path("D:/ProgramFiles/MySQL")
JAVA = TOOLS / "Java/jdk11x64/bin/java.exe"
NODE = TOOLS / "node_16_19_x64/node.exe"
PYTHON = RUNTIME / "serpent/venv/Scripts/python.exe"
FRONTEND = PROJECT / "shadow-platform-prime-fe"
SETUP = CONFIG / "shadow/system/setup"
UUID = "19236038-f950-11f1-8d3c-0ae0aff21877"
PROCESSORS = {"processor": "b-lizard-hercules-dw-v2-sit", "edge": "b-serpent-sit-processor-01"}
# Dependency order, also used in reverse when stopping.
PORTS = {
    "mysql": [13371], "titan": [15480, 15481, 15482], "shuttle": [25477],
    "shadow": [11183, 15477, 15888], "hercules": [16799, 15898],
    "master": [16783, 16784], "edge": [], "sentinel": [], "processor": [],
    "shadow-fe": [9335], "titan-fe": [19335],
}
DEPENDS = {
    "mysql": (), "titan": ("mysql",), "shuttle": ("titan",), "shadow": ("titan",),
    "hercules": ("shadow", "shuttle"), "master": ("shadow",), "edge": ("master",),
    "sentinel": ("hercules",), "processor": ("sentinel",),
    "shadow-fe": ("shadow",), "titan-fe": ("shadow",),
}
PROFILES = {"foundation": ["mysql"], "storage": ["shuttle"], "platform": ["shadow", "shuttle"],
            "compute": ["processor", "edge"], "full": list(PORTS)}
REMOTE = {
    "sentinel": ("hercules-sentinel-lab.service", "/data/staging/hercules-v2-sit/sentinel-v1"),
    "processor": ("hercules-v2-sit.service", "/data/staging/hercules-v2-sit"),
}


def config(path):
    return json5.loads(path.read_text(encoding="utf-8"))


def mysql_options():
    opt = config(SETUP / "config.json5")["System"]["Middleware"]["RDBs"]["Databases"]["MySQLKingHydranium"]
    if (opt["host"], opt["port"]) != ("127.0.0.1", 13371):
        raise RuntimeError("Wrong SIT database endpoint")
    return dict(host=opt["host"], port=opt["port"], user=opt["username"], password=opt["password"])


def connect():
    db = pymysql.connect(**mysql_options(), connect_timeout=4, read_timeout=10, autocommit=True)
    with db.cursor() as cur:
        cur.execute("SELECT @@server_uuid,@@datadir,@@port")
        uid, directory, port = cur.fetchone()
        if uid != UUID or Path(directory).resolve() != DATA / "mysql/primary" or port != 13371:
            db.close()
            raise RuntimeError("Unexpected database identity")
    return db


def command(name):
    here = RUNTIME / name
    if name == "mysql":
        return DATA / "mysql", [MYSQL / "bin/mysqld.exe", "--no-defaults", f"--basedir={MYSQL}",
            f"--datadir={DATA / 'mysql/primary'}", "--port=13371", "--bind-address=127.0.0.1",
            "--innodb-buffer-pool-size=96M", "--character-set-server=utf8mb4",
            "--collation-server=utf8mb4_general_ci", "--max-allowed-packet=64M", "--console"]
    if name in ("titan", "shuttle"):
        args = [JAVA, f"-Dtitan.sit.test={name}-v1", "-Dfile.encoding=UTF-8",
                "-Duser.timezone=Asia/Shanghai", "-Xmx768m", "-Dtitan.s3.multipart.enabled=true"]
        if name == "titan":
            args += ["-Dtitan.s3.digest.enabled=true", "-Dtitan.s3.io.metrics=true", "-jar", here / "titan.jar"]
        else:
            args += ["-cp", f"{here / 'classes'};{here / 'libs'}/*", "sit.SitShuttle"]
        return CONFIG / name, args
    if name == "shadow":
        return CONFIG / name, [JAVA, "-Xmx1300m", "-Dfile.encoding=UTF-8",
            "-Dloader.main=com.sauron.shadow.ShadowDevBoot", "-cp", here / "shadow.jar",
            "org.springframework.boot.loader.PropertiesLauncher"]
    if name == "hercules":
        return here, [here / "hercules.exe", "-config", CONFIG / "hercules/config.json5"]
    if name in ("master", "edge"):
        cfg = "serpent.json5" if name == "master" else "edge.json5"
        return PROJECT / "odin-serpent-engine", [PYTHON, "-X", "utf8", "-B", "-m",
            f"odin_serpent.bootstrap.{name}", *(["--core-only"] if name == "master" else []),
            "--config", SETUP / cfg]
    if name.endswith("-fe"):
        mode = "titan-sit" if name == "titan-fe" else "odin"
        return FRONTEND, [NODE, "--max-old-space-size=4096", "node_modules/@vue/cli-service/bin/vue-cli-service.js",
                          "serve", "--mode", mode, "--port", str(PORTS[name][0]), "--host", "0.0.0.0"]
    raise KeyError(name)


def environment(name):
    env = os.environ.copy()
    if name in ("master", "edge", "shadow"):
        # Reuse Shadow's per-user protected local value without putting it in argv or state.
        script = ("$ErrorActionPreference='Stop'; $s=Get-Content -LiteralPath './service.local' "
                  "-Raw -Encoding UTF8 | ConvertTo-SecureString; "
                  "[Console]::Write(([pscredential]::new('sit',$s)).GetNetworkCredential().Password)")
        env["SHADOW_SERPENT_SERVICE_TOKEN"] = subprocess.check_output(
            ["powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script],
            env={k: v for k, v in env.items() if k.upper() != "PSMODULEPATH"},
            cwd=CONFIG / "shadow", creationflags=subprocess.CREATE_NO_WINDOW, timeout=12).decode("ascii")
        if not env["SHADOW_SERPENT_SERVICE_TOKEN"]:
            raise RuntimeError("Missing SIT service configuration")
    if name in ("master", "edge"):
        options = json.dumps(dict(mysql_options(), database="serpent"))
        env.update(SERPENT_PROCESSING_MYSQL=options, SERPENT_PROCESSING_READER=options)
    if name.endswith("-fe"):
        env.update(SHADOW_DEV_TARGET="http://127.0.0.1:11183", SHADOW_TITAN_SIT=str(name == "titan-fe").lower(),
                   SHADOW_DEV_STORAGE_TARGET="http://127.0.0.1:15480",
                   SHADOW_DEV_STORAGE_CDN_TARGET="http://127.0.0.1:15482",
                   SHADOW_DEV_STORAGE_S3_TARGET="http://127.0.0.1:15481")
    return env
