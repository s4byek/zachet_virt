param(
    [string]$GatewayUrl = 'http://localhost:8088',
    [string]$BackendUrl = 'http://localhost:8080',
    [string]$AuditUrl = 'http://localhost:8081',
    [string]$GatewayManagementUrl = 'http://localhost:9088',
    [string]$ReservationManagementUrl = 'http://localhost:19080',
    [string]$AuditManagementUrl = 'http://localhost:9081',
    [string]$PrometheusUrl = 'http://localhost:19090',
    [string]$AlertmanagerUrl = 'http://localhost:9093',
    [string]$LokiUrl = 'http://localhost:3100',
    [string]$TempoUrl = 'http://localhost:3200',
    [string]$GrafanaUrl = 'http://localhost:3000',
    [string]$LogDirectory = $env:LOG_DIR,
    [switch]$SkipFaultExperiment
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"
$started = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
$jobs = @('gateway-service', 'reservation-service', 'audit-service')
$alertName = 'RestaurantDepositHighErrorRatio'

function Query-Prom([string]$Query) {
    $response = Invoke-RestMethod -NoProxy -TimeoutSec 10 `
        -Uri "$PrometheusUrl/api/v1/query?query=$([uri]::EscapeDataString($Query))"
    if ($response.status -ne 'success') { throw "Ошибка PromQL: $Query" }
    @($response.data.result)
}

function Is-Firing {
    $alerts = (Invoke-RestMethod -NoProxy -TimeoutSec 10 -Uri "$PrometheusUrl/api/v1/alerts").data.alerts
    @($alerts | Where-Object { $_.labels.alertname -eq $alertName -and $_.state -eq 'firing' }).Count -gt 0
}

function Is-Delivered {
    $alerts = @(Invoke-RestMethod -NoProxy -TimeoutSec 10 -Uri "$AlertmanagerUrl/api/v2/alerts")
    @($alerts | Where-Object { $_.labels.alertname -eq $alertName -and
        $_.status.state -eq 'active' -and [DateTimeOffset]$_.endsAt -gt [DateTimeOffset]::UtcNow }).Count -gt 0
}

function Reservation-Snapshot {
    $reservations = Invoke-RestMethod -WebSession $operator -NoProxy -TimeoutSec 10 -Uri "$GatewayUrl/api/reservations"
    @($reservations | Sort-Object id | Select-Object id,status,depositAmount,startTime,endTime) | ConvertTo-Json -Depth 5 -Compress
}

function Expect-Status($Response, [int]$Status, [string]$Label) {
    if ([int]$Response.StatusCode -ne $Status) {
        throw "$Label : ожидался HTTP $Status, получен $($Response.StatusCode)."
    }
}

function Expect-Traffic($Result, [int]$Status) {
    $counts = $Result.Statuses | ConvertFrom-Json -AsHashtable
    if ($counts.Count -ne 1 -or $counts[[string]$Status] -ne $Result.Requests) {
        throw "Ожидались только ответы $Status, получено $($Result.Statuses)."
    }
}

$null = & "$PSScriptRoot/smoke-health.ps1" -GatewayUrl $GatewayUrl -ReservationUrl $BackendUrl -AuditUrl $AuditUrl `
    -GatewayManagementUrl $GatewayManagementUrl -ReservationManagementUrl $ReservationManagementUrl `
    -AuditManagementUrl $AuditManagementUrl -PrometheusUrl $PrometheusUrl -AlertmanagerUrl $AlertmanagerUrl `
    -LokiUrl $LokiUrl -TempoUrl $TempoUrl -GrafanaUrl $GrafanaUrl
$targets = @((Invoke-RestMethod -NoProxy -TimeoutSec 10 -Uri "$PrometheusUrl/api/v1/targets").data.activeTargets)
if ($targets.Count -ne $jobs.Count -or @($targets | Where-Object { $_.health -ne 'up' }).Count -or
        @($jobs | Where-Object { $_ -notin $targets.labels.job }).Count) {
    throw 'Prometheus должен видеть Gateway, бронирование и аудит в состоянии UP.'
}
foreach ($url in @($GatewayUrl, $BackendUrl, $AuditUrl)) {
    $response = Invoke-WebRequest -NoProxy -TimeoutSec 10 -SkipHttpErrorCheck -Uri "$url/actuator/prometheus"
    if ([int]$response.StatusCode -notin @(401,403,404)) { throw "Метрики не изолированы от бизнес-порта $url." }
}

$operator = Open-BffSession $GatewayUrl
$visitor = Open-BffSession $GatewayUrl 'alice'
$customer = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
$modeUrl = "$GatewayUrl/api/operator/diagnostics/deposit"
Expect-Status (Invoke-WebRequest -NoProxy -SkipHttpErrorCheck -Uri $modeUrl) 401 'Режим без входа'
Expect-Status (Invoke-WebRequest -WebSession $visitor -NoProxy -SkipHttpErrorCheck -Uri $modeUrl) 403 'Режим для посетителя'
Expect-Status (Invoke-WebRequest -WebSession $operator -Method Put -NoProxy -SkipHttpErrorCheck `
    -Uri "${modeUrl}?mode=FAIL&seconds=30") 403 'Переключение без CSRF'
$visitorHeaders = Get-BffCsrf $GatewayUrl $visitor
try {
    Expect-Status (Invoke-WebRequest -WebSession $visitor -Method Put -Headers $visitorHeaders -NoProxy `
        -SkipHttpErrorCheck -Uri "${modeUrl}?mode=FAIL&seconds=30") 403 'Переключение посетителем'
} finally {
    foreach ($name in $visitorHeaders.Keys) { $null = $visitor.Headers.Remove($name) }
}
$null = & "$PSScriptRoot/set-diagnostic-mode.ps1" -GatewayUrl $GatewayUrl -Browser $operator -Mode NORMAL
$before = Reservation-Snapshot
$chain = & "$PSScriptRoot/verify-tracing.ps1" -GatewayUrl $GatewayUrl -BackendUrl $BackendUrl `
    -TempoUrl $TempoUrl -LogDirectory $LogDirectory
$normal = & "$PSScriptRoot/generate-traffic.ps1" -GatewayUrl $GatewayUrl -Browser $customer -Count 15 -IntervalMs 100
Expect-Traffic $normal 200

$auth = 'Basic ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes('admin:admin-dev-only'))
$sources = @(Invoke-RestMethod -NoProxy -TimeoutSec 10 -Headers @{Authorization=$auth} -Uri "$GrafanaUrl/api/datasources")
foreach ($uid in @('prometheus','loki','tempo')) {
    if ($uid -notin $sources.uid) { throw "В Grafana нет источника $uid." }
    if ($uid -eq 'tempo') {
        $ready = Invoke-WebRequest -NoProxy -TimeoutSec 10 -Headers @{Authorization=$auth} `
            -Uri "$GrafanaUrl/api/datasources/proxy/uid/tempo/ready"
        Expect-Status $ready 200 'Tempo из Grafana'
    } else {
        $health = Invoke-RestMethod -NoProxy -TimeoutSec 10 -Headers @{Authorization=$auth} `
            -Uri "$GrafanaUrl/api/datasources/uid/$uid/health"
        if ($health.status -ne 'OK') { throw "Источник $uid недоступен из Grafana." }
    }
}
$dashboard = Invoke-RestMethod -NoProxy -TimeoutSec 10 -Headers @{Authorization=$auth} `
    -Uri "$GrafanaUrl/api/dashboards/uid/restaurant-golden-signals"
if ($dashboard.dashboard.panels.Count -lt 10) { throw 'Дашборд наблюдаемости не загружен.' }

$logsReady = $false
for ($i=0; $i -lt 15; $i++) {
    $logQuery = '{job="restaurant-apps"} | json | requestId="'+$chain.RequestId+'" | traceId="'+$chain.TraceId+'"'
    $logs = Invoke-RestMethod -NoProxy -TimeoutSec 10 `
        -Uri "$LokiUrl/loki/api/v1/query_range?limit=100&query=$([uri]::EscapeDataString($logQuery))"
    $services = @($logs.data.result | ForEach-Object { $_.stream.service } | Sort-Object -Unique)
    if (@($jobs | Where-Object { $_ -notin $services }).Count -eq 0) { $logsReady = $true; break }
    Start-Sleep -Seconds 2
}
if (-not $logsReady) { throw 'Loki не получил связанные JSON-логи Gateway, бронирования и аудита.' }
Start-Sleep -Seconds 6
foreach ($query in @(
    'http_server_requests_seconds_bucket{job="reservation-service",method="POST",uri="/api/deposits/calculate",le="0.5"}',
    'http_server_requests_seconds_count{job="gateway-service",method="POST",uri="/api/deposits/calculate"}',
    'deposit_requests_total{job="reservation-service",result="success"}',
    'deposit_processing_seconds_count{job="reservation-service",result="success"}',
    'deposit_active{job="reservation-service"}'
)) {
    if (@(Query-Prom $query).Count -eq 0) { throw "Нет метрики $query" }
}
$exemplarQuery = [uri]::EscapeDataString('http_server_requests_seconds_bucket{job="reservation-service",uri="/api/deposits/calculate"}')
$exemplars = Invoke-RestMethod -NoProxy -TimeoutSec 10 `
    -Uri "$PrometheusUrl/api/v1/query_exemplars?query=$exemplarQuery&start=$started&end=$([DateTimeOffset]::UtcNow.ToUnixTimeSeconds())"
$example = $exemplars.data | ForEach-Object { $_.exemplars } |
    Where-Object { $_.labels.trace_id } | Sort-Object timestamp -Descending | Select-Object -First 1
if (-not $example) { throw 'Нет exemplar с trace ID для расчёта депозита.' }
$exemplarTraceId = $example.labels.trace_id
$exampleAvailable = $false
for ($i=0; $i -lt 15; $i++) {
    $trace = Invoke-WebRequest -NoProxy -TimeoutSec 5 -SkipHttpErrorCheck -Headers @{Accept='application/json'} `
        -Uri "$TempoUrl/api/traces/$exemplarTraceId"
    if ($trace.StatusCode -eq 200) { $exampleAvailable = $true; break }
    Start-Sleep -Seconds 2
}
if (-not $exampleAvailable) { throw 'Exemplar есть, но трасса расчёта не найдена в Tempo.' }

$faultResult = 'SKIPPED'
$slowMs = $null
if (-not $SkipFaultExperiment) {
    try {
        $null = & "$PSScriptRoot/set-diagnostic-mode.ps1" -GatewayUrl $GatewayUrl -Browser $operator -Mode SLOW -Seconds 30
        $slow = & "$PSScriptRoot/generate-traffic.ps1" -GatewayUrl $GatewayUrl -Browser $customer -Count 3 -IntervalMs 0
        Expect-Traffic $slow 200
        if ($slow.MinMs -lt 700) { throw 'SLOW не добавил ожидаемую задержку.' }
        $slowMs = $slow.MinMs
        $null = & "$PSScriptRoot/set-diagnostic-mode.ps1" -GatewayUrl $GatewayUrl -Browser $operator -Mode FAIL -Seconds 120
        foreach ($probe in @('livez','readyz')) {
            Expect-Status (Invoke-WebRequest -NoProxy -TimeoutSec 10 -Uri "$BackendUrl/$probe") 200 "Проба $probe в режиме FAIL"
        }
        $firing = $false
        for ($i=0; $i -lt 14; $i++) {
            $failed = & "$PSScriptRoot/generate-traffic.ps1" -GatewayUrl $GatewayUrl -Browser $customer -Count 12 -IntervalMs 100
            Expect-Traffic $failed 503
            Start-Sleep -Seconds 3
            if (Is-Firing) { $firing = $true; break }
        }
        if (-not $firing) { throw 'Алерт доли 503 не перешёл в firing.' }
        $delivered = $false
        for ($i=0; $i -lt 10; $i++) {
            if (Is-Delivered) { $delivered = $true; break }
            Start-Sleep -Seconds 2
        }
        if (-not $delivered) { throw 'Alertmanager не получил firing alert.' }
        $failedLogQuery = '{job="restaurant-apps",service="reservation-service"} | json | outcome="failure" | requestId="'+$failed.LastRequestId+'"'
        $failedLogReady = $false
        for ($i=0; $i -lt 10; $i++) {
            $failedLogs = Invoke-RestMethod -NoProxy -TimeoutSec 10 `
                -Uri "$LokiUrl/loki/api/v1/query_range?limit=10&query=$([uri]::EscapeDataString($failedLogQuery))"
            if (@($failedLogs.data.result).Count -gt 0) { $failedLogReady = $true; break }
            Start-Sleep -Seconds 2
        }
        if (-not $failedLogReady) { throw 'В Loki не найдено структурированное событие отказа расчёта.' }
    } finally {
        $null = & "$PSScriptRoot/set-diagnostic-mode.ps1" -GatewayUrl $GatewayUrl -Browser $operator -Mode NORMAL
    }
    $recovered = $false
    for ($i=0; $i -lt 30; $i++) {
        $healthy = & "$PSScriptRoot/generate-traffic.ps1" -GatewayUrl $GatewayUrl -Browser $customer -Count 5 -IntervalMs 100
        Expect-Traffic $healthy 200
        Start-Sleep -Seconds 4
        if (-not (Is-Firing) -and -not (Is-Delivered)) { $recovered = $true; break }
    }
    if (-not $recovered) { throw 'Алерт остался активен в Prometheus или Alertmanager после восстановления.' }
    $faultResult = '503 -> firing -> Alertmanager -> NORMAL -> resolved'
}
if ((Reservation-Snapshot) -ne $before) { throw 'Во время проверки изменились брони.' }
[pscustomobject]@{
    Status='OK'; Targets=$targets.Count; Dashboard=$dashboard.dashboard.title
    JsonLogServices=($services -join ', '); TraceId=$chain.TraceId; HttpSpans=$chain.HttpSpans
    Exemplar='OK'; ExemplarTraceId=$exemplarTraceId; SlowMinMs=$slowMs
    FaultExperiment=$faultResult; Reservations='UNCHANGED'; Security='OK'
}
