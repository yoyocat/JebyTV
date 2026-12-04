$ErrorActionPreference='Continue'
$TC  = "D:\rembyTV\toolchain"
$SDK = "$TC\android-sdk"
$env:JAVA_HOME = "$TC\jdk\jdk-17.0.2"
$env:SDK_TEST_BASE_URL = "https://mirrors.cloud.tencent.com/AndroidSDK/"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
$SDKM = "$SDK\cmdline-tools\latest\bin\sdkmanager.bat"

Write-Output "=== 接受许可 ==="
1..60 | ForEach-Object { "y" } | & $SDKM --sdk_root="$SDK" --licenses 2>&1 | Select-Object -Last 3

Write-Output ""
Write-Output "=== 安装 platform-tools / android-35 / build-tools 35.0.0 ==="
$sw = [Diagnostics.Stopwatch]::StartNew()
& $SDKM --sdk_root="$SDK" "platform-tools" "platforms;android-35" "build-tools;35.0.0" 2>&1 | Select-Object -Last 12
$sw.Stop()
Write-Output ("耗时 {0:N0}s" -f $sw.Elapsed.TotalSeconds)

Write-Output ""
Write-Output "=== 结果 ==="
foreach($p in @("platform-tools","platforms\android-35","build-tools\35.0.0")){
  $full = Join-Path $SDK $p
  Write-Output ("{0,-24} {1}" -f $p, (Test-Path $full))
}
if(Test-Path "$SDK\platform-tools\adb.exe"){
  & "$SDK\platform-tools\adb.exe" version 2>&1 | Select-Object -First 2 | ForEach-Object { "    $_" }
}
