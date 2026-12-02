<#
.SYNOPSIS
  PedroTv optimiser: audits and slims an Android / Google TV over ADB, reversibly.

.DESCRIPTION
  Read-only by default (-Audit). Every change is journaled BEFORE it is made, and
  -Restore <journal> puts back exactly what was there. Nothing is uninstalled and no data
  is wiped: packages are disabled for user 0 (pm disable-user), which survives reboots and
  is undone with pm enable.

    Audit (default)  RAM snapshot, top RAM consumers, catalogue packages present, current HOME,
                     tuning values and the Remote Studio bridge. Saves a JSON report.
    -Apply -Tier     seguro | recomendado | avancado (cumulative). Asks per package unless
                     -Confirm:$false. Packages marked "home" are only touched when PedroTv is
                     already the resolved HOME, so the TV can never be left without a home screen.
    -Tune            Snappier animations (0.5x), freezer for cached apps (Android 11+).
    -PrivateDns      adguard | off | <hostname>: system-wide ad/tracker blocking via DNS-over-TLS.
    -Compile         Runs the background dexopt job now (faster app starts; takes minutes).
    -Restore <file>  Reverts a journal written by -Apply/-Tune/-PrivateDns.

.EXAMPLE
  .\tools\optimize-tv.ps1 -Device 192.168.0.20:5555
  .\tools\optimize-tv.ps1 -Device 192.168.0.20:5555 -Apply -Tier recomendado -Tune -PrivateDns adguard
  .\tools\optimize-tv.ps1 -Device 192.168.0.20:5555 -Restore .\qa\optimize-journal\20261118-210000.json
#>
[CmdletBinding(SupportsShouldProcess = $true, ConfirmImpact = 'High')]
param(
    [Parameter(Mandatory = $true)][string]$Device,
    [string]$Adb = 'adb',
    [switch]$Apply,
    [ValidateSet('seguro', 'recomendado', 'avancado')][string]$Tier = 'seguro',
    [switch]$Tune,
    [string]$PrivateDns,
    [switch]$Compile,
    [string]$Restore
)
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot
$Pedro = 'br.com.pedroflix.home'
# Never touched, whatever the catalogue or a typo says: store, Play services, system UI and settings,
# keyboard, Bluetooth/remote pairing, TV inputs, Philips core, updates, WebView, Assistant, PedroTv.
$Never = @('android', 'com.android.vending', 'com.google.android.gms', 'com.google.android.gsf', 'com.android.systemui',
    'com.android.settings', 'com.android.tv.settings', 'com.google.android.inputmethod.latin', 'com.android.bluetooth',
    'com.mediatek.autopair', 'com.android.tv', 'com.mediatek.tvinput', 'com.mediatek.tv.service', 'com.mediatek.wwtv.tvcenter',
    'com.google.android.webview', 'com.android.tv.ota', 'com.easy.oad', 'com.google.android.katniss',
    'com.google.android.tv.remote.service', 'com.android.packageinstaller', 'com.google.android.packageinstaller',
    'com.google.android.permissioncontroller', 'com.android.shell', 'com.dolby.android.audio.service', $Pedro)
$NeverPrefix = @('org.droidtv.', 'com.android.providers.', 'com.mediatek.')

