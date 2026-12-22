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
    $dir = Join-Path (Split-Path -Parent $PSScriptRoot) 'semantic'
    $exe = Join-Path $dir 'qdrant.exe'
    if ($env:SEMANTIC_ENABLED -eq 'false' -or !(Test-Path -LiteralPath $exe)) { return }
    $env:SERVER_ADDRESS = '127.0.0.1'
    try {
        $config = Join-Path $dir 'local.yaml'
        if (!(Test-Path -LiteralPath $config)) { throw 'Missing config' }
        if ((Get-FileHash -LiteralPath $exe).Hash -ne '25A791043CA1E075B7A26022E641B91B71C870ACDC713A3FDB721CA158B5CE86') {
            throw 'Unexpected Qdrant binary'
        }
        if (!(Get-Process qdrant -ErrorAction SilentlyContinue | Where-Object Path -eq $exe)) {
            Start-Process -FilePath $exe -WorkingDirectory $dir -WindowStyle Hidden -UseNewEnvironment -ArgumentList ('--config-path "{0}" --disable-telemetry' -f $config) -ErrorAction Stop
        }
        $env:SEMANTIC_MODEL_DIR = $dir
        $env:SEMANTIC_ENABLED = 'true'
    } catch { Write-Warning 'Local semantic service unavailable. Using keyword search.' }
}
