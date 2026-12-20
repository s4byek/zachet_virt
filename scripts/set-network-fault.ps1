param(
    [ValidateSet('NORMAL','LATENCY','DISCONNECT')][string]$Mode = 'NORMAL',
    [ValidateRange(0,10000)][int]$LatencyMs = 1300,
    [ValidateRange(0,1000)][int]$JitterMs = 100,
    [string]$ProxyApi = 'http://localhost:8474'
)
$ErrorActionPreference = 'Stop'
$uri = "$ProxyApi/proxies/audit"
$proxy = Invoke-RestMethod $uri -NoProxy -TimeoutSec 5 -UserAgent 'restaurant-lab8'
if ($proxy.upstream -ne 'host.docker.internal:8081' -or $proxy.listen -notin @('0.0.0.0:8666','[::]:8666')) {
    throw 'Параметры proxy аудита отличаются от настроек ресторанного сервиса.'
}
$toxicName = 'restaurant-audit-latency'
if (@($proxy.toxics | Where-Object name -ne $toxicName).Count) {
    throw 'В proxy есть другие сетевые ограничения. Проверка остановлена.'
}
if (@($proxy.toxics | Where-Object name -eq $toxicName).Count) {
    $null = Invoke-RestMethod -Method Delete "$uri/toxics/$toxicName" -NoProxy -TimeoutSec 5 -UserAgent 'restaurant-lab8'
}
$body = @{name='audit';listen=$proxy.listen;upstream=$proxy.upstream;enabled=($Mode -ne 'DISCONNECT')} | ConvertTo-Json
$null = Invoke-RestMethod -Method Post -Uri $uri -ContentType 'application/json' -Body $body -NoProxy -TimeoutSec 5 -UserAgent 'restaurant-lab8'
if ($Mode -eq 'LATENCY') {
    $body = @{name=$toxicName;type='latency';stream='downstream';toxicity=1.0;
        attributes=@{latency=$LatencyMs;jitter=$JitterMs}} | ConvertTo-Json -Depth 4
    $null = Invoke-RestMethod -Method Post -Uri "$uri/toxics" -ContentType 'application/json' -Body $body -NoProxy -TimeoutSec 5 -UserAgent 'restaurant-lab8'
}
Invoke-RestMethod $uri -NoProxy -TimeoutSec 5 -UserAgent 'restaurant-lab8' | Select-Object name,enabled,toxics
