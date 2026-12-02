param(
    [Parameter(Mandatory = $true)]
    [string]$Device,
    [string]$Adb = "adb"
)

$ErrorActionPreference = "Stop"

if ($Device.Contains(":")) {
    & $Adb connect $Device | Out-Host
}

$packages = @(
    "com.google.android.apps.tv.dreamx",
    "com.google.android.play.games",
    "com.google.android.youtube.tvmusic",
    "com.nathnetwork.xciptv"
)

foreach ($packageName in $packages) {
    & $Adb -s $Device shell pm enable --user 0 $packageName | Out-Host
    if ($LASTEXITCODE -ne 0) {
        throw "Falha ao restaurar $packageName"
    }
}

Write-Host "Modo ambiente, Play Games, YouTube Music e XCIPTV restaurados para o usuário 0."
