param(
    [string]$Sdk = "$env:LOCALAPPDATA/Android/Sdk",
    [string]$Java = $env:JAVA_HOME,
    [string]$AppList = "$PSScriptRoot/apps.txt"
)
$ErrorActionPreference = 'Stop'
if (-not $Java) { throw 'Defina JAVA_HOME para um JDK 17.' }
$env:JAVA_HOME = $Java
$env:PATH = "$Java/bin;$env:PATH"
$bt = Join-Path $Sdk 'build-tools/35.0.0'
$androidJar = Join-Path $Sdk 'platforms/android-35/android.jar'
if (-not (Test-Path -LiteralPath $androidJar)) { throw 'Instale Android SDK platform 35 e build-tools 35.0.0.' }
function Run-Native([string]$Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Falha em $Program (exit $LASTEXITCODE)" }
}
# Keep prior APKs and intermediates. No recursive delete or global tool configuration.
$build = Join-Path $PSScriptRoot ('out/build-' + [Guid]::NewGuid().ToString('N'))
foreach ($folder in @('classes','dex','gen')) { New-Item -ItemType Directory -Path "$build/$folder" -Force | Out-Null }
$packages = @(Get-Content -LiteralPath $AppList | ForEach-Object { $_.Trim() } | Where-Object { $_ -and -not $_.StartsWith('#') })
foreach ($package in $packages) { if ($package -notmatch '^[A-Za-z0-9_]+(\.[A-Za-z0-9_]+)+$') { throw 'Identificador inválido em apps.txt' } }
# Generated build input only; not an application source edit.
$generated = 'package br.com.pedroflix.home; final class Apps { static final String[] LIST = {' + (($packages | ForEach-Object { '"' + $_ + '"' }) -join ',') + '}; }'
[IO.File]::WriteAllText("$build/gen/Apps.java", $generated)
Run-Native "$bt/aapt2.exe" @('compile','--dir',"$PSScriptRoot/res",'-o',"$build/resources.zip")
Run-Native "$bt/aapt2.exe" @('link','-o',"$build/base.apk",'-I',$androidJar,'--manifest',"$PSScriptRoot/AndroidManifest.xml",'--java',"$build/gen",'--min-sdk-version','21','--target-sdk-version','34',"$build/resources.zip")
$sources = @(Get-ChildItem "$PSScriptRoot/src","$build/gen" -Recurse -Filter '*.java' | ForEach-Object FullName)
Run-Native "$Java/bin/javac.exe" (@('-encoding','UTF-8','-source','8','-target','8','-bootclasspath',"$androidJar;$bt/core-lambda-stubs.jar",'-d',"$build/classes") + $sources)
# One jar instead of one argument per .class: d8.bat runs through cmd.exe, whose 8 KB command
# line limit 2.0 was already close to (more inner classes => "cannot open file" from cmd).
Run-Native "$Java/bin/jar.exe" @('cf',"$build/classes.jar",'-C',"$build/classes",'.')
Run-Native "$bt/d8.bat" @('--min-api','21','--release','--lib',$androidJar,'--output',"$build/dex","$build/classes.jar")
Copy-Item -LiteralPath "$build/base.apk" -Destination "$build/unsigned.apk"
Run-Native "$Java/bin/jar.exe" @('uf',"$build/unsigned.apk",'-C',"$build/dex",'classes.dex')
Run-Native "$bt/zipalign.exe" @('-f','4',"$build/unsigned.apk","$build/aligned.apk")
$key = if ($env:KEYSTORE) { $env:KEYSTORE } else { "$PSScriptRoot/key.jks" }
if (-not (Test-Path -LiteralPath $key)) { throw 'Chave de assinatura ausente; não crie outra para atualizar uma instalação existente.' }
if (-not $env:KEYSTORE_PASS) { $env:KEYSTORE_PASS = 'tvhome123' }
Run-Native "$bt/apksigner.bat" @('sign','--ks',$key,'--ks-pass','env:KEYSTORE_PASS','--out',"$build/pedrotv-home.apk","$build/aligned.apk")
Run-Native "$bt/apksigner.bat" @('verify',"$build/pedrotv-home.apk")
Copy-Item -LiteralPath "$build/pedrotv-home.apk" -Destination "$PSScriptRoot/out/pedrotv-home.apk" -Force
Write-Host "APK assinado: $PSScriptRoot/out/pedrotv-home.apk"
