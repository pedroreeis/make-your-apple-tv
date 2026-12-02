param(
    [Parameter(Mandatory = $true)]
    [string]$Device,
    [string]$Adb = "adb",
    [string]$Apk = "$PSScriptRoot\out\pedrotv-home.apk",
    [string]$Apps = "",
    # Grants the Top Shelf content permission now (otherwise the TV asks once, on first use).
    [switch]$GrantContent
)

$ErrorActionPreference = "Stop"
$service = "br.com.pedroflix.home/br.com.pedroflix.home.PedroKeyService"

if ($Device.Contains(":")) {
    & $Adb connect $Device | Out-Host
}

$state = ((& $Adb -s $Device get-state) | Out-String).Trim()
if ($LASTEXITCODE -ne 0 -or $state -ne "device") {
    throw "TV indisponível ou não autorizada no ADB: $Device"
}
if (-not (Test-Path -LiteralPath $Apk)) {
    throw "APK não encontrado: $Apk"
}

$servicesBefore = ((& $Adb -s $Device shell settings get secure enabled_accessibility_services) |
    Out-String).Trim()
$preservePedroKeyService = ($servicesBefore -split ":") -contains $service

& $Adb -s $Device install -r $Apk | Out-Host
if ($LASTEXITCODE -ne 0) {
    throw "Falha ao instalar o PedroTv."
}

if ($preservePedroKeyService) {
    & $Adb -s $Device shell settings put secure enabled_accessibility_services $servicesBefore
    & $Adb -s $Device shell settings put secure accessibility_enabled 1
    Write-Host "PedroKeyService preservado conforme a preferência anterior do usuário."
}

if ($GrantContent) {
    & $Adb -s $Device shell pm grant br.com.pedroflix.home com.android.providers.tv.permission.READ_EPG_DATA | Out-Host
    if ($LASTEXITCODE -eq 0) { Write-Host "Conteúdo dos apps no topo: acesso concedido." }
    else { Write-Warning "Esta TV não aceitou a permissão de conteúdo; a PedroTv perguntará na primeira vez." }
}

$activity = "br.com.pedroflix.home/.MainActivity"
if ([string]::IsNullOrWhiteSpace($Apps)) {
    & $Adb -s $Device shell am start -n $activity | Out-Host
} else {
    & $Adb -s $Device shell am start -n $activity --es apps $Apps | Out-Host
}

Write-Host "PedroTv instalado sem alterar o HOME atual."
