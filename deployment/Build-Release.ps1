param(
    [string]$OutputDirectory = (Join-Path $PSScriptRoot 'releases'),
    [string]$FrontendApiBaseUrl = ''
)

$ErrorActionPreference = 'Stop'
$backendDir = Split-Path -Parent $PSScriptRoot
$workspaceDir = Split-Path -Parent $backendDir
$frontendCandidates = @('Ecom-Frontend-2', 'Ecom-Frontend') | ForEach-Object { Join-Path $workspaceDir $_ }
$frontendDir = $frontendCandidates | Where-Object { Test-Path -LiteralPath (Join-Path $_ 'package.json') } | Select-Object -First 1
if (-not $frontendDir) { throw "Could not find the frontend beside the backend under $workspaceDir. Expected Ecom-Frontend-2 or Ecom-Frontend." }
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$releaseDir = Join-Path ([IO.Path]::GetFullPath($OutputDirectory)) $stamp
$services = @(
    'Ecom-eureka-server',
    'Ecom-config-server',
    'Ecom-Org-access',
    'customer-profile-service',
    'catalog-service',
    'inventory-service',
    'cart-service',
    'notification-service',
    'fulfillment-service',
    'payment-service',
    'order-service',
    'Ecom-api-gateway'
)

if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) { throw 'Maven is required on PATH.' }
if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'Java is required on PATH.' }
if (-not (Get-Command npm -ErrorAction SilentlyContinue)) { throw 'Node.js/npm is required on PATH.' }
$priorErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
$version = (& java -version 2>&1 | Out-String)
$ErrorActionPreference = $priorErrorAction
if ($version -notmatch 'version "21\.') { throw 'Java 21 is required to build the backend.' }

New-Item -ItemType Directory -Force -Path $releaseDir | Out-Null
$backendModules = Join-Path $releaseDir 'backend'
New-Item -ItemType Directory -Force -Path $backendModules | Out-Null

Write-Host 'Installing the shared HTTP sync library into the local Maven repository...'
Push-Location (Join-Path $backendDir 'http-sync')
try {
    & mvn -B install
    if ($LASTEXITCODE -ne 0) { throw 'http-sync Maven install failed.' }
} finally { Pop-Location }

foreach ($service in $services) {
    $serviceDir = Join-Path $backendDir $service
    Write-Host "Packaging $service..."
    Push-Location $serviceDir
    try {
        & mvn -B package
        if ($LASTEXITCODE -ne 0) { throw "Maven package failed for $service." }
    } finally { Pop-Location }

    $jar = @(Get-ChildItem -LiteralPath (Join-Path $serviceDir 'target') -Filter '*.jar' -File |
        Where-Object { $_.Name -notlike '*-plain.jar' -and $_.Name -notlike '*-original.jar' } |
        Sort-Object LastWriteTime -Descending)
    if ($jar.Count -eq 0) { throw "No executable jar was produced for $service." }
    Copy-Item -LiteralPath $jar[0].FullName -Destination (Join-Path $backendModules "$service.jar")
}

Write-Host 'Building the frontend production bundle...'
$frontendBuildDir = Join-Path ([IO.Path]::GetTempPath()) "ahaara-frontend-build-$stamp"
$frontendBuildDist = Join-Path $frontendBuildDir 'dist'
New-Item -ItemType Directory -Force -Path $frontendBuildDir | Out-Null
# Build from a clean temporary copy so npm ci never deletes or replaces files
# under a developer's live node_modules (which may be locked by an IDE or dev server).
Get-ChildItem -LiteralPath $frontendDir -Force |
    Where-Object { $_.Name -notin @('node_modules', 'dist', '.git') } |
    Copy-Item -Destination $frontendBuildDir -Recurse -Force
Push-Location $frontendBuildDir
$hadFrontendApiBaseUrl = Test-Path Env:VITE_API_BASE_URL
$previousFrontendApiBaseUrl = $env:VITE_API_BASE_URL
try {
    & npm ci
    if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
    $env:VITE_API_BASE_URL = $FrontendApiBaseUrl
    & npm run build
    if ($LASTEXITCODE -ne 0) { throw 'Frontend production build failed.' }
} finally {
    if ($hadFrontendApiBaseUrl) { $env:VITE_API_BASE_URL = $previousFrontendApiBaseUrl }
    else { Remove-Item Env:VITE_API_BASE_URL -ErrorAction SilentlyContinue }
    Pop-Location
}
Copy-Item -LiteralPath $frontendBuildDist -Destination (Join-Path $releaseDir 'frontend') -Recurse
$defaultProductImage = Join-Path $frontendDir 'src\assets\images\mango_pickle_jar.png'
if (-not (Test-Path -LiteralPath $defaultProductImage)) { throw "Default product image is missing: $defaultProductImage" }
Copy-Item -LiteralPath $defaultProductImage -Destination (Join-Path $releaseDir 'frontend\product-placeholder.png') -Force

Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Start-Release.ps1') -Destination $releaseDir
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'Stop-Release.ps1') -Destination $releaseDir
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'nginx.conf.example') -Destination $releaseDir
Copy-Item -LiteralPath (Join-Path $PSScriptRoot '.env.example') -Destination $releaseDir
Copy-Item -LiteralPath (Join-Path $PSScriptRoot 'README.md') -Destination $releaseDir

# Runtime Flyway is disabled, so ship every reviewed service migration beside
# the binaries instead of requiring the deployment host to have the source repo.
$databaseDir = Join-Path $releaseDir 'database'
New-Item -ItemType Directory -Force -Path $databaseDir | Out-Null
foreach ($service in $services) {
    $migrationDir = Join-Path $backendDir "$service\src\main\resources\db\migration"
    if (Test-Path -LiteralPath $migrationDir) {
        $sqlFiles = @(Get-ChildItem -LiteralPath $migrationDir -Filter '*.sql' -File | Sort-Object Name)
        if ($sqlFiles.Count -gt 0) {
            $targetDir = Join-Path $databaseDir $service
            New-Item -ItemType Directory -Force -Path $targetDir | Out-Null
            Copy-Item -LiteralPath $sqlFiles.FullName -Destination $targetDir
        }
    }
}

Write-Host "Release ready: $releaseDir"
Write-Host 'The release contains compiled jars and static frontend files. It does not contain .env or database credentials.'
