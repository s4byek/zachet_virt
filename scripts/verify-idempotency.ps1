param([string]$GatewayUrl = 'http://localhost:8088')
$ErrorActionPreference = 'Stop'
if ($PSVersionTable.PSVersion.Major -lt 7) { throw 'Нужен PowerShell 7.' }
. "$PSScriptRoot/bff-session.ps1"
$session = Open-BffSession $GatewayUrl 'alice'
$csrf = Get-BffCsrf $GatewayUrl $session
$key = [guid]::NewGuid().ToString()
$name = "Reservation $key"
$day = (Get-Date).AddDays(60).ToString('yyyy-MM-dd')
$request = @{guestName=$name;phone='+70000000000';guestsCount=2;
    startTime="${day}T18:00:00";endTime="${day}T19:00:00";hallType='MAIN'}
function Send-Reservation([hashtable]$Body, [string]$Key, [bool]$IncludeCsrf = $true) {
    $headers = @{}
    if ($Key) { $headers['Idempotency-Key'] = $Key }
    if ($IncludeCsrf) { foreach ($header in $csrf.Keys) { $headers[$header] = $csrf[$header] } }
    try {
        Invoke-WebRequest -WebSession $session -Method Post -Uri "$GatewayUrl/api/reservations/idempotent" `
            -ContentType 'application/json' -Headers $headers -Body ($Body | ConvertTo-Json) `
            -NoProxy -TimeoutSec 8 -SkipHttpErrorCheck
    } finally {
        foreach ($header in $headers.Keys) { $null = $session.Headers.Remove($header) }
    }
}
$createdId = $null
try {
    $first = Send-Reservation $request $key
    if ($first.StatusCode -ne 201) { throw "Создание: ожидался 201, получен $($first.StatusCode). $($first.Content)" }
    $a = $first.Content | ConvertFrom-Json
    $createdId = $a.id
    $repeat = Send-Reservation $request $key
    if ($repeat.StatusCode -ne 201 -or $repeat.Headers['Idempotency-Replayed'] -ne 'true') {
        throw 'Повтор должен вернуть 201 и Idempotency-Replayed: true.'
    }
    $b = $repeat.Content | ConvertFrom-Json
    if ($a.id -ne $b.id -or $a.table.id -ne $b.table.id -or $a.depositAmount -ne $b.depositAmount) {
        throw 'Повтор изменил бронь, столик или сумму.'
    }
    if ($b.depositBreakdown) { throw 'Посетителю раскрыта формула депозита.' }
    $changed = $request.Clone()
    $changed.guestsCount = 3
    if ((Send-Reservation $changed $key).StatusCode -ne 422) { throw 'Изменённое тело должно вернуть 422.' }
    if ((Send-Reservation $request '').StatusCode -ne 400) { throw 'Отсутствующий ключ должен вернуть 400.' }
    if ((Send-Reservation $request 'bad-key').StatusCode -ne 400) { throw 'Некорректный ключ должен вернуть 400.' }
    if ((Send-Reservation $request $key $false).StatusCode -ne 403) { throw 'Ключ не должен обходить CSRF.' }
    $projectRoot = Split-Path $PSScriptRoot -Parent
    $dbUser = if ($env:DB_USER) { $env:DB_USER } else { 'diman' }
    $query = "SELECT (SELECT count(*) FROM reservations WHERE guest_name = '$name'), " +
        "(SELECT count(*) FROM reservation_idempotency WHERE operation_key = '$key'::uuid AND state = 'COMPLETED')"
    $counts = & docker compose -f (Join-Path $projectRoot 'compose.yaml') exec -T reservation-db `
        psql -U $dbUser -d restaurant_reservations -tA -v ON_ERROR_STOP=1 -c $query
    if ($LASTEXITCODE -ne 0 -or ($counts | Out-String).Trim() -ne '1|1') {
        throw 'PostgreSQL не подтвердила одну бронь и один завершённый ключ.'
    }
} finally {
    if ($createdId) {
        $null = Invoke-RestMethod -WebSession $session -Method Post -Uri "$GatewayUrl/api/reservations/$createdId/cancel" `
            -Headers $csrf -NoProxy -TimeoutSec 8
        foreach ($header in $csrf.Keys) { $null = $session.Headers.Remove($header) }
    }
}
[pscustomobject]@{Status='OK';ReservationId=$a.id;Table=$a.table.number;Deposit=$a.depositAmount;Key=$key;
    Replayed=$true;Mismatch=422;MissingKey=400;Csrf=403;Effects=1;Keys=1;FinalStatus='CANCELLED'}
