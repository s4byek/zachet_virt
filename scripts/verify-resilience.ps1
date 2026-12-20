param(
    [string]$GatewayUrl = 'http://localhost:8088',
    [string]$TempoUrl = 'http://localhost:3200',
    [string]$ManagementUrl = 'http://localhost:19080',
    [string]$LogDirectory = $env:LOG_DIR
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"
if (-not $LogDirectory) { $LogDirectory = Join-Path (Split-Path $PSScriptRoot -Parent) 'runtime-logs' }
$logFile = Join-Path $LogDirectory 'reservation-service.log'
if (-not (Test-Path -LiteralPath $logFile)) { throw "Не найден журнал $logFile" }
$session = Open-BffSession $GatewayUrl

function Call-Audit {
    & "$PSScriptRoot/invoke-audit.ps1" -GatewayUrl $GatewayUrl -Session $session
}
function Assert-Attempts($Journey, [int]$Expected) {
    $events = @(Select-String -LiteralPath $logFile -SimpleMatch $Journey.RequestId | ForEach-Object {
        try { $_.Line | ConvertFrom-Json -ErrorAction Stop } catch { }
    } | Where-Object { $_.requestId -eq $Journey.RequestId -and $_.event -eq 'audit.attempt' })
    if ($events.Count -ne $Expected) { throw "Ожидалось $Expected попыток, получено $($events.Count)." }
}
function Counters {
    $text = (Invoke-WebRequest -Uri "$ManagementUrl/actuator/prometheus" -NoProxy -TimeoutSec 8).Content
    $result = @{}
    foreach ($name in @('attempts','operations','retries')) {
        $matches = [regex]::Matches($text, "(?m)^restaurant_audit_${name}_total(?:\{[^\r\n]*\})?\s+([0-9.eE+-]+)")
        $sum = 0.0
        foreach ($match in $matches) { $sum += [double]::Parse($match.Groups[1].Value, [cultureinfo]::InvariantCulture) }
        $result[$name] = $sum
    }
    return $result
}

$null = & "$PSScriptRoot/set-network-fault.ps1" -Mode NORMAL
$before = Counters
try {
    $normal = Call-Audit
    if ($normal.StatusCode -ne 200) { throw "Обычное чтение вернуло $($normal.StatusCode)." }
    Assert-Attempts $normal 1
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode LATENCY
    $slow = Call-Audit
    if ($slow.StatusCode -ne 504) { throw "Задержка: ожидался 504, получен $($slow.StatusCode)." }
    if ($slow.ElapsedMs -gt 4000) { throw 'Чтение с задержкой вышло за внешний бюджет 4 секунды.' }
    Assert-Attempts $slow 2
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode DISCONNECT
    $disconnected = Call-Audit
    if ($disconnected.StatusCode -ne 502) { throw "Обрыв: ожидался 502, получен $($disconnected.StatusCode)." }
    Assert-Attempts $disconnected 2
} finally {
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode NORMAL
}
$recovered = Call-Audit
if ($recovered.StatusCode -ne 200) { throw 'После восстановления сети аудит недоступен.' }
Assert-Attempts $recovered 1
$after = Counters
if ($after.operations - $before.operations -ne 4 -or $after.attempts - $before.attempts -ne 6 `
        -or $after.retries - $before.retries -ne 2) {
    throw 'Счётчики не подтвердили четыре операции, шесть попыток и два повтора. Исключите сторонние вызовы аудита.'
}

$attempts = @()
for ($i = 0; $i -lt 20; $i++) {
    $response = Invoke-WebRequest "$TempoUrl/api/traces/$($slow.TraceId)" -NoProxy -TimeoutSec 8 `
        -Headers @{Accept='application/json'} -SkipHttpErrorCheck
    if ($response.StatusCode -eq 200) {
        $trace = $response.Content | ConvertFrom-Json
        $attempts = @(foreach ($batch in (@($trace.batches) + @($trace.resourceSpans))) {
            $service = ($batch.resource.attributes | Where-Object key -eq 'service.name').value.stringValue
            if ($service -eq 'reservation-service') {
                foreach ($scope in (@($batch.scopeSpans) + @($batch.instrumentationLibrarySpans))) {
                    $scope.spans | Where-Object { $_.kind -in @('SPAN_KIND_CLIENT',3) -and $_.name -match '(?i)^http ' }
                }
            }
        })
        if ($attempts.Count -eq 2) { break }
    }
    Start-Sleep -Seconds 2
}
if ($attempts.Count -ne 2 -or @($attempts.spanId | Sort-Object -Unique).Count -ne 2) {
    throw 'В Tempo не найдены два разных HTTP client span чтения аудита.'
}
if (@($attempts | Where-Object { $_.status.code -in @('STATUS_CODE_ERROR',2) }).Count -ne 2) {
    throw 'Тайм-ауты не отмечены ошибками в трассе.'
}
[pscustomobject]@{Status='OK';Baseline=$normal.StatusCode;Timeout=$slow.StatusCode;TimeoutMs=$slow.ElapsedMs;
    Attempts=6;Operations=4;Retries=2;ConnectionFailure=$disconnected.StatusCode;Recovered=$recovered.StatusCode;
    TraceId=$slow.TraceId;Network='NORMAL'}
