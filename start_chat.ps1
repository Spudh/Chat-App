param(
    [int]$ClientCount = 2,
    [int]$Port = 5000,
    [int]$MaxClients = 100
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $projectRoot

Write-Host "[1/3] Compiling project..."
New-Item -ItemType Directory -Force out | Out-Null
$files = Get-ChildItem -Recurse -Filter *.java src/main/java | ForEach-Object { $_.FullName }
if (-not $files -or $files.Count -eq 0) {
    throw "No Java source files found under src/main/java"
}

javac -d out $files
if ($LASTEXITCODE -ne 0) {
    throw "Compilation failed."
}

Write-Host "[2/3] Starting server in a new terminal..."
$serverCommand = "Set-Location '$projectRoot'; java -cp out com.projectmidterm.server.ChatServerMain $Port $MaxClients"
Start-Process powershell -ArgumentList "-NoExit", "-Command", $serverCommand | Out-Null

Start-Sleep -Seconds 1

Write-Host "[3/3] Starting $ClientCount client window(s)..."
for ($i = 1; $i -le $ClientCount; $i++) {
    Start-Process javaw -ArgumentList "-cp", "out", "com.projectmidterm.client.ChatClientMain" -WorkingDirectory $projectRoot | Out-Null
}

Write-Host "Done. Server and client windows are running."
