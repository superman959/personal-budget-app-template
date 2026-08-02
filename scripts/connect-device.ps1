$ErrorActionPreference = 'Stop'

$adb = Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adb)) {
    throw "adb was not found at $adb"
}

$deviceState = (& $adb get-state 2>$null).Trim()
if ($deviceState -ne 'device') {
    & $adb devices
    throw 'No authorized Android device is connected.'
}

& $adb shell am start -n 'com.example.personalbudget/.MainActivity' | Out-Null
Write-Host 'Personal Budget opened on the phone. It syncs through the backend configured in android/local.properties.'
