param(
    [ValidateSet('37481', '38671')]
    [string]$StartPort,
    [switch]$CheckOnly
)

$ErrorActionPreference = 'Stop'
$names = 'APP_PORT', 'KC_PORT', 'JENKINS_PORT', 'GRAFANA_PORT', 'PROM_PORT'
$ranges = 37481, 38671
if ($StartPort) { $ranges = [int]$StartPort }

foreach ($first in $ranges) {
    try {
        foreach ($port in $first..($first + 4)) {
            $socket = [Net.Sockets.Socket]::new('InterNetwork', 'Stream', 'Tcp')
            try {
                $socket.ExclusiveAddressUse = $true
                $socket.Bind([Net.IPEndPoint]::new([Net.IPAddress]::Loopback, $port))
            } finally {
                $socket.Dispose()
            }
        }
    } catch [Net.Sockets.SocketException] {
        [Console]::Error.WriteLine("Cannot bind 127.0.0.1:$port")
        continue
    }

    $lines = for ($i = 0; $i -lt $names.Count; $i++) {
        "$($names[$i])=$($first + $i)"
    }
    if (!$CheckOnly) {
        $path = Join-Path (Split-Path $PSScriptRoot) '.env'
        $content = ($lines -join "`n") + "`n"
        if ([IO.File]::Exists($path)) {
            if ([IO.File]::ReadAllText($path) -cne $content) {
                throw 'Different .env exists. Move it before retrying.'
            }
        } else {
            $file = [IO.File]::Open($path, 'CreateNew', 'Write')
            try {
                $bytes = [Text.Encoding]::ASCII.GetBytes($content)
                $file.Write($bytes, 0, $bytes.Length)
            } finally {
                $file.Dispose()
            }
        }
    }
    $lines
    return
}
throw 'No available port range.'
