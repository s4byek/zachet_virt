param(
    [ValidateSet(37481,38671)][int]$Port = 37481,
    [ValidateRange(1,100)][int]$Count = 30
)
$ErrorActionPreference = 'Stop'
$url = "http://localhost:$Port"
$csrf = Invoke-RestMethod "$url/bff/csrf" -SessionVariable browser -TimeoutSec 10
$headers = @{$csrf.headerName = $csrf.token}
$date = (Get-Date).AddDays(1).ToString('yyyy-MM-dd')
$body = @{
    guestsCount=2; startTime="${date}T18:00:00"; endTime="${date}T19:00:00"
    hallType='MAIN'; nearWindow=$false
} | ConvertTo-Json -Compress

for ($i=1; $i -le $Count; $i++) {
    $result = Invoke-WebRequest -UseBasicParsing -WebSession $browser -Method Post `
        -Uri "$url/api/deposits/calculate" -Headers $headers -Body $body `
        -ContentType 'application/json' -TimeoutSec 10
    "$i / $Count   HTTP $($result.StatusCode)"
    Start-Sleep -Milliseconds 300
}
