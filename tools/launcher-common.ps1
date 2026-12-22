# Shared configuration for the Windows client and server launchers.
function Import-TravelEnvironment([string]$Root) {
    $envFile = Join-Path $Root '.env'
    if (Test-Path -LiteralPath $envFile -PathType Leaf) {
        foreach ($line in Get-Content -LiteralPath $envFile -Encoding utf8) {
            if ($line -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)\s*=(.*)$') { continue }
            $name = $Matches[1]
            $value = $Matches[2].Trim()
            if ($value -match '^("(.*)"|''(.*)'')$') {
                $value = $value.Substring(1, $value.Length - 2)
            }
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    } else {
        Write-Host '[warn] .env not found. Using the current environment.'
    }

    if (-not $env:AMAP_KEY -and $env:AMAP_API_KEY) {
        $env:AMAP_KEY = $env:AMAP_API_KEY
    }
}

function Get-TravelServerPort([string]$Override) {
    $value = $Override
    if (-not $value) { $value = $env:SERVER_PORT }
    if (-not $value) { $value = '8080' }
    $port = 0
    if ($value -notmatch '^\d{1,5}$' -or
        -not [int]::TryParse($value, [ref]$port) -or $port -lt 1 -or $port -gt 65535) {
        throw 'Invalid server port. Use a number from 1 to 65535.'
    }
    return $port
}

# Local launches use the same Vue output as Maven. Keep the packaged UI as fallback.
function Set-TravelLocalWebRoot {
    if (-not $env:SPRING_WEB_RESOURCES_STATICLOCATIONS -and -not $env:SPRING_WEB_RESOURCES_STATIC_LOCATIONS) {
        $env:SPRING_WEB_RESOURCES_STATICLOCATIONS = 'file:./travel-server/target/generated-web/static/,classpath:/static/'
    }
}
