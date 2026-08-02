param(
    [string]$WorkerDirectory = (Join-Path $PSScriptRoot "..\worker"),
    [string]$ServerEnvPath = (Join-Path $PSScriptRoot "..\server\.env"),
    [string]$AndroidPropertiesPath = (Join-Path $PSScriptRoot "..\android\local.properties"),
    [Parameter(Mandatory = $true)]
    [string]$ApiBaseUrl
)

$ErrorActionPreference = "Stop"

$parsedApiUrl = [Uri]$ApiBaseUrl
if ($parsedApiUrl.Scheme -ne "https") {
    throw "ApiBaseUrl must use HTTPS"
}
$normalizedApiBaseUrl = $ApiBaseUrl.TrimEnd("/")

function New-RandomSecret([int]$Bytes = 32) {
    $buffer = New-Object byte[] $Bytes
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($buffer)
    } finally {
        $generator.Dispose()
    }
    return [Convert]::ToBase64String($buffer).TrimEnd("=").Replace("+", "-").Replace("/", "_")
}

function Read-DotEnv([string]$Path) {
    $values = @{}
    foreach ($line in Get-Content -LiteralPath $Path) {
        $trimmed = $line.Trim()
        if (!$trimmed -or $trimmed.StartsWith("#") -or !$trimmed.Contains("=")) { continue }
        $parts = $trimmed.Split("=", 2)
        $values[$parts[0].Trim()] = $parts[1].Trim().Trim('"').Trim("'")
    }
    return $values
}

$envValues = Read-DotEnv $ServerEnvPath
if (!$envValues.PLAID_CLIENT_ID -or !$envValues.PLAID_SECRET) {
    throw "PLAID_CLIENT_ID and PLAID_SECRET are required in server/.env"
}

$cachePath = Join-Path $WorkerDirectory ".provision-secrets.json"
if (Test-Path -LiteralPath $cachePath) {
    $generated = Get-Content -LiteralPath $cachePath -Raw | ConvertFrom-Json
} else {
    $generated = [pscustomobject]@{
        TOKEN_ENCRYPTION_KEY = New-RandomSecret 32
        APP_API_TOKEN = New-RandomSecret 48
        MIGRATION_TOKEN = New-RandomSecret 48
        PLAID_WEBHOOK_SECRET = New-RandomSecret 32
    }
    $generated | ConvertTo-Json | Set-Content -LiteralPath $cachePath -Encoding utf8
}

$secrets = [ordered]@{
    PLAID_CLIENT_ID = $envValues.PLAID_CLIENT_ID
    PLAID_SECRET = $envValues.PLAID_SECRET
    TOKEN_ENCRYPTION_KEY = $generated.TOKEN_ENCRYPTION_KEY
    APP_API_TOKEN = $generated.APP_API_TOKEN
    MIGRATION_TOKEN = $generated.MIGRATION_TOKEN
    PLAID_WEBHOOK_SECRET = $generated.PLAID_WEBHOOK_SECRET
}

Push-Location $WorkerDirectory
try {
    foreach ($entry in $secrets.GetEnumerator()) {
        $entry.Value | & npx.cmd wrangler secret put $entry.Key
        if ($LASTEXITCODE -ne 0) { throw "Failed to provision Worker secret $($entry.Key)" }
    }
} finally {
    Pop-Location
}

$existing = if (Test-Path -LiteralPath $AndroidPropertiesPath) { Get-Content -LiteralPath $AndroidPropertiesPath } else { @() }
$filtered = $existing | Where-Object { $_ -notmatch '^budget\.api\.(baseUrl|token)=' }
$updated = @($filtered) + @(
    "budget.api.baseUrl=$normalizedApiBaseUrl",
    "budget.api.token=$($generated.APP_API_TOKEN)"
)
$utf8WithoutBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllLines($AndroidPropertiesPath, [string[]]$updated, $utf8WithoutBom)

Write-Output "Cloudflare secrets provisioned and the Android endpoint configured."
