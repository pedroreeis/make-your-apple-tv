param([string]$Sdk="$env:LOCALAPPDATA/Android/Sdk",[string]$Java=$env:JAVA_HOME)
$ErrorActionPreference='Stop'
$root=Split-Path $PSScriptRoot
$env:JAVA_HOME=$Java
$env:PATH="$Java/bin;$env:PATH"
$bt="$Sdk/build-tools/35.0.0"
$jar="$Sdk/platforms/android-35/android.jar"
$appBuild=Get-ChildItem "$root/out" -Directory -Filter 'build-*' | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if(-not $appBuild){throw 'Execute build.ps1 primeiro.'}
$build="$root/qa/instrumentation"
New-Item -ItemType Directory -Force "$build/classes","$build/dex" | Out-Null
function Run([string]$File,[string[]]$Arguments){ & $File @Arguments; if($LASTEXITCODE -ne 0){throw "Falha: $File"} }
$sources=@(Get-ChildItem "$PSScriptRoot/android" -Filter '*.java' | ForEach-Object FullName)
Run "$Java/bin/javac.exe" (@('-encoding','UTF-8','-source','8','-target','8','-classpath',"$jar;$($appBuild.FullName)/classes",'-d',"$build/classes")+$sources)
$classes=@(Get-ChildItem "$build/classes" -Recurse -Filter '*.class' | ForEach-Object FullName)
Run "$bt/d8.bat" (@('--min-api','21','--lib',$jar,'--classpath',"$($appBuild.FullName)/classes",'--output',"$build/dex")+$classes)
Run "$bt/aapt2.exe" @('link','-o',"$build/base.apk",'-I',$jar,'--manifest',"$PSScriptRoot/android/AndroidManifest.xml")
Run "$Java/bin/jar.exe" @('uf',"$build/base.apk",'-C',"$build/dex",'classes.dex')
Run "$bt/zipalign.exe" @('-f','4',"$build/base.apk","$build/aligned.apk")
if(-not $env:KEYSTORE_PASS){$env:KEYSTORE_PASS='tvhome123'}
$key=if($env:KEYSTORE){$env:KEYSTORE}else{"$root/key.jks"}
Run "$bt/apksigner.bat" @('sign','--ks',$key,'--ks-pass','env:KEYSTORE_PASS','--out',"$build/tests.apk","$build/aligned.apk")
Write-Host "Tests: $build/tests.apk"
