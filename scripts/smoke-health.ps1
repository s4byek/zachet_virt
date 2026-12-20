param(
    [string]$GatewayUrl = 'http://localhost:8088',
    [string]$ReservationUrl = 'http://localhost:8080',
    [string]$AuditUrl = 'http://localhost:8081',
    [string]$GatewayManagementUrl = 'http://localhost:9088',
    [string]$ReservationManagementUrl = 'http://localhost:19080',
    [string]$AuditManagementUrl = 'http://localhost:9081',
    [string]$PrometheusUrl = 'http://localhost:19090',
    [string]$AlertmanagerUrl = 'http://localhost:9093',
    [string]$LokiUrl = 'http://localhost:3100',
    [string]$TempoUrl = 'http://localhost:3200',
    [string]$GrafanaUrl = 'http://localhost:3000'
)
$ErrorActionPreference = 'Stop'
$urls = @(
    "$GatewayUrl/livez", "$GatewayUrl/readyz",
    "$ReservationUrl/livez", "$ReservationUrl/readyz",
    "$AuditUrl/livez", "$AuditUrl/readyz",
    "$GatewayManagementUrl/actuator/prometheus",
    "$ReservationManagementUrl/actuator/prometheus",
    "$AuditManagementUrl/actuator/prometheus",
    "$PrometheusUrl/-/ready", "$AlertmanagerUrl/-/ready",
    "$LokiUrl/ready", "$TempoUrl/ready", "$GrafanaUrl/api/health"
)
foreach ($url in $urls) {
    $response = Invoke-WebRequest -Uri $url -NoProxy -TimeoutSec 10
    if ($response.StatusCode -ne 200) { throw "Не готов: $url" }
    [pscustomobject]@{Url=$url; Status=[int]$response.StatusCode}
}
