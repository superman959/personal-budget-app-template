param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^[a-f0-9]{24}$')]
    [string]$ClientId
)

$ErrorActionPreference = 'Stop'

$projectRoot = Split-Path -Parent $PSScriptRoot
$envPath = Join-Path $projectRoot 'server\.env'
if (-not (Test-Path -LiteralPath $envPath)) {
    throw 'Run .\scripts\setup.ps1 first.'
}

$productionSecret = (Get-Clipboard -Raw).Trim()
if ($productionSecret -notmatch '^[a-f0-9]{30}$') {
    throw 'The clipboard does not contain a valid Plaid secret.'
}

$content = Get-Content -LiteralPath $envPath -Raw
$content = [regex]::Replace($content, '(?m)^PLAID_CLIENT_ID=.*$', "PLAID_CLIENT_ID=$ClientId")
$content = [regex]::Replace($content, '(?m)^PLAID_SECRET=.*$', "PLAID_SECRET=$productionSecret")
$content = [regex]::Replace($content, '(?m)^PLAID_ENV=.*$', 'PLAID_ENV=production')
Set-Content -LiteralPath $envPath -Value $content -Encoding utf8NoBOM

Set-Clipboard -Value ''
Write-Host 'Plaid Production credentials saved to the ignored server\.env file. Clipboard cleared.'
