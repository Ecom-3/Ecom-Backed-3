#Requires -RunAsAdministrator
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'
$targetPort = 3306
$service = Get-CimInstance Win32_Service |
    Where-Object { $_.Name -match '^MySQL\d+$' -and $_.State -eq 'Running' } |
    Select-Object -First 1
if (-not $service) { throw 'Could not find a running MySQL Windows service.' }

$defaultsFile = [regex]::Match($service.PathName, '--defaults-file="([^"]+)"')
if (-not $defaultsFile.Success) { throw "Could not find the MySQL defaults file for $($service.Name)." }
$configPath = $defaultsFile.Groups[1].Value
if (-not (Test-Path -LiteralPath $configPath)) { throw "MySQL config not found: $configPath" }

$listener = Get-NetTCPConnection -State Listen -LocalPort $targetPort -ErrorAction SilentlyContinue
if ($listener) { throw "Port $targetPort is already in use. Stop its listener before changing MySQL." }

$config = [System.IO.File]::ReadAllText($configPath)
$oldPortLines = [regex]::Matches($config, '(?m)^\s*port\s*=\s*3307\s*(?:#.*)?$')
if ($oldPortLines.Count -lt 2) { throw "Expected MySQL client and server port settings at 3307 in $configPath." }

$backupPath = "$configPath.before-3306.bak"
if (-not (Test-Path -LiteralPath $backupPath)) { Copy-Item -LiteralPath $configPath -Destination $backupPath }
$updatedConfig = [regex]::Replace($config, '(?m)^(\s*port\s*=\s*)3307(\s*(?:#.*)?)$', '${1}3306${2}')
[System.IO.File]::WriteAllText($configPath, $updatedConfig)

Restart-Service -Name $service.Name
$deadline = (Get-Date).AddSeconds(60)
do {
    Start-Sleep -Seconds 1
    $listener = Get-NetTCPConnection -State Listen -LocalPort $targetPort -ErrorAction SilentlyContinue
} while (-not $listener -and (Get-Date) -lt $deadline)

if (-not $listener) {
    Copy-Item -LiteralPath $backupPath -Destination $configPath -Force
    throw "MySQL did not listen on port $targetPort. The original config was restored from $backupPath."
}

Write-Host "MySQL service $($service.Name) is now listening on port $targetPort."
Write-Host 'Restart the e-commerce services with .\run-all-services.ps1 restart to use the new port.'
