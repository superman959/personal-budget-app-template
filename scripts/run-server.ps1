$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$serverRoot = Join-Path $projectRoot 'server'
$python = Join-Path $serverRoot '.venv\Scripts\python.exe'

if (-not (Test-Path -LiteralPath $python)) {
    throw 'Run .\scripts\setup.ps1 first.'
}

Push-Location $serverRoot
try {
    & $python app.py
} finally {
    Pop-Location
}
