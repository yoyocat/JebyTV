$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$propsPath = Join-Path $root 'signing\keystore.properties'
if (-not (Test-Path $propsPath)) { throw "missing $propsPath" }

$config = @{}
Get-Content $propsPath | ForEach-Object {
    if ($_ -match '^\s*([^=]+)=(.*)$') { $config[$Matches[1].Trim()] = $Matches[2].Trim() }
}

$keystorePath = Join-Path $root $config['storeFile']
if (-not (Test-Path $keystorePath)) { throw "missing $keystorePath" }

if ($args.Count -ge 1) {
    $repo = $args[0]
}
else {
    $url = git -C $root remote get-url origin
    if ($url -notmatch 'github\.com[:/](?<slug>[^/]+/[^/.]+)') { throw "cannot read owner/repo from $url" }
    $repo = $Matches['slug']
}

function Set-Secret([string]$name, [string]$value) {
    gh secret set $name --repo $repo --body $value
    if ($LASTEXITCODE -ne 0) { throw "gh secret set $name failed" }
    Write-Host "  $name"
}

Write-Host "writing signing secrets to $repo"
Set-Secret 'SIGNING_KEYSTORE_BASE64' ([Convert]::ToBase64String([IO.File]::ReadAllBytes($keystorePath)))
Set-Secret 'SIGNING_STORE_PASSWORD' $config['storePassword']
Set-Secret 'SIGNING_KEY_ALIAS' $config['keyAlias']
Set-Secret 'SIGNING_KEY_PASSWORD' $config['keyPassword']
Write-Host "done"
