param(
    [string]$GatewayUrl = 'http://localhost:8088',
    [string]$BackendUrl = 'http://localhost:8080',
    [string]$TempoUrl = 'http://localhost:3200',
    [string]$LogDirectory = $env:LOG_DIR
)
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }

$projectRoot = Split-Path $PSScriptRoot -Parent
if (-not $LogDirectory) { $LogDirectory = Join-Path $projectRoot 'runtime-logs' }
$services = @('gateway-service', 'reservation-service', 'audit-service')
$checks = [Collections.Generic.List[string]]::new()
$uuidPattern = '^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$'
$GatewayUrl = $GatewayUrl.TrimEnd('/')
$BackendUrl = $BackendUrl.TrimEnd('/')
$TempoUrl = $TempoUrl.TrimEnd('/')

function Assert-Check([bool]$Condition, [string]$Label) {
    if (-not $Condition) { throw $Label }
    $checks.Add($Label)
}

function Assert-Status($Response, [int]$Expected, [string]$Label) {
    Assert-Check ([int]$Response.StatusCode -eq $Expected) "$Label : ожидался HTTP $Expected, получен $($Response.StatusCode)."
}

function Invoke-Gateway($Browser, [string]$Path, [string]$Method = 'GET',
        [hashtable]$Headers = @{}, $Body = $null) {
    $parameters = @{
        Uri = "$GatewayUrl$Path"; Method = $Method; Headers = $Headers
        SkipHttpErrorCheck = $true; NoProxy = $true; TimeoutSec = 10
    }
    if ($Browser) { $parameters.WebSession = $Browser }
    if ($null -ne $Body) { $parameters.Body = $Body; $parameters.ContentType = 'application/json' }
    try { Invoke-WebRequest @parameters }
    finally {
        # PowerShell может сохранить заголовки предыдущего запроса в WebRequestSession.
        if ($Browser) { foreach ($name in $Headers.Keys) { $null = $Browser.Headers.Remove($name) } }
    }
}

function Login([string]$Username) {
    $browser = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
    $page = Invoke-WebRequest -WebSession $browser -Uri "$GatewayUrl/oauth2/authorization/keycloak" -NoProxy -TimeoutSec 15
    $action = [Net.WebUtility]::HtmlDecode([regex]::Match($page.Content,
        '<form id="kc-form-login"[^>]*action="([^"]+)"').Groups[1].Value)
    if (-not $action) { throw 'Не найдена форма Keycloak. Проверьте запуск и realm.' }
    # Для локального HTTP передаём cookies ответившего Keycloak, не выводя их значений.
    $cookies = ($page.Headers['Set-Cookie'] | ForEach-Object { ($_ -split ';')[0] }) -join '; '
    $null = Invoke-WebRequest -WebSession $browser -Method Post -Uri $action `
        -Headers @{Cookie=$cookies} -ContentType 'application/x-www-form-urlencoded' `
        -Body @{username=$Username;password="$Username-dev"} -NoProxy -TimeoutSec 15
    $null = $browser.Headers.Remove('Cookie')
    $me = Invoke-RestMethod -WebSession $browser -Uri "$GatewayUrl/bff/me" -NoProxy -TimeoutSec 10
    Assert-Check ($me.authenticated -and $me.name -eq $Username) "Вход $Username не завершился."
    return $browser
}

function Convert-HexId([string]$Value) {
    if ($Value -match '^[0-9a-f]{16}$|^[0-9a-f]{32}$') { return $Value }
    [Convert]::ToHexString([Convert]::FromBase64String($Value)).ToLowerInvariant()
}

function Find-Log([string]$Path, [string]$RequestId, [string]$TraceId = '') {
    foreach ($line in @(Select-String -LiteralPath $Path -SimpleMatch $RequestId)) {
        try { $entry = $line.Line | ConvertFrom-Json -ErrorAction Stop }
        catch { continue }
        if ($entry.requestId -eq $RequestId -and (-not $TraceId -or $entry.traceId -eq $TraceId)) {
            $entry
        }
    }
}

foreach ($service in $services) {
    Assert-Check (Test-Path -LiteralPath (Join-Path $LogDirectory "$service.log")) "Не найден лог $service в $LogDirectory. При другом LOG_DIR передайте -LogDirectory."
}

