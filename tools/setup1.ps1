$ErrorActionPreference='Continue'
$TC = "D:\rembyTV\toolchain"
$DL = "$TC\downloads"

Write-Output "=== 解压 JDK ==="
if (Test-Path "$TC\jdk") { Remove-Item "$TC\jdk" -Recurse -Force -ErrorAction SilentlyContinue }
Expand-Archive -Path "$DL\jdk17.zip" -DestinationPath "$TC\jdk" -Force
$jdkHome = (Get-ChildItem "$TC\jdk" -Directory | Select-Object -First 1).FullName
Write-Output "JAVA_HOME = $jdkHome"
& "$jdkHome\bin\java.exe" -version 2>&1 | ForEach-Object { "    $_" }

Write-Output ""
Write-Output "=== 解压 cmdline-tools ==="
$sdk = "$TC\android-sdk"
if (Test-Path "$sdk\cmdline-tools") { Remove-Item "$sdk\cmdline-tools" -Recurse -Force -ErrorAction SilentlyContinue }
if (Test-Path "$sdk\_ct_tmp") { Remove-Item "$sdk\_ct_tmp" -Recurse -Force -ErrorAction SilentlyContinue }
New-Item -ItemType Directory -Path "$sdk\cmdline-tools" -Force | Out-Null
Expand-Archive -Path "$DL\cmdline-tools.zip" -DestinationPath "$sdk\_ct_tmp" -Force
$inner = (Get-ChildItem "$sdk\_ct_tmp" -Directory | Select-Object -First 1).FullName
Move-Item $inner "$sdk\cmdline-tools\latest" -Force
Remove-Item "$sdk\_ct_tmp" -Recurse -Force -ErrorAction SilentlyContinue
Write-Output "sdkmanager 就位: $(Test-Path "$sdk\cmdline-tools\latest\bin\sdkmanager.bat")"

Write-Output ""
Write-Output "=== 版本确认 ==="
$env:JAVA_HOME = $jdkHome
& "$sdk\cmdline-tools\latest\bin\sdkmanager.bat" --version 2>&1 | ForEach-Object { "    $_" }
