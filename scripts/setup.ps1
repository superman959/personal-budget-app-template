$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$serverRoot = Join-Path $projectRoot 'server'
$venvRoot = Join-Path $serverRoot '.venv'
$envPath = Join-Path $serverRoot '.env'
$envExamplePath = Join-Path $serverRoot '.env.example'

if (-not (Test-Path -LiteralPath $venvRoot)) {
    py -3.12 -m venv $venvRoot
}

$python = Join-Path $venvRoot 'Scripts\python.exe'
& $python -m pip install --disable-pip-version-check -r (Join-Path $serverRoot 'requirements.txt')

if (-not (Test-Path -LiteralPath $envPath)) {
    $key = & $python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"
    $content = Get-Content -LiteralPath $envExamplePath -Raw
    $content = $content.Replace('replace_with_a_generated_fernet_key', $key.Trim())
    Set-Content -LiteralPath $envPath -Value $content -Encoding utf8NoBOM
    Write-Host 'Created server\.env with a new local encryption key.'
}

Write-Host ''
Write-Host 'Setup complete.'
Write-Host 'Next: edit server\.env and paste your own Plaid client_id and Sandbox secret.'