$anonymous = Invoke-Gateway $null '/api/reservations'
Assert-Status $anonymous 401 'Брони без входа'
$direct = Invoke-WebRequest -Uri "$BackendUrl/api/reservations" -NoProxy -TimeoutSec 10 -SkipHttpErrorCheck
Assert-Status $direct 401 'Прямой backend без JWT'

# Используем Authorization Code, как браузер; токены BFF не читаем.
$operator = Login 'operator'
$alice = Login 'alice'
$sessionCookie = $operator.Cookies.GetCookies([uri]$GatewayUrl)['SESSION']
Assert-Check ($null -ne $sessionCookie -and $sessionCookie.HttpOnly) 'Нет защищённой cookie SESSION.'
Assert-Status (Invoke-Gateway $alice '/api/reservations') 200 'Брони через Token Relay'
Assert-Status (Invoke-Gateway $alice '/api/operator/audit?limit=1') 403 'Аудит для посетителя'
Assert-Status (Invoke-Gateway $operator '/api/operator/audit?limit=1') 200 'Аудит для оператора'

# В Redis проверяем поля именно этой сессии, не считывая токены и другие значения.
$sessionId = [Uri]::UnescapeDataString($sessionCookie.Value)
if ($sessionId -notmatch $uuidPattern) {
    $sessionId = [Text.Encoding]::UTF8.GetString([Convert]::FromBase64String($sessionId))
}
Assert-Check ($sessionId -match $uuidPattern) 'Не удалось определить идентификатор серверной сессии.'
$sessionKey = "restaurant:gateway:sessions:sessions:$sessionId"
$fields = @(& docker compose --project-directory $projectRoot exec -T redis redis-cli --raw HKEYS $sessionKey)
if ($LASTEXITCODE -ne 0) { throw 'Не удалось проверить Redis через Docker Compose.' }
Assert-Check ($fields -contains 'sessionAttr:SPRING_SECURITY_CONTEXT') 'В Redis нет SecurityContext текущей сессии.'
Assert-Check (@($fields | Where-Object { $_ -like '*AUTHORIZED_CLIENTS' }).Count -eq 1) 'В Redis нет OAuth-клиента текущей сессии.'

$invalid = Invoke-Gateway $operator '/bff/me' 'GET' @{'X-Request-ID'='1-1-1-1-1'}
Assert-Status $invalid 200 'Локальный endpoint BFF'
Assert-Check ([string]$invalid.Headers['X-Request-ID'] -match $uuidPattern) 'Неверный Request ID не заменён UUID.'

$denied = Invoke-Gateway $operator '/api/reservations' 'POST' @{'X-Request-ID'='not-a-uuid'} '{}'
Assert-Status $denied 403 'POST без CSRF'
$deniedId = [string]$denied.Headers['X-Request-ID']
Assert-Check ($deniedId -match $uuidPattern -and @($denied.Headers['X-Request-ID']).Count -eq 1) 'При отказе CSRF отсутствует единственный корректный Request ID.'
$csrf = Invoke-RestMethod -WebSession $operator -Uri "$GatewayUrl/bff/csrf" -NoProxy -TimeoutSec 10
$validated = Invoke-Gateway $operator '/api/reservations' 'POST' @{$csrf.headerName=$csrf.token} '{}'
Assert-Status $validated 400 'POST с CSRF и незаполненными данными брони'

$requestId = [guid]::NewGuid().ToString()
$traceId = [guid]::NewGuid().ToString('N')
$response = Invoke-Gateway $operator '/api/operator/audit?limit=1' 'GET' @{
    'X-Request-ID'=$requestId.ToUpperInvariant(); traceparent="00-$traceId-00f067aa0ba902b7-01"
}
Assert-Status $response 200 'Цепочка Gateway — бронирование — аудит'
Assert-Check (@($response.Headers['X-Request-ID']).Count -eq 1 -and [string]$response.Headers['X-Request-ID'] -eq $requestId) 'Request ID потерян, продублирован или не нормализован.'

$missingId = [guid]::NewGuid().ToString()
$missing = Invoke-Gateway $operator '/api/reservations/9223372036854775807' 'GET' @{'X-Request-ID'=$missingId}
Assert-Status $missing 404 'Несуществующая бронь'
Assert-Check ([string]$missing.Headers['X-Request-ID'] -eq $missingId) 'Ошибка backend потеряла Request ID.'

