$ErrorActionPreference = 'Stop'
Push-Location (Split-Path -Parent $PSScriptRoot)
try {
    $dir = Join-Path $HOME '.macchiatto'
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
    $envFile = Join-Path $dir 'emqx.env'
    if (!(Test-Path -LiteralPath $envFile)) {
        $password = 'Mx9-' + [guid]::NewGuid().ToString('N')
        $cookie = 'mx' + [guid]::NewGuid().ToString('N')
        @("EMQX_DASHBOARD__DEFAULT_PASSWORD=$password", "EMQX_NODE__COOKIE=$cookie") |
            Set-Content -LiteralPath $envFile -Encoding ascii
    }
    docker compose up -d --wait --wait-timeout 100 emqx
    if ($LASTEXITCODE) { throw 'EMQX did not start. Check docker compose logs emqx.' }
    Write-Host "MQTT tcp://127.0.0.1:1883"
    Write-Host "Dashboard http://127.0.0.1:18083/ (admin, initial password in $envFile)"
} finally {
    Pop-Location
}
