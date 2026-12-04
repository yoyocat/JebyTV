$ErrorActionPreference='Continue'
$TC = "D:\rembyTV\toolchain"; $DL = "$TC\downloads"

Write-Output "--- Gradle 8.9 ---"
$sw=[Diagnostics.Stopwatch]::StartNew()
$r = & curl.exe -4 -sS -L -m 900 -o "$DL\gradle-8.9-bin.zip" "https://mirrors.cloud.tencent.com/gradle/gradle-8.9-bin.zip" -w "%{http_code}|%{size_download}" 2>&1
$sw.Stop(); $p=($r -split '\|')
if($p[0] -match '^2'){ "    完成 {0:N1} MB / {1:N0}s" -f ([double]$p[1]/1MB), $sw.Elapsed.TotalSeconds } else { "    失败: $r" }

Write-Output "--- 解压 Gradle ---"
if(Test-Path "$TC\gradle"){ Remove-Item "$TC\gradle" -Recurse -Force -ErrorAction SilentlyContinue }
Expand-Archive -Path "$DL\gradle-8.9-bin.zip" -DestinationPath "$TC\gradle" -Force
$g = (Get-ChildItem "$TC\gradle" -Directory | Select-Object -First 1).FullName
"    $g"
& "$g\bin\gradle.bat" --version 2>&1 | Select-String -Pattern "Gradle|JVM" | Select-Object -First 3 | ForEach-Object { "    $_" }

Write-Output "--- 解压 scrcpy ---"
if(Test-Path "$TC\tools\scrcpy"){ Remove-Item "$TC\tools\scrcpy" -Recurse -Force -ErrorAction SilentlyContinue }
Expand-Archive -Path "$DL\scrcpy.zip" -DestinationPath "$TC\tools\_sc" -Force
$sc = (Get-ChildItem "$TC\tools\_sc" -Directory | Select-Object -First 1).FullName
Move-Item $sc "$TC\tools\scrcpy" -Force
Remove-Item "$TC\tools\_sc" -Recurse -Force -ErrorAction SilentlyContinue
"    scrcpy.exe 存在: $(Test-Path "$TC\tools\scrcpy\scrcpy.exe")"
