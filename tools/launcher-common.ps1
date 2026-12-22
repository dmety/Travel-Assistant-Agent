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

function Start-TravelSemantic {
    $dir = Join-Path $env:LOCALAPPDATA 'TravelAssistant\semantic'
    $exe = Join-Path $dir 'qdrant.exe'
    if ($env:SEMANTIC_ENABLED -eq 'false' -or !(Test-Path -LiteralPath $exe)) { return }
    $env:SERVER_ADDRESS = '127.0.0.1'
    try {
        if (!(Test-Path "$dir/local.yaml")) { throw 'Missing config' }
        if (!(Get-Process qdrant -ErrorAction SilentlyContinue | Where-Object Path -eq $exe)) {
            Start-Process -FilePath $exe -WorkingDirectory $dir -WindowStyle Hidden -UseNewEnvironment -ArgumentList '--config-path local.yaml --disable-telemetry' -ErrorAction Stop
        }
        $env:SEMANTIC_ENABLED = 'true'
    } catch { Write-Warning 'Local semantic service unavailable. Using keyword search.' }
}
