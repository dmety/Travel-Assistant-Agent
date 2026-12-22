# Launch the interactive CLI with UTF-8 console and JVM encodings.
# Usage: .\tools\run-client.ps1 [base URL]

param(
    [Parameter(Position = 0)]
    [string]$BaseUrl,
    [ValidateSet('always','auto','never')]
    [string]$Color = 'always',
    [switch]$LaunchLocal,
    [Parameter(ValueFromRemainingArguments)]
    [string[]]$ClientArguments
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root
. (Join-Path $PSScriptRoot 'launcher-common.ps1')
Import-TravelEnvironment $root

$java = Get-Command java.exe -CommandType Application -ErrorAction SilentlyContinue |
    Select-Object -First 1 -ExpandProperty Source
if (-not $java -and $env:JAVA_HOME) {
    $candidate = Join-Path $env:JAVA_HOME 'bin/java.exe'
    if (Test-Path -LiteralPath $candidate -PathType Leaf) { $java = $candidate }
}
if (-not $java) {
    Write-Host '[error] JDK 21 is required. Set JAVA_HOME or add Java to PATH.'
    exit 1
}

$jar = Join-Path $root 'travel-client/target/travel-client-0.1.0-SNAPSHOT.jar'
if (-not (Test-Path -LiteralPath $jar)) {
    Write-Host '[error] CLI jar not found. Build first: mvn -pl travel-client -am package -DskipTests'
    exit 1
}

$utf8 = [System.Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = $utf8
[Console]::OutputEncoding = $utf8
$OutputEncoding = $utf8
$null = chcp 65001

if ($LaunchLocal -or -not $BaseUrl) {
    $port = Get-TravelServerPort $env:TRAVEL_CLI_PORT
    $BaseUrl = "http://localhost:$port"
}

if ($LaunchLocal) {
    $BaseUrl = "http://127.0.0.1:$port"
    $env:SERVER_PORT = [string]$port
    if ($env:TRAVEL_CLI_SELFTEST) {
        Write-Host "[selftest] Client JAR found. Local server URL: $BaseUrl"
        foreach ($name in 'BAIDU_BROWSER_AK','BAIDU_AK','AMAP_KEY','DEEPSEEK_API_KEY') {
            $state = if ([Environment]::GetEnvironmentVariable($name, 'Process')) { 'loaded' } else { 'missing' }
            Write-Host "[selftest] $name = $state"
        }
        exit 0
    }

    function Test-TravelServerReady {
        try {
            $health = Invoke-RestMethod -Uri "$BaseUrl/api/health" -TimeoutSec 2 -NoProxy -MaximumRedirection 0
            return $health.application -eq 'travel-assistant' -and $health.status -eq 'UP'
        } catch {
            return $false
        }
    }

    if (Test-TravelServerReady) {
        Write-Host "[ok] Reusing Travel Assistant at $BaseUrl. Restart the backend to apply .env changes."
    } else {
        if (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) {
            Write-Host "[error] Port $port is in use and Travel Assistant is not ready. Check the service or change TRAVEL_CLI_PORT."
            exit 1
        }
        $serverJar = 'travel-server/target/travel-server-0.1.0-SNAPSHOT.jar'
        if (-not (Test-Path -LiteralPath $serverJar -PathType Leaf)) {
            Write-Host '[error] Server JAR not found. Build first: mvn -pl travel-server,travel-client -am package -DskipTests'
            exit 1
        }
        Write-Host "[*] Starting backend at $BaseUrl"
        Set-TravelLocalWebRoot
        $server = Start-Process -FilePath $java -ArgumentList @('-Dfile.encoding=UTF-8','-jar',$serverJar) `
            -WorkingDirectory $root -WindowStyle Hidden -PassThru
        $timer = [Diagnostics.Stopwatch]::StartNew()
        $ready = $false
        while (-not $server.HasExited -and $timer.Elapsed.TotalSeconds -lt 45) {
            if (Test-TravelServerReady) { $ready = $true; break }
            Start-Sleep -Milliseconds 500
        }
        if (-not $ready) {
            if (-not $server.HasExited) { Stop-Process -InputObject $server -ErrorAction SilentlyContinue }
            Write-Host "[error] Backend did not become ready. Run tools\run-server.bat $port to see the startup error."
            exit 1
        }
        Write-Host "[ok] Backend ready (PID $($server.Id)). Web: $BaseUrl/"
    }
}

# This script is explicitly interactive. Windows Terminal/ConPTY supports VT;
# JLine otherwise treats an unset TERM as `dumb` and disables the full-screen UI.
if (-not $env:TERM -or $env:TERM -eq 'dumb') {
    $env:TERM = 'xterm-256color'
}

$javaArgs = @(
    '-Dfile.encoding=UTF-8',
    '-Dstdout.encoding=UTF-8',
    '-Dstderr.encoding=UTF-8'
)
if (-not $ClientArguments.Count) {
    $javaArgs += @('-Dtravel.cli.forceInteractive=true', "-Dtravel.cli.color=$Color")
}
$javaArgs += @('-jar', $jar, $BaseUrl) + $ClientArguments
& $java @javaArgs
exit $LASTEXITCODE