function Invoke-Adb([string[]]$Arguments, [switch]$AllowFail) {
    $previous = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $output = & $Adb -s $Device @Arguments 2>&1 | ForEach-Object { "$_" }
    $code = $LASTEXITCODE; $ErrorActionPreference = $previous
    if ($code -ne 0 -and -not $AllowFail) { throw "adb $($Arguments -join ' ') falhou: $($output -join ' ')" }
    return (($output -join "`n").Trim())
}
function Test-Protected([string]$Package) {
    if ($Never -contains $Package) { return $true }
    foreach ($prefix in $NeverPrefix) { if ($Package.StartsWith($prefix)) { return $true } }
    return $false
}
function Get-Setting([string]$Namespace, [string]$Key) { return (Invoke-Adb @('shell', 'settings', 'get', $Namespace, $Key) -AllowFail) }
function Get-Packages([switch]$Disabled) {
    $arguments = @('shell', 'pm', 'list', 'packages', '--user', '0'); if ($Disabled) { $arguments += '-d' }
    return @((Invoke-Adb $arguments) -split "`r?`n" | Where-Object { $_ -like 'package:*' } | ForEach-Object { $_.Substring(8).Trim() })
}
function Get-Home { return ((Invoke-Adb @('shell', 'cmd', 'package', 'resolve-activity', '--brief', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.HOME') -AllowFail) -split "`r?`n" | Select-Object -Last 1).Trim() }
function Get-Memory {
    $info = Invoke-Adb @('shell', 'cat', '/proc/meminfo')
    $total = [regex]::Match($info, 'MemTotal:\s+(\d+)').Groups[1].Value
    $available = [regex]::Match($info, 'MemAvailable:\s+(\d+)').Groups[1].Value
    return [pscustomobject]@{ TotalMB = [math]::Round([double]$total / 1024); AvailableMB = [math]::Round([double]$available / 1024) }
}
function Get-TopProcesses([int]$Count = 15, [int]$Attempt = 1) {
    $dump = Invoke-Adb @('shell', 'dumpsys', 'meminfo') -AllowFail
    $section = $false; $rows = @()
    foreach ($line in ($dump -split "`r?`n")) {
        if ($line -match 'Total PSS by process') { $section = $true; continue }
        if ($section -and $line.Trim() -eq '') { if ($rows.Count -gt 0) { break } else { continue } }
        if ($section -and $line -match '^\s*([\d,]+)K:\s+(\S+)\s+\(pid\s+(\d+)') {
            $rows += [pscustomobject]@{ MB = [math]::Round([double]($Matches[1] -replace ',', '') / 1024, 1); Process = $Matches[2]; Pid = $Matches[3] }
        }
    }
    # dumpsys can come back empty on a busy TV (service timeout): try once more before giving up.
    if ($rows.Count -eq 0 -and $Attempt -lt 2) { Start-Sleep -Seconds 3; return Get-TopProcesses $Count 2 }
    return @($rows | Select-Object -First $Count)
}
function Read-Catalog { return @(Import-Csv -LiteralPath (Join-Path $PSScriptRoot 'debloat-catalog.csv') -Delimiter ';') }
function Get-TierRank([string]$Name) { switch ($Name) { 'seguro' { 1 } 'recomendado' { 2 } 'avancado' { 3 } default { 99 } } }
function New-Journal {
    $folder = Join-Path $root 'qa/optimize-journal'; New-Item -ItemType Directory -Path $folder -Force | Out-Null
    $path = Join-Path $folder ((Get-Date -Format 'yyyyMMdd-HHmmss') + '.json')
    return [pscustomobject]@{ Path = $path; Data = [ordered]@{ format = 'pedrotv.optimize.v1'; serial = $script:Serial; created = (Get-Date).ToString('o'); packages = @(); settings = @() } }
}
function Save-Journal($Journal) { $Journal.Data | ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $Journal.Path -Encoding UTF8 }
function Set-TvSetting($Journal, [string]$Namespace, [string]$Key, [string]$Value) {
    $before = Get-Setting $Namespace $Key
    if ($before -eq $Value) { Write-Host "  = $Namespace/$Key já é $Value"; return }
    if (-not $PSCmdlet.ShouldProcess("$Namespace/$Key", "Alterar de '$before' para '$Value'")) { return }
    $Journal.Data.settings += [ordered]@{ namespace = $Namespace; key = $Key; before = $before }
    Save-Journal $Journal  # journal first, then change
    Invoke-Adb @('shell', 'settings', 'put', $Namespace, $Key, $Value) | Out-Null
    $after = Get-Setting $Namespace $Key
    if ($after -ne $Value) { Write-Warning "$Namespace/$Key não aceitou o valor (lido: '$after')." } else { Write-Host "  ✓ $Namespace/$Key = $Value (antes: $before)" }
}

# ------------------------------------------------------------------------------------------------
if ($Device.Contains(':')) { & $Adb connect $Device | Out-Host }
if ((Invoke-Adb @('get-state') -AllowFail) -ne 'device') { throw "TV indisponível ou não autorizada no ADB: $Device" }
$script:Serial = Invoke-Adb @('shell', 'getprop', 'ro.serialno') -AllowFail
if (-not $script:Serial) { $script:Serial = $Device }
$sdk = [int](Invoke-Adb @('shell', 'getprop', 'ro.build.version.sdk'))

if ($Restore) {
    $record = Get-Content -LiteralPath $Restore -Raw | ConvertFrom-Json
    if ($record.format -ne 'pedrotv.optimize.v1') { throw 'Arquivo não é um registro do optimize-tv.ps1.' }
    if ($record.serial -ne $script:Serial) { throw "Registro pertence a outra TV ($($record.serial))." }
    foreach ($item in @($record.packages)) {
        if (-not $item.wasEnabled) { continue }
        if ($PSCmdlet.ShouldProcess($item.package, 'Reativar')) {
            Invoke-Adb @('shell', 'pm', 'enable', '--user', '0', $item.package) -AllowFail | Out-Host
        }
    }
    foreach ($item in @($record.settings)) {
        if ($PSCmdlet.ShouldProcess("$($item.namespace)/$($item.key)", "Restaurar '$($item.before)'")) {
            if ($item.before -eq 'null' -or -not $item.before) { Invoke-Adb @('shell', 'settings', 'delete', $item.namespace, $item.key) -AllowFail | Out-Null }
            else { Invoke-Adb @('shell', 'settings', 'put', $item.namespace, $item.key, $item.before) | Out-Null }
        }
    }
    Write-Host 'Restaurado. Reinicie a TV se alterou o freezer de apps em cache.'
    return
}

# ----------------------------------------------------------------------------------- audit
$model = Invoke-Adb @('shell', 'getprop', 'ro.product.model') -AllowFail
$memory = Get-Memory
$installed = Get-Packages; $disabled = Get-Packages -Disabled
$homeActivity = Get-Home
$catalog = Read-Catalog
Write-Host ''
Write-Host "== $model · Android SDK $sdk · série $($script:Serial)"
Write-Host ("== RAM: {0} MB disponíveis de {1} MB" -f $memory.AvailableMB, $memory.TotalMB)
Write-Host "== HOME atual: $homeActivity"
Write-Host ''
Write-Host '-- Maiores consumidores de RAM agora (PSS):'
$top = Get-TopProcesses
foreach ($row in $top) {
    $flag = ''
    $hit = $catalog | Where-Object { $row.Process -eq $_.package -or $row.Process.StartsWith($_.package + ':') } | Select-Object -First 1
    if ($hit) { $flag = "  ← catálogo [$($hit.tier)] $($hit.title)" }
    Write-Host ("  {0,7:N1} MB  {1}{2}" -f $row.MB, $row.Process, $flag)
}
Write-Host ''
Write-Host '-- Catálogo nesta TV:'
$present = @()
foreach ($item in $catalog) {
    if ($installed -notcontains $item.package) { continue }
    $state = if ($disabled -contains $item.package) { 'desativado' } else { 'ATIVO' }
    $present += [pscustomobject]@{ Package = $item.package; Tier = $item.tier; State = $state; Title = $item.title }
    Write-Host ("  [{0,-11}] {1,-10} {2} — {3}" -f $item.tier, $state, $item.package, $item.title)
}
Write-Host ''
Write-Host '-- Ajustes:'
$tuning = [ordered]@{}
foreach ($key in @('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale', 'cached_apps_freezer', 'private_dns_mode', 'private_dns_specifier')) {
    $tuning[$key] = Get-Setting 'global' $key; Write-Host ("  {0,-28} {1}" -f $key, $tuning[$key])
}
$bridge = Get-Setting 'secure' 'enabled_accessibility_services'
Write-Host ("  ponte de botões PedroTv      {0}" -f $(if ($bridge -like "*$Pedro*PedroKeyService*") { 'ativa' } else { 'inativa' }))
$reportFolder = Join-Path $root 'qa/reports'; New-Item -ItemType Directory -Path $reportFolder -Force | Out-Null
$report = Join-Path $reportFolder ('audit-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.json')
[ordered]@{ model = $model; sdk = $sdk; memory = $memory; home = $homeActivity; top = $top; catalog = $present; tuning = $tuning } |
    ConvertTo-Json -Depth 5 | Set-Content -LiteralPath $report -Encoding UTF8
Write-Host "Relatório: $report"

if (-not ($Apply -or $Tune -or $PrivateDns -or $Compile)) { Write-Host 'Somente leitura. Use -Apply -Tier, -Tune, -PrivateDns ou -Compile para otimizar.'; return }

# ----------------------------------------------------------------------------------- changes
$journal = New-Journal
Write-Host "Registro de reversão: $($journal.Path)"
$pedroIsHome = $homeActivity -like "$Pedro/*"

if ($Apply) {
    $rank = Get-TierRank $Tier
    foreach ($item in $catalog) {
        if ((Get-TierRank $item.tier) -gt $rank) { continue }
        if ($installed -notcontains $item.package -or $disabled -contains $item.package) { continue }
        if (Test-Protected $item.package) { Write-Warning "Protegido, ignorado: $($item.package)"; continue }
        if ($item.requires -eq 'home' -and -not $pedroIsHome) {
            Write-Warning "$($item.title): defina a PedroTv como HOME antes (Central → Tela inicial padrão). Ignorado."; continue
        }
        if (-not $PSCmdlet.ShouldProcess("$($item.package) ($($item.title))", "Desativar para o usuário 0 — $($item.why)")) { continue }
        $journal.Data.packages += [ordered]@{ package = $item.package; wasEnabled = $true; tier = $item.tier }
        Save-Journal $journal  # journal first, then change
        $result = Invoke-Adb @('shell', 'pm', 'disable-user', '--user', '0', $item.package) -AllowFail
        if ($result -match 'new state: disabled') { Write-Host "  ✓ $($item.title)" } else { Write-Warning "$($item.package): $result" }
    }
}
if ($Tune) {
    foreach ($key in @('window_animation_scale', 'transition_animation_scale', 'animator_duration_scale')) { Set-TvSetting $journal 'global' $key '0.5' }
    if ($sdk -ge 30) { Set-TvSetting $journal 'global' 'cached_apps_freezer' 'enabled' }
}
if ($PrivateDns) {
    if ($sdk -lt 28) { Write-Warning 'DNS privado exige Android 9+.' }
    elseif ($PrivateDns -eq 'off') { Set-TvSetting $journal 'global' 'private_dns_mode' 'opportunistic' }
    else {
        $hostName = if ($PrivateDns -eq 'adguard') { 'dns.adguard-dns.com' } else { $PrivateDns }
        if ($hostName -notmatch '^[A-Za-z0-9.-]+\.[A-Za-z]{2,}$') { throw "Hostname de DNS inválido: $hostName" }
        Set-TvSetting $journal 'global' 'private_dns_specifier' $hostName
        Set-TvSetting $journal 'global' 'private_dns_mode' 'hostname'
        Write-Host '  Teste um vídeo na Netflix/YouTube. Se algo falhar: -Restore com este registro.'
    }
}
if ($Compile -and $PSCmdlet.ShouldProcess('apps instalados', 'Compilar agora (bg-dexopt-job), pode levar minutos')) {
    Invoke-Adb @('shell', 'cmd', 'package', 'bg-dexopt-job') -AllowFail | Out-Host
}
Save-Journal $journal
$after = Get-Memory
Write-Host ("RAM disponível agora: {0} MB (antes: {1} MB). Reinicie a TV e rode a auditoria de novo para comparar em repouso." -f $after.AvailableMB, $memory.AvailableMB)
Write-Host "Para desfazer tudo: .\tools\optimize-tv.ps1 -Device $Device -Restore '$($journal.Path)'"
