# Refresh only the launcher and entry points. Never initialize or replace a database.
param([string]$LacertaWheel)
$ErrorActionPreference = 'Stop'
$project = (Get-Item -LiteralPath "$PSScriptRoot\..\..\..").FullName
$root = Join-Path $project '__sit__'
$utf8 = [Text.UTF8Encoding]::new($false)
foreach ($name in @('', 'launcher', 'runtime', 'runtime\serpent', 'config', 'state', 'temp', 'logs', 'tests', 'data')) {
    $path = if ($name) { Join-Path $root $name } else { $root }
    if ([IO.Directory]::CreateDirectory($path).Attributes -band [IO.FileAttributes]::ReparsePoint) {
        throw "Unexpected link: $path"
    }
}
$venv = Join-Path $root 'runtime\serpent\venv'
$deps = Join-Path $project 'odin-serpent-engine\.venv\win\Lib\site-packages'
if (!(Test-Path -LiteralPath "$deps\psutil\__init__.py")) { throw 'Serpent development dependencies are missing' }
if (!(Test-Path -LiteralPath "$venv\Scripts\python.exe")) {
    & 'D:\ProgramFiles\ToolChains\Python\py314_x64\python.exe' -B -m venv --without-pip --system-site-packages $venv
    if ($LASTEXITCODE) { throw 'venv creation failed' }
}
[IO.File]::WriteAllText("$venv\Lib\site-packages\sit-dependencies.pth", "import site; site.addsitedir('$($deps.Replace('\','/'))')"+[Environment]::NewLine, $utf8)
if ($LacertaWheel) {
    $wheel = Get-Item -LiteralPath $LacertaWheel
    if ($wheel.Name -notlike 'pinecone_lacerta-*-py3-none-any.whl') { throw 'Expected a Lacerta wheel' }
    & 'D:\ProgramFiles\ToolChains\py312_x64\python.exe' -m pip install --disable-pip-version-check --no-index --no-deps --no-compile --upgrade --target "$venv\Lib\site-packages" $wheel.FullName
    if ($LASTEXITCODE) { throw 'Could not install local wheel' }
}
& "$venv\Scripts\python.exe" -B -X utf8 -c 'import psutil, json5, pymysql, odin_serpent; from odin.proc.image.scenario import TaskInstantiationScenario; from odin.proc.image.control import ProcessImageControl; assert ProcessImageControl.supports_terminal_delivery'
if ($LASTEXITCODE) { throw 'Invalid SIT environment. Provide -LacertaWheel with scenario and terminal delivery support.' }
foreach ($item in (Get-ChildItem -LiteralPath "$PSScriptRoot\launcher" -File)) {
    Copy-Item -LiteralPath $item.FullName -Destination "$root\launcher" -Force
}
foreach ($action in 'Status','Doctor','Start','Stop','Restart','GC') {
    $name = if ($action -in 'Start','Stop','Restart') { "$action-All" } else { $action }
    $lines = @('@echo off', 'setlocal', 'chcp 65001 >nul',
        ('"%~dp0runtime\serpent\venv\Scripts\python.exe" -B -X utf8 "%~dp0launcher\manage.py" ' + $action + ' %*'),
        'set "sit_rc=%errorlevel%"', 'if not defined SIT_NO_PAUSE pause', 'exit /b %sit_rc%')
    [IO.File]::WriteAllLines("$root\$name.cmd", $lines, $utf8)
}
Copy-Item -LiteralPath "$PSScriptRoot\README.md" -Destination $root -Force
Write-Host "SIT launcher ready: $root"
