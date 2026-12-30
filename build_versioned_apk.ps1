param(
    [switch]$SkipTests,
    [string]$ReleasesDir = "c:\AT\water pull\apk_releases"
)

$ErrorActionPreference = "Stop"
$projectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$gradleFile  = Join-Path $projectRoot "app\build.gradle.kts"

if (-not (Test-Path $gradleFile)) {
    Write-Error "未找到 $gradleFile"
    exit 1
}

$gradleText = Get-Content -Path $gradleFile -Raw -Encoding UTF8
if ($gradleText -match 'versionCode\s*=\s*(\d+)') {
    $versionCode = $Matches[1]
} else {
    Write-Error "无法从 app/build.gradle.kts 解析 versionCode"
    exit 1
}
if ($gradleText -match 'versionName\s*=\s*"([^"]+)"') {
    $versionName = $Matches[1]
} else {
    Write-Error "无法从 app/build.gradle.kts 解析 versionName"
    exit 1
}

New-Item -ItemType Directory -Force -Path $ReleasesDir | Out-Null
$targetApk = Join-Path $ReleasesDir "WaterS3-Manager-v$versionName.apk"

# 严格禁止覆盖已有历史版本 APK
if (Test-Path $targetApk) {
    Write-Error "版本文件已存在，拒绝覆盖: $targetApk`n请先在 app/build.gradle.kts 中按序递增 versionCode 和 versionName（例如 v4.1.0 -> v4.2.0）后再构建。"
    exit 2
}

$env:JAVA_HOME = "C:\Program Files\Microsoft\jdk-17.0.21.103-hotspot"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"

Push-Location $projectRoot
try {
    $tasks = if ($SkipTests) { @("assembleDebug", "--no-daemon") } else { @("testDebugUnitTest", "assembleDebug", "--no-daemon") }
    Write-Host "[BUILD] 正在构建 WaterS3 Manager v$versionName (versionCode=$versionCode)..." -ForegroundColor Cyan
    & ".\gradlew.bat" @tasks
    if ($LASTEXITCODE -ne 0) {
        Write-Error "Gradle 构建失败，退出码: $LASTEXITCODE"
        exit $LASTEXITCODE
    }
} finally {
    Pop-Location
}

$srcApk = Join-Path $projectRoot "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $srcApk)) {
    Write-Error "未找到构建产物: $srcApk"
    exit 3
}

Copy-Item -Path $srcApk -Destination $targetApk -Force:$false
$hash = (Get-FileHash -Path $targetApk -Algorithm SHA256).Hash
$size = (Get-Item -Path $targetApk).Length

Write-Host "[OK] 已按序归档新版本 APK（未覆盖任何历史版本）:" -ForegroundColor Green
Write-Host "  路径: $targetApk"
Write-Host "  大小: $size bytes"
Write-Host "  SHA-256: $hash"
