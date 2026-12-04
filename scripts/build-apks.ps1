$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$envScript = Join-Path $root 'toolchain\env.ps1'
if (Test-Path $envScript) {
    . $envScript
}

Push-Location $root
try {
    gradle assembleDebug --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'gradle assembleDebug failed' }

    $out = Join-Path $root 'dist'
    New-Item -ItemType Directory -Force -Path $out | Out-Null
    Get-ChildItem $out -Filter '*.apk' | Remove-Item -Force

    $apkDir = Join-Path $root 'app\build\outputs\apk\debug'
    Get-ChildItem $apkDir -Filter '*.apk' | ForEach-Object {
        $dest = Join-Path $out $_.Name
        Copy-Item $_.FullName $dest -Force
        $size = [math]::Round((Get-Item $dest).Length / 1MB, 1)
        Write-Host ("APK: {0} ({1} MB)" -f $_.Name, $size)
    }
}
finally {
    Pop-Location
}
