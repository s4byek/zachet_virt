function Open-BffSession([string]$GatewayUrl, [string]$Username = 'operator') {
    $browser = [Microsoft.PowerShell.Commands.WebRequestSession]::new()
    $page = Invoke-WebRequest -WebSession $browser -Uri "$GatewayUrl/oauth2/authorization/keycloak" -NoProxy -TimeoutSec 15
    $action = [Net.WebUtility]::HtmlDecode([regex]::Match($page.Content,
        '<form id="kc-form-login"[^>]*action="([^"]+)"').Groups[1].Value)
    if (-not $action) { throw 'Не найдена форма Keycloak. Проверьте запуск и realm restaurant.' }
    $cookies = ($page.Headers['Set-Cookie'] | ForEach-Object { ($_ -split ';')[0] }) -join '; '
    $null = Invoke-WebRequest -WebSession $browser -Method Post -Uri $action `
        -Headers @{Cookie=$cookies} -ContentType 'application/x-www-form-urlencoded' `
        -Body @{username=$Username; password="$Username-dev"} -NoProxy -TimeoutSec 15
    $null = $browser.Headers.Remove('Cookie')
    $me = Invoke-RestMethod -WebSession $browser -Uri "$GatewayUrl/bff/me" -NoProxy -TimeoutSec 10
    if (-not $me.authenticated -or $me.name -ne $Username) { throw "Не удалось войти как $Username." }
    return $browser
}

function Get-BffCsrf([string]$GatewayUrl, $Browser) {
    $csrf = Invoke-RestMethod -WebSession $Browser -Uri "$GatewayUrl/bff/csrf" -NoProxy -TimeoutSec 10
    return @{$csrf.headerName = $csrf.token}
}
