# =====================================================================
#  Idempotent Memurai (Redis-compatible) Launcher (for IntelliJ Before-Launch)
#  Checks 127.0.0.1:6379; if not listening, starts the Memurai Windows
#  service, waits until the port accepts TCP, then exits 0.
#
#  The app hard-requires Redis to start: sportsRedisMessageListenerContainer
#  failing to connect crashes the whole Spring context, not just the
#  sports realtime feature. Memurai (https://www.memurai.com/) is the
#  native Windows Redis-compatible service used for local dev.
# =====================================================================

$ErrorActionPreference = "Stop"

function Test-PortOpen {
    param([string]$TargetHost = "127.0.0.1", [int]$Port = 6379)
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $iar = $client.BeginConnect($TargetHost, $Port, $null, $null)
        if ($iar.AsyncWaitHandle.WaitOne(250, $false)) {
            $client.EndConnect($iar)
            return $true
        }
        return $false
    } catch {
        return $false
    } finally {
        $client.Dispose()
    }
}

if (Test-PortOpen) {
    Write-Host "Memurai (Redis) is already listening on 127.0.0.1:6379" -ForegroundColor Green
    exit 0
}

$service = Get-Service -Name "Memurai" -ErrorAction SilentlyContinue
if (-not $service) {
    Write-Error "Memurai service not found. Install it from https://www.memurai.com/ for local Redis support."
    exit 1
}

if ($service.Status -ne "Running") {
    Write-Host "Starting Memurai service..." -ForegroundColor Cyan
    Start-Service -Name "Memurai"
}

for ($i = 0; $i -lt 40; $i++) {
    if (Test-PortOpen) {
        Write-Host "Memurai (Redis) is ready on 127.0.0.1:6379" -ForegroundColor Green
        exit 0
    }
    Start-Sleep -Milliseconds 500
}

Write-Error "Memurai failed to listen on port 6379 within 20 seconds."
exit 1
