param(
    [string]$GatewayUrl = 'http://localhost:8088',
    [string]$ManagementUrl = 'http://localhost:19080'
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"

function Read-Metrics {
    (Invoke-WebRequest "$ManagementUrl/actuator/prometheus" -NoProxy -TimeoutSec 5).Content
}

function Get-Metric([string]$Metrics, [string]$Name, [string]$Label) {
    $values = [regex]::Matches($Metrics, "(?m)^${Name}(?:\{([^\r\n]*)\})? +([0-9.eE+-]+)")
    $sum = 0.0
    foreach ($value in $values) {
        if (-not $Label -or ($value.Groups[1].Value -split ',') -contains $Label) {
            $sum += [double]::Parse($value.Groups[2].Value, [cultureinfo]::InvariantCulture)
        }
    }
    return $sum
}

function Get-BreakerState {
    $metrics = Read-Metrics
    foreach ($state in @('closed', 'open', 'half_open')) {
        if ((Get-Metric $metrics 'restaurant_audit_breaker_state' ('state="{0}"' -f $state)) -eq 1) {
            return $state
        }
    }
    throw 'Нет активного состояния Circuit Breaker в метриках.'
}

function Call-Audit {
    & "$PSScriptRoot/invoke-audit.ps1" -GatewayUrl $GatewayUrl -Session $operator
}

function Wait-AuditSuccess {
    $watch = [Diagnostics.Stopwatch]::StartNew()
    do {
        $response = Call-Audit
        if ($response.StatusCode -eq 200) { return $response }
        if ($response.StatusCode -ne 503 -or $response.ProblemType -notlike '*/audit-circuit-open') {
            throw "Чтение в режиме NORMAL вернуло HTTP $($response.StatusCode)."
        }
        Start-Sleep -Milliseconds 300
    } while ($watch.Elapsed.TotalSeconds -lt 30)
    throw 'Аудит не восстановился за 30 секунд.'
}

$operator = Open-BffSession $GatewayUrl
$visitor = Open-BffSession $GatewayUrl 'alice'
$null = & "$PSScriptRoot/set-network-fault.ps1" -Mode NORMAL
$baseline = Wait-AuditSuccess
for ($i = 1; $i -lt 10; $i++) {
    if ((Call-Audit).StatusCode -ne 200) { throw 'Не удалось подготовить окно Circuit Breaker.' }
}

$beforeBulkhead = Read-Metrics
$slots = Get-Metric $beforeBulkhead 'restaurant_audit_bulkhead_limit'
if ($slots -lt 1) { throw 'Нет метрики лимита Bulkhead.' }
$handler = [Net.Http.HttpClientHandler]::new()
$handler.AllowAutoRedirect = $false
$handler.UseProxy = $false
$handler.CookieContainer = $operator.Cookies
$client = [Net.Http.HttpClient]::new($handler)
$client.Timeout = [TimeSpan]::FromSeconds(8)
try {
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode LATENCY
    $requests = for ($i = 0; $i -lt $slots + 4; $i++) {
        $client.GetAsync("$GatewayUrl/api/operator/audit?limit=5")
    }
    $watch = [Diagnostics.Stopwatch]::StartNew()
    do {
        $availableAtPeak = Get-Metric (Read-Metrics) 'restaurant_audit_bulkhead_available'
        if ($availableAtPeak -eq 0) { break }
        Start-Sleep -Milliseconds 50
    } while ($watch.ElapsedMilliseconds -lt 1500)

    $statuses = foreach ($request in $requests) {
        $response = $request.GetAwaiter().GetResult()
        try {
            $status = [int]$response.StatusCode
            if ($status -eq 503) {
                $problem = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult() | ConvertFrom-Json
                if ($problem.type -notlike '*/audit-capacity-limit') { throw 'Получен неожиданный 503 при заполнении слотов.' }
            } elseif ($status -ne 504) {
                throw "При задержке ожидался 503 или 504, получен $status."
            }
            $status
        } finally {
            $response.Dispose()
        }
    }
} finally {
    $client.Dispose()
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode NORMAL
}
$capacityRejected = @($statuses | Where-Object { $_ -eq 503 }).Count
$timedOut = @($statuses | Where-Object { $_ -eq 504 }).Count
$capacityMetric = Get-Metric (Read-Metrics) 'restaurant_audit_protection_rejected_total' 'reason="capacity_limit"'
$capacityBefore = Get-Metric $beforeBulkhead 'restaurant_audit_protection_rejected_total' 'reason="capacity_limit"'
if ($availableAtPeak -ne 0 -or $timedOut -ne $slots -or $capacityRejected -ne 4 -or
        $capacityMetric - $capacityBefore -ne $capacityRejected -or (Get-BreakerState) -ne 'closed') {
    throw 'Не подтвердились заполнение слотов, отказы Bulkhead и сохранение CLOSED. Исключите посторонние вызовы аудита.'
}

try {
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode DISCONNECT
    $failures = 0
    while ((Get-BreakerState) -ne 'open' -and $failures -lt 10) {
        $failure = Call-Audit
        if ($failure.StatusCode -notin @(502, 504)) { throw "Обрыв сети вернул HTTP $($failure.StatusCode)." }
        $failures++
    }
    if ((Get-BreakerState) -ne 'open') { throw 'После обрыва Circuit Breaker остался закрытым.' }
    $beforeOpen = Read-Metrics
    $blocked = Call-Audit
    if ($blocked.StatusCode -ne 503 -or $blocked.ProblemType -notlike '*/audit-circuit-open') {
        throw 'Открытый Circuit Breaker не вернул ожидаемый 503.'
    }
    $afterOpen = Read-Metrics
    $openAttempts = (Get-Metric $afterOpen 'restaurant_audit_attempts_total') -
        (Get-Metric $beforeOpen 'restaurant_audit_attempts_total')
    $openRejections = (Get-Metric $afterOpen 'restaurant_audit_protection_rejected_total' 'reason="circuit_open"') -
        (Get-Metric $beforeOpen 'restaurant_audit_protection_rejected_total' 'reason="circuit_open"')
    if ($openAttempts -ne 0 -or $openRejections -ne 1) {
        throw 'Счётчики не подтвердили отказ без сетевой попытки.'
    }

    $tables = Invoke-WebRequest "$GatewayUrl/api/tables" -NoProxy -TimeoutSec 5
    $bookings = Invoke-WebRequest "$GatewayUrl/api/reservations" -WebSession $visitor -NoProxy -TimeoutSec 5
    $forbidden = Invoke-WebRequest "$GatewayUrl/api/operator/audit" -WebSession $visitor -NoProxy -TimeoutSec 5 -SkipHttpErrorCheck
    $invalid = Invoke-WebRequest "$GatewayUrl/api/operator/audit?limit=oops" -WebSession $operator -NoProxy -TimeoutSec 5 -SkipHttpErrorCheck
    if ($tables.StatusCode -ne 200 -or $bookings.StatusCode -ne 200 -or
            $forbidden.StatusCode -ne 403 -or $invalid.StatusCode -ne 400) {
        throw 'При отключённом аудите изменились ответы независимых маршрутов, авторизации или валидации.'
    }
} finally {
    $null = & "$PSScriptRoot/set-network-fault.ps1" -Mode NORMAL
}

$probe = Wait-AuditSuccess
$probeState = Get-BreakerState
if ($probeState -ne 'half_open') { throw 'После первой успешной пробы ожидалось состояние HALF_OPEN.' }
# Оставляем HALF_OPEN на один интервал сбора Prometheus.
Start-Sleep -Seconds 6
$recovered = Call-Audit
$finalState = Get-BreakerState
if ($recovered.StatusCode -ne 200 -or $finalState -ne 'closed') {
    throw 'После двух успешных проб Circuit Breaker не закрылся.'
}

[pscustomobject]@{Status='OK';Baseline=$baseline.StatusCode;TotalSlots=$slots;AvailableAtPeak=$availableAtPeak;
    Timeout504=$timedOut;CapacityRejected503=$capacityRejected;FailureCallsBeforeOpen=$failures;
    OpenStatus=$blocked.StatusCode;OpenAttempts=$openAttempts;OpenElapsedMs=$blocked.ElapsedMs;
    TablesDuringOutage=$tables.StatusCode;ReservationsDuringOutage=$bookings.StatusCode;
    Forbidden=$forbidden.StatusCode;InvalidLimit=$invalid.StatusCode;FirstProbe=$probe.StatusCode;
    FirstProbeState=$probeState.ToUpperInvariant();Recovered=$recovered.StatusCode;
    FinalState=$finalState.ToUpperInvariant();OpenTraceId=$blocked.TraceId;Network='NORMAL'}
