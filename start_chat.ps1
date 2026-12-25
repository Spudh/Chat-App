param(
    [ValidateRange(0, 100)]
    [int]$ClientCount = 2,
    [ValidateRange(1, 65535)]
    [int]$Port = 5000,
    [ValidateRange(1, 10000)]
    [int]$MaxClients = 100
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $projectRoot

Write-Host "[1/3] Compiling project..."
foreach ($name in @("CHAT_KEYSTORE", "CHAT_KEYSTORE_PASSWORD", "CHAT_TRUSTSTORE", "CHAT_TRUSTSTORE_PASSWORD")) {
    if (-not [Environment]::GetEnvironmentVariable($name, "Process")) {
        throw "Set $name before starting the application. See the README for TLS setup."
    }
}
foreach ($name in @("CHAT_KEYSTORE", "CHAT_TRUSTSTORE")) {
    if (-not (Test-Path -LiteralPath ([Environment]::GetEnvironmentVariable($name, "Process")) -PathType Leaf)) {
        throw "$name must point to an existing PKCS12 file."
    }
}

& "$projectRoot\mvnw.cmd" -q -DskipTests package dependency:build-classpath "-Dmdep.outputFile=target\classpath.txt" "-DincludeScope=runtime"
if ($LASTEXITCODE -ne 0) {
    throw "Build or dependency download failed."
}
$classpath = "target\classes;" + (Get-Content -Raw -LiteralPath "target\classpath.txt").Trim()

Write-Host "[2/3] Starting server in a new terminal..."
$portProbe = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Any, $Port)
$portProbe.ExclusiveAddressUse = $true
try {
    $portProbe.Start()
} catch {
    throw "Port $Port is unavailable. Stop the existing server or choose another port."
} finally {
    $portProbe.Stop()
}
$serverClasspath = $classpath.Replace("'", "''")
$serverCommand = "java -cp '$serverClasspath' com.wirelesschat.server.ChatServerMain $Port $MaxClients"
$server = Start-Process powershell -WorkingDirectory $projectRoot -ArgumentList "-NoExit", "-Command", $serverCommand -PassThru
Remove-Item Env:\CHAT_KEYSTORE_PASSWORD

$ready = $false
$deadline = [Diagnostics.Stopwatch]::StartNew()
while (-not $ready -and $deadline.Elapsed.TotalSeconds -lt 20) {
    if ($server.HasExited) {
        throw "The server window closed during startup."
    }
    $probe = [System.Net.Sockets.TcpClient]::new()
    try {
        $probe.Connect("127.0.0.1", $Port)
        $ready = $true
    } catch [System.Net.Sockets.SocketException] {
        Start-Sleep -Milliseconds 250
    } finally {
        $probe.Dispose()
    }
}
if (-not $ready) {
    throw "Server did not start within 20 seconds. Check its window for errors."
}

Write-Host "[3/3] Starting $ClientCount client window(s)..."
for ($i = 1; $i -le $ClientCount; $i++) {
    Start-Process javaw -ArgumentList "-cp", ('"' + $classpath + '"'), "com.wirelesschat.client.ChatClientMain" -WorkingDirectory $projectRoot | Out-Null
}

Write-Host "Done. Server and client windows are running."
