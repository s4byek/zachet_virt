param(
    [string]$GatewayUrl = 'http://localhost:8088',
    [string]$AuditManagementUrl = 'http://localhost:9081',
    [ValidatePattern('^restaurant-reservation(?:-[a-z0-9-]+)?$')]
    [string]$ExpectedProjectName = 'restaurant-reservation'
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"

$composeFile = Join-Path (Split-Path $PSScriptRoot -Parent) 'compose.yaml'
$composeArgs = @('-f', $composeFile, '-p', $ExpectedProjectName)
$brokerId = docker compose @composeArgs ps -q rabbitmq
if ($LASTEXITCODE -ne 0 -or -not $brokerId) { throw 'Запусти RabbitMQ ресторанного стенда.' }
$broker = @(docker inspect $brokerId | Out-String | ConvertFrom-Json)[0]
if ($LASTEXITCODE -ne 0 -or $broker.Config.Labels.'com.docker.compose.project' -ne $ExpectedProjectName -or
        $broker.Config.Labels.'com.docker.compose.service' -ne 'rabbitmq' -or
        -not ($broker.NetworkSettings.Ports.'15672/tcp' | Where-Object { $_.HostIp -eq '127.0.0.1' -and $_.HostPort -eq '15672' })) {
    throw 'На порту 15672 ожидался RabbitMQ указанного проекта.'
}

$dbUser = if ($env:DB_USER) { $env:DB_USER } else { 'diman' }
$brokerUser = if ($env:RABBIT_USER) { $env:RABBIT_USER } else { 'course' }
$brokerPassword = if ($env:RABBIT_PASSWORD) { $env:RABBIT_PASSWORD } else { 'course-dev-only' }
$brokerHeaders = @{Authorization = 'Basic ' + [Convert]::ToBase64String(
    [Text.Encoding]::UTF8.GetBytes("${brokerUser}:${brokerPassword}"))}
$rabbitApi = 'http://localhost:15672/api'
$auditQueue = 'q.restaurant.audit.events'

function Read-Db([string]$Service, [string]$Database, [string]$Sql) {
    $result = docker compose @composeArgs exec -T $Service psql -U $dbUser -d $Database -tA -v ON_ERROR_STOP=1 -c $Sql
    if ($LASTEXITCODE -ne 0) { throw "Ошибка запроса к $Database." }
    return ($result | Out-String).Trim()
}

function Get-OutboxEvent([long]$ReservationId) {
    $row = Read-Db 'reservation-db' 'restaurant_reservations' @"
SELECT row_to_json(e) FROM (
    SELECT event_id, payload, published_at, attempt_count, next_attempt_at
    FROM outbox_events WHERE reservation_id = $ReservationId AND routing_key = 'reservation.created'
) e
"@
    if ($row) { return $row | ConvertFrom-Json }
}

function Get-AuditCounts([guid]$EventId) {
    Read-Db 'audit-db' 'restaurant_audit' @"
SELECT (SELECT count(*) FROM audit_entries WHERE event_id = '$EventId'),
       (SELECT count(*) FROM processed_messages WHERE event_id = '$EventId')
"@
}

function Get-Counter([string]$Pattern) {
    $metrics = (Invoke-WebRequest "$AuditManagementUrl/actuator/prometheus" -NoProxy -TimeoutSec 5).Content
    $match = [regex]::Match($metrics, "(?m)^${Pattern}\s+([0-9.eE+-]+)")
    if (-not $match.Success) { throw "Не найдена метрика $Pattern." }
    return [double]::Parse($match.Groups[1].Value, [cultureinfo]::InvariantCulture)
}

function Get-DlqCount {
    $queue = Invoke-RestMethod "$rabbitApi/queues/%2F/$auditQueue.dlq" -Headers $brokerHeaders -NoProxy -TimeoutSec 5
    return [int]$queue.messages
}

function Send-ToAudit([string]$Payload) {
    # Повторный опыт касается аудита. Другие очереди ресторана не получают эти сообщения.
    $request = @{routing_key=$auditQueue; payload=$Payload; payload_encoding='string';
        properties=@{content_type='application/json'; delivery_mode=2}} | ConvertTo-Json -Depth 4 -Compress
    $reply = Invoke-RestMethod "$rabbitApi/exchanges/%2F/amq.default/publish" -Method Post -Headers $brokerHeaders -ContentType 'application/json' -Body $request -NoProxy -TimeoutSec 5
    if (-not $reply.routed) { throw 'RabbitMQ не направил сообщение в очередь аудита.' }
}

function Wait-Result([int]$Seconds, [string]$Failure, [scriptblock]$Check) {
    $watch = [Diagnostics.Stopwatch]::StartNew()
    do {
        $found = & $Check
        if ($found) { return $found }
        Start-Sleep -Milliseconds 500
    } while ($watch.Elapsed.TotalSeconds -lt $Seconds)
    throw $Failure
}

$session = Open-BffSession $GatewayUrl 'alice'
$csrf = Get-BffCsrf $GatewayUrl $session
$null = Get-DlqCount
$duplicateMetric = 'restaurant_audit_events_total\{[^}]*result="duplicate"[^}]*\}'
$attemptMetric = 'restaurant_audit_delivery_attempts_total'
$null = Get-Counter $duplicateMetric
$day = (Get-Date).AddDays(75).ToString('yyyy-MM-dd')
$booking = @{guestName="Lab 10 $([guid]::NewGuid())"; phone='+70000000000'; guestsCount=2;
    startTime="${day}T18:00:00"; endTime="${day}T19:00:00"; hallType='MAIN'}
$reservationId = $null

try {
    try {
        docker compose @composeArgs stop rabbitmq | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'Не удалось остановить RabbitMQ.' }
        $create = @{Uri="$GatewayUrl/api/reservations"; Method='Post'; WebSession=$session; Headers=$csrf;
            ContentType='application/json'; Body=($booking | ConvertTo-Json); NoProxy=$true; TimeoutSec=8}
        $response = Invoke-WebRequest @create
        if ($response.StatusCode -ne 201) { throw 'При отключённом RabbitMQ ожидался ответ 201.' }
        $reservationId = [long](($response.Content | ConvertFrom-Json).id)
        $pending = Wait-Result 20 'Outbox не подтвердил ожидающее событие после первой попытки.' {
            $row = Get-OutboxEvent $reservationId
            if ($row -and -not $row.published_at -and $row.attempt_count -ge 1) { $row }
        }
        if ((Get-AuditCounts $pending.event_id) -ne '0|0') { throw 'Событие уже обработано при остановленном брокере.' }
    } finally {
        docker compose @composeArgs start rabbitmq | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'RabbitMQ требуется запустить командой docker compose start rabbitmq.' }
    }

    $published = Wait-Result 70 'После запуска RabbitMQ событие не дошло до аудита.' {
        $row = Get-OutboxEvent $reservationId
        if ($row.published_at -and (Get-AuditCounts $pending.event_id) -eq '1|1') { $row }
    }
    if ($pending.event_id -ne $published.event_id) { throw 'Повтор публикации сменил eventId.' }
    $duplicatesBefore = Get-Counter $duplicateMetric
    Send-ToAudit $published.payload
    Send-ToAudit $published.payload
    $duplicates = Wait-Result 20 'Аудит не зафиксировал два дубля.' {
        $delta = (Get-Counter $duplicateMetric) - $duplicatesBefore
        if ($delta -ge 2) { $delta }
    }
    if ((Get-AuditCounts $published.event_id) -ne '1|1') { throw 'Повтор изменил число записей аудита или Inbox.' }

    $dlqBefore = Get-DlqCount
    $attemptsBefore = Get-Counter $attemptMetric
    Send-ToAudit '{"invalid":true}'
    $dlqIncrease = Wait-Result 25 'Некорректное сообщение не появилось в DLQ.' {
        $delta = (Get-DlqCount) - $dlqBefore
        if ($delta -gt 0) { $delta }
    }
    $invalidAttempts = (Get-Counter $attemptMetric) - $attemptsBefore
    if ($invalidAttempts -ne 3) { throw "Ожидалось три попытки обработки, получено $invalidAttempts." }
} finally {
    if ($reservationId) {
        $null = Invoke-RestMethod "$GatewayUrl/api/reservations/$reservationId/cancel" -Method Post -WebSession $session -Headers $csrf -NoProxy -TimeoutSec 8
    }
}

[pscustomobject]@{Status='OK'; ReservationId=$reservationId; CreatedWhileBrokerDown=201;
    EventId=$published.event_id; PendingAttempts=$pending.attempt_count; PublishedAt=$published.published_at;
    TotalPublishAttempts=$published.attempt_count; AuditRows=1; InboxRows=1; DuplicatesObserved=$duplicates;
    InvalidMessageAttempts=$invalidAttempts; DlqIncrease=$dlqIncrease; FinalReservationStatus='CANCELLED'}
