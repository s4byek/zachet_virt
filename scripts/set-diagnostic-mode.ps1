param(
    [ValidateSet('NORMAL','SLOW','FAIL')][string]$Mode = 'NORMAL',
    [ValidateRange(1,120)][int]$Seconds = 90,
    [string]$GatewayUrl = 'http://localhost:8088',
    [Microsoft.PowerShell.Commands.WebRequestSession]$Browser
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"
$GatewayUrl = $GatewayUrl.TrimEnd('/')
if (-not $Browser) { $Browser = Open-BffSession $GatewayUrl }
$headers = Get-BffCsrf $GatewayUrl $Browser
try {
    Invoke-RestMethod -WebSession $Browser -Method Put -Headers $headers -NoProxy -TimeoutSec 10 `
        -Uri "$GatewayUrl/api/operator/diagnostics/deposit?mode=$Mode&seconds=$Seconds"
} finally {
    foreach ($name in $headers.Keys) { $null = $Browser.Headers.Remove($name) }
}
