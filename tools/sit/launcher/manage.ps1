param(
    [Parameter(Mandatory)][ValidateSet('Status','Start','Stop','Restart','Doctor','GC')][string]$Action,
    [string]$Service,
    [string]$Profile,
    [switch]$Apply
)
$ErrorActionPreference = 'Stop'
$runArgs = @($Action)
if ($Service) { $runArgs += @('--service', $Service) }
if ($Profile) { $runArgs += @('--profile', $Profile) }
if ($Apply) { $runArgs += '--apply' }
& "$PSScriptRoot\..\runtime\serpent\venv\Scripts\python.exe" -X utf8 -B "$PSScriptRoot\manage.py" @runArgs
exit $LASTEXITCODE