# Экспорт идёт пакетами, поэтому даём Tempo до 30 секунд на получение всех спанов.
$httpSpans = @()
for ($attempt = 0; $attempt -lt 15; $attempt++) {
    $result = Invoke-WebRequest -Uri "$TempoUrl/api/traces/$traceId" -Headers @{Accept='application/json'} `
        -NoProxy -TimeoutSec 5 -SkipHttpErrorCheck
    if ($result.StatusCode -eq 200) {
        $trace = $result.Content | ConvertFrom-Json
        $httpSpans = @(foreach ($batch in (@($trace.batches) + @($trace.resourceSpans))) {
            $service = ($batch.resource.attributes | Where-Object { $_.key -eq 'service.name' }).value.stringValue
            foreach ($scope in (@($batch.scopeSpans) + @($batch.instrumentationLibrarySpans))) {
                foreach ($span in $scope.spans) {
                    if ($span.name -match '(?i)^http ') {
                        [pscustomobject]@{
                            Service=$service; Kind=$span.kind; Id=(Convert-HexId $span.spanId)
                            Parent=if ($span.parentSpanId) { Convert-HexId $span.parentSpanId } else { '' }
                            Trace=(Convert-HexId $span.traceId)
                        }
                    }
                }
            }
        })
        if ($httpSpans.Count -eq 5 -and @($services | Where-Object { $_ -notin $httpSpans.Service }).Count -eq 0) { break }
    }
    Start-Sleep -Seconds 2
}
Assert-Check ($httpSpans.Count -eq 5) 'Tempo не получил пять HTTP-спанов. Проверьте Collector и параметры экспорта.'
Assert-Check (@($httpSpans | Where-Object { $_.Trace -ne $traceId }).Count -eq 0) 'У спанов разные Trace ID.'
Assert-Check (@($httpSpans.Id | Sort-Object -Unique).Count -eq 5) 'Span ID дублируются.'
$gatewayServer = $httpSpans | Where-Object { $_.Service -eq 'gateway-service' -and $_.Kind -eq 'SPAN_KIND_SERVER' }
$gatewayClient = $httpSpans | Where-Object { $_.Service -eq 'gateway-service' -and $_.Kind -eq 'SPAN_KIND_CLIENT' }
$reservationServer = $httpSpans | Where-Object { $_.Service -eq 'reservation-service' -and $_.Kind -eq 'SPAN_KIND_SERVER' }
$reservationClient = $httpSpans | Where-Object { $_.Service -eq 'reservation-service' -and $_.Kind -eq 'SPAN_KIND_CLIENT' }
$auditServer = $httpSpans | Where-Object { $_.Service -eq 'audit-service' -and $_.Kind -eq 'SPAN_KIND_SERVER' }
Assert-Check ($gatewayServer.Parent -eq '00f067aa0ba902b7' -and $gatewayClient.Parent -eq $gatewayServer.Id -and
    $reservationServer.Parent -eq $gatewayClient.Id -and $reservationClient.Parent -eq $reservationServer.Id -and
    $auditServer.Parent -eq $reservationClient.Id) 'Нарушены родительские связи пяти HTTP-спанов.'

foreach ($service in $services) {
    $path = Join-Path $LogDirectory "$service.log"
    $matched = @(Find-Log $path $requestId $traceId)
    Assert-Check ($matched.Count -gt 0) "В логе $service нет общего Request ID и Trace ID."
}
$gatewayLog = Join-Path $LogDirectory 'gateway-service.log'
$reservationLog = Join-Path $LogDirectory 'reservation-service.log'
$auditLog = Join-Path $LogDirectory 'audit-service.log'
Assert-Check (@(Find-Log $gatewayLog $deniedId).Count -gt 0) 'Отказ CSRF не записан в лог Gateway.'
Assert-Check (@(Find-Log $reservationLog $deniedId).Count -eq 0) 'Запрос без CSRF дошёл до backend.'
foreach ($path in @($gatewayLog, $reservationLog)) {
    Assert-Check (@(Find-Log $path $missingId).Count -gt 0) "В $path нет корреляции ошибочного запроса."
}
Assert-Check (@(Find-Log $auditLog $missingId).Count -eq 0) 'Запрос несуществующей брони вызвал сервис аудита.'

[pscustomobject]@{
    Status='OK'; Checks=$checks.Count; Redis='OK'; TokenRelay='OK'; Csrf='OK'; Roles='OK'
    RequestId=$requestId; TraceId=$traceId; HttpSpans=$httpSpans.Count; Services=($services -join ', ')
}
