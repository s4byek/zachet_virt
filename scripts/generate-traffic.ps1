param(
    [ValidateRange(1,1000)][int]$Count = 30,
    [ValidateRange(0,5000)][int]$IntervalMs = 200,
    [string]$GatewayUrl = 'http://localhost:8088',
    [Microsoft.PowerShell.Commands.WebRequestSession]$Browser
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"
$GatewayUrl = $GatewayUrl.TrimEnd('/')
# Предварительный расчёт открыт посетителю; для POST через BFF всё равно нужен CSRF.
if (-not $Browser) { $Browser = [Microsoft.PowerShell.Commands.WebRequestSession]::new() }
$headers = Get-BffCsrf $GatewayUrl $Browser
$date = (Get-Date).Date.AddDays(1).ToString('yyyy-MM-dd')
$body = @{
    guestsCount=2; startTime="${date}T18:00:00"; endTime="${date}T19:00:00"
    hallType='MAIN'; nearWindow=$false
} | ConvertTo-Json -Compress
$statuses = @{}
$durations = [Collections.Generic.List[double]]::new()
$requestId = ''
try {
    for ($i=0; $i -lt $Count; $i++) {
        $timer = [Diagnostics.Stopwatch]::StartNew()
        $response = Invoke-WebRequest -WebSession $Browser -Method Post -Uri "$GatewayUrl/api/deposits/calculate" `
            -Headers $headers -ContentType 'application/json' -Body $body -SkipHttpErrorCheck -NoProxy -TimeoutSec 10
        $timer.Stop()
        $durations.Add($timer.Elapsed.TotalMilliseconds)
        $status = [string][int]$response.StatusCode
        if ($status -notin @('200','503')) { throw "Расчёт депозита вернул HTTP $status; проверьте BFF, CSRF и backend." }
        $statuses[$status] = 1 + [int]$statuses[$status]
        $requestId = [string]$response.Headers['X-Request-ID']
        if ($IntervalMs -gt 0) { Start-Sleep -Milliseconds $IntervalMs }
    }
} finally {
    foreach ($name in $headers.Keys) { $null = $Browser.Headers.Remove($name) }
}
[pscustomobject]@{
    Requests=$Count; Statuses=($statuses | ConvertTo-Json -Compress)
    MinMs=[math]::Round(($durations | Measure-Object -Minimum).Minimum, 1)
    AverageMs=[math]::Round(($durations | Measure-Object -Average).Average, 1)
    LastRequestId=$requestId
}
