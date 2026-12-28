# Looks after your server from your own Windows computer, while it is on (docs in README.md, Backups):
#   watch-windows.ps1 -Install -Server <server IP> -Url https://<address>/   once: starts it every 10 minutes
#   watch-windows.ps1 -Remove                                                takes it away again
#   watch-windows.ps1                                                        one round, as Windows starts it
# Each round asks whether the server answers. Once a day it brings the new backups home (backups.sh fetch). It tells
# you with a notification when the server is down or back, and when the newest backup here is over 2 days old.
# What it knows is in watch.json, and what happened in watch.log, both in .fitplatform in your user folder.
param([switch]$Install, [switch]$Remove, [string]$Server, [string]$Url)

$ErrorActionPreference = 'Stop'
$Task = 'Streethold watch'
$Home_ = Join-Path $env:USERPROFILE '.fitplatform'
$StateFile = Join-Path $Home_ 'watch.json'
$LogFile = Join-Path $Home_ 'watch.log'
$Copies = Join-Path $Home_ 'backups'

function Write-Log([string]$text) {
    $lines = @()
    if (Test-Path $LogFile) { $lines = @(Get-Content $LogFile -Tail 300) }
    Set-Content $LogFile ($lines + ('{0:yyyy-MM-dd HH:mm} {1}' -f (Get-Date), $text)) -Encoding utf8
}

function Show-Notice([string]$title, [string]$text) {
    Write-Log "$title $text"
    try {
        [void][Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime]
        [void][Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom, ContentType = WindowsRuntime]
        $xml = New-Object Windows.Data.Xml.Dom.XmlDocument
        $t = [Security.SecurityElement]::Escape($title); $x = [Security.SecurityElement]::Escape($text)
        $xml.LoadXml("<toast scenario=`"reminder`"><visual><binding template=`"ToastGeneric`"><text>$t</text><text>$x</text></binding></visual><actions><action content=`"OK`" arguments=`"`" activationType=`"system`"/></actions></toast>")
        $app = '{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\WindowsPowerShell\v1.0\powershell.exe'
        [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($app).Show((New-Object Windows.UI.Notifications.ToastNotification $xml))
    } catch { Write-Log "The notification couldn't be shown: $($_.Exception.Message)" }
}

# $true when $address answers with a page and no error.
function Test-Answer([string]$address) {
    & "$env:SystemRoot\System32\curl.exe" -sf -m 15 -o NUL $address
    return $LASTEXITCODE -eq 0
}

# How many days old the newest backup of this kind here is.
function Get-Age([string]$kind) {
    $newest = Get-ChildItem $Copies -Filter "$kind-*.locked" -ErrorAction SilentlyContinue | Sort-Object Name | Select-Object -Last 1
    if ($null -eq $newest -or $newest.Name -notmatch '(\d{4}-\d\d-\d\dT\d{4})Z') { return 999 }
    $at = [datetime]::ParseExact($Matches[1], 'yyyy-MM-ddTHHmm', [Globalization.CultureInfo]::InvariantCulture)
    return ((Get-Date).ToUniversalTime() - $at).TotalDays
}

if ($Remove) {
    Unregister-ScheduledTask -TaskName $Task -Confirm:$false
    Write-Output 'Gone. The backups stay where they are.'
    return
}

if ($Install) {
    if ($Server -notmatch '^[A-Za-z0-9.:-]+$' -or $Url -notmatch '^https://[A-Za-z0-9.-]+/?$') { throw 'Give -Server <IP> and -Url https://<address>/' }
    @{ server = $Server; url = $Url.TrimEnd('/'); down = $false; fetched = ''; warned = '' } | ConvertTo-Json | Set-Content $StateFile -Encoding utf8
    # Without a window: conhost keeps it from flashing up every ten minutes.
    $action = New-ScheduledTaskAction -Execute "$env:SystemRoot\System32\conhost.exe" -Argument "--headless powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File `"$PSCommandPath`""
    $trigger = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(1) -RepetitionInterval (New-TimeSpan -Minutes 10)
    $settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Minutes 30)
    [void](Register-ScheduledTask -TaskName $Task -Action $action -Trigger $trigger -Settings $settings -Description 'Checks the Streethold server and brings its backups to this computer.' -Force)
    Write-Output "Every 10 minutes from now on, while this computer is on. To stop it: $PSCommandPath -Remove"
    return
}

$s = Get-Content $StateFile -Raw | ConvertFrom-Json
function Save-State { $s | ConvertTo-Json | Set-Content $StateFile -Encoding utf8 }

# Three tries over a minute, so that an update or a hiccup isn't told as an outage.
$up = $false
foreach ($wait in 0, 20, 40) {
    Start-Sleep -Seconds $wait
    if (Test-Answer "$($s.url)/actuator/health") { $up = $true; break }
}
if (-not $up) {
    # Without internet here, nothing is known about the server.
    if (-not (Test-Answer 'https://www.google.com/generate_204')) { return }
    if (-not $s.down) {
        $s.down = $true
        Save-State
        Show-Notice 'Streethold is down' "The server hasn't answered since $(Get-Date -Format 'HH:mm')."
    }
    return
}
if ($s.down) {
    $s.down = $false
    Save-State
    Show-Notice 'Streethold is back' 'The server answers again.'
}

$today = Get-Date -Format 'yyyy-MM-dd'
# The server makes the night's backup at 03:30 UTC: a new day starts here at 04:00 UTC, so that it isn't missed.
$night = (Get-Date).ToUniversalTime().AddHours(-4).ToString('yyyy-MM-dd')
if ($s.fetched -ne $night) {
    $bash = Join-Path $env:ProgramFiles 'Git\bin\bash.exe'
    $script = (Join-Path $PSScriptRoot 'backups.sh') -replace '\\', '/'
    # What a program says on its error output isn't an error by itself.
    $ErrorActionPreference = 'Continue'
    $said = & $bash -lc "'$script' fetch '$($s.server)' 2>&1" | Select-Object -Last 1
    $ok = $LASTEXITCODE -eq 0
    $ErrorActionPreference = 'Stop'
    Write-Log "Backups: $said"
    if ($ok) { $s.fetched = $night; Save-State }
}
# Whatever the reason: no connection, no new ones made, or one that doesn't open.
$age = [Math]::Max((Get-Age 'db'), (Get-Age 'files'))
if ($age -gt 2 -and $s.warned -ne $today) {
    $s.warned = $today
    Save-State
    Show-Notice 'Streethold backups stopped' 'The newest one on this computer is over 2 days old.'
}
