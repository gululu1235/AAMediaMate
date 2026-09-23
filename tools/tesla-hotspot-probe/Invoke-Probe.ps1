[CmdletBinding()]
param(
    [ValidateSet('Build', 'Check', 'Run', 'Restore')]
    [string]$Action = 'Check',
    [ValidatePattern('^[A-Za-z0-9._:-]+$')]
    [string]$Serial,
    [ValidateRange(60, 900)]
    [int]$Seconds = 300,
    [string]$SdkPath = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$JavaPath = 'C:\Program Files\Android\Android Studio\jbr'
)
$ErrorActionPreference = 'Stop'
$probeRoot = $PSScriptRoot
$buildRoot = Join-Path $probeRoot 'build'
$classes = Join-Path $buildRoot 'classes'
$dex = Join-Path $buildRoot 'dex'
$jar = Join-Path $buildRoot 'hotspot-probe.jar'
$androidJar = Join-Path $SdkPath 'platforms\android-36\android.jar'
$javac = Join-Path $JavaPath 'bin\javac.exe'
$java = Join-Path $JavaPath 'bin\java.exe'
$jarTool = Join-Path $JavaPath 'bin\jar.exe'
$d8 = Join-Path $SdkPath 'build-tools\36.0.0\lib\d8.jar'
$adb = Join-Path $SdkPath 'platform-tools\adb.exe'
foreach ($file in @($javac, $java, $jarTool, $androidJar, $d8)) {
    if (-not (Test-Path -LiteralPath $file)) { throw "Missing dependency: $file" }
}
New-Item -ItemType Directory -Force -Path $classes, $dex | Out-Null
$sources = @('HotspotProbe.java', 'ProbeHttp.java', 'ProbeHttpTest.java') | ForEach-Object { Join-Path $probeRoot $_ }
& $javac --release 11 -encoding UTF-8 -classpath $androidJar -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw 'Java compilation failed' }
& $java -classpath $classes com.gululu.aamediamate.probe.ProbeHttpTest
if ($LASTEXITCODE -ne 0) { throw 'HTTP checks failed' }
$classFiles = @(Get-ChildItem -LiteralPath $classes -Recurse -Filter '*.class' |
    Where-Object { $_.Name -notlike 'ProbeHttpTest*' } | ForEach-Object { $_.FullName })
& $java -cp $d8 com.android.tools.r8.D8 --min-api 30 --lib $androidJar --output $dex @classFiles
if ($LASTEXITCODE -ne 0) { throw 'DEX compilation failed' }
& $jarTool cf $jar -C $dex classes.dex
if ($LASTEXITCODE -ne 0) { throw 'JAR packaging failed' }
Write-Host "Built: $jar"
if ($Action -eq 'Build') { return }
if (-not (Test-Path -LiteralPath $adb)) { throw "Missing adb: $adb" }
if (-not $Serial) {
    $deviceLines = @(& $adb devices)
    if ($LASTEXITCODE -ne 0) { throw 'adb devices failed' }
    $devices = @($deviceLines | Where-Object { $_ -match '^\S+\s+device$' } |
        ForEach-Object { ($_ -split '\s+')[0] })
    if ($devices.Count -ne 1) { throw 'Connect exactly one authorized Android device, or specify -Serial.' }
    $Serial = $devices[0]
}
if ($Serial -notmatch '^[A-Za-z0-9._:-]+$') { throw 'Unsupported serial format' }
function Invoke-ProbeAdb {
    param([string[]]$Arguments)
    & $adb -s $Serial @Arguments
    if ($LASTEXITCODE -ne 0) { throw "adb command failed (exit $LASTEXITCODE)" }
}
Invoke-ProbeAdb -Arguments @('get-state')
Invoke-ProbeAdb -Arguments @('shell', 'mkdir', '-p', '/data/local/tmp/mediabridge-hotspot-probe')
Invoke-ProbeAdb -Arguments @('shell', 'chmod', '700', '/data/local/tmp/mediabridge-hotspot-probe')
Invoke-ProbeAdb -Arguments @('push', $jar, '/data/local/tmp/mediabridge-hotspot-probe/probe.jar')
$remote = 'CLASSPATH=/data/local/tmp/mediabridge-hotspot-probe/probe.jar app_process /system/bin com.gululu.aamediamate.probe.HotspotProbe'
if ($Action -eq 'Run') {
    Write-Host 'The hotspot will restart. Only one client is supported. Automatic recovery follows the timeout.'
    Write-Host 'Wait for READY, then open http://100.127.77.1:8766/ on the connected client.'
    Write-Host 'If interrupted, wait for this run to finish, then use -Action Restore if RESTORED was not printed.'
}
Invoke-ProbeAdb -Arguments @('shell', "$remote $($Action.ToLowerInvariant()) $Seconds")
