param(
    [string]$GatewayUrl = 'http://localhost:8088',
    $Session,
    [ValidateRange(1,1000)][int]$Limit = 5
)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/bff-session.ps1"
if (-not $Session) { $Session = Open-BffSession $GatewayUrl }
$requestId = [guid]::NewGuid().ToString()
$traceId = [guid]::NewGuid().ToString('N')
$headers = @{'X-Request-ID'=$requestId;traceparent="00-$traceId-00f067aa0ba902b7-01"}
$watch = [Diagnostics.Stopwatch]::StartNew()
try {
    $response = Invoke-WebRequest -WebSession $Session -Uri "$GatewayUrl/api/operator/audit?limit=$Limit" `
        -Headers $headers -NoProxy -TimeoutSec 8 -SkipHttpErrorCheck
} finally {
    $watch.Stop()
    foreach ($name in $headers.Keys) { $null = $Session.Headers.Remove($name) }
}
$problemType = if ($response.StatusCode -eq 503 -and $response.Headers['Content-Type'] -match 'json') {
    ($response.Content | ConvertFrom-Json).type
}
[pscustomobject]@{StatusCode=[int]$response.StatusCode;ElapsedMs=$watch.ElapsedMilliseconds;
    RequestId=$requestId;TraceId=$traceId;ProblemType=$problemType}
