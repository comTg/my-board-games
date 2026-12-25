# Installs or updates the update server on Windows: a task that starts with the machine, and firewall rules
# that only let the local subnet and Tailscale in. Safe to run again. deploy.sh uploads and runs it.
param(
  [Parameter(Mandatory)] [string] $NodePath,
  [Parameter(Mandatory)] [string] $LanInterfaceAlias,
  [string] $TaskName = 'QijianUpdates'
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$dir = $PSScriptRoot
$port = (Get-Content (Join-Path $dir 'config.json') -Raw | ConvertFrom-Json).port
if (-not (Test-Path $NodePath)) { throw "Node.js not found at $NodePath" }
if (-not (Get-NetAdapter -Name $LanInterfaceAlias -ErrorAction SilentlyContinue)) { throw "No network adapter named $LanInterfaceAlias" }

if (Get-ScheduledTask -TaskName $TaskName -ErrorAction SilentlyContinue) { Stop-ScheduledTask -TaskName $TaskName; Start-Sleep 2 }
if (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) { throw "Port $port is taken by another program" }

# The service account may only write to its own copy of the published files.
$data = New-Item -ItemType Directory -Force (Join-Path $dir 'data')
icacls $data.FullName /grant '*S-1-5-19:(OI)(CI)M' | Out-Null

$action = New-ScheduledTaskAction -Execute $NodePath -Argument 'mirror.mjs' -WorkingDirectory $dir
$principal = New-ScheduledTaskPrincipal -UserId 'NT AUTHORITY\LOCAL SERVICE' -LogonType ServiceAccount
$settings = New-ScheduledTaskSettingsSet -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 99 -RestartInterval (New-TimeSpan -Minutes 1) `
  -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -StartWhenAvailable
Register-ScheduledTask -TaskName $TaskName -Action $action -Trigger (New-ScheduledTaskTrigger -AtStartup) `
  -Principal $principal -Settings $settings -Force | Out-Null

$rules = @{
  "$TaskName-LAN"       = @{ Protocol = 'TCP'; LocalPort = $port; RemoteAddress = 'LocalSubnet'; InterfaceAlias = $LanInterfaceAlias }
  "$TaskName-Tailscale" = @{ Protocol = 'TCP'; LocalPort = $port; RemoteAddress = '100.64.0.0/10' }
  # Where phones ask for the address of this server; the port is fixed in the app.
  "$TaskName-Finder"    = @{ Protocol = 'UDP'; LocalPort = 8840; RemoteAddress = 'LocalSubnet'; InterfaceAlias = $LanInterfaceAlias }
}
foreach ($name in $rules.Keys) {
  Remove-NetFirewallRule -Name $name -ErrorAction SilentlyContinue
  $limits = $rules[$name]
  New-NetFirewallRule -Name $name -DisplayName $name -Direction Inbound -Action Allow @limits | Out-Null
}

Start-ScheduledTask -TaskName $TaskName
for ($i = 0; $i -lt 20; $i++) {
  Start-Sleep 1
  try { $health = Invoke-RestMethod "http://127.0.0.1:$port/api/health"; if ($health.lastSync -or $health.error) { break } } catch { $health = $null }
}
if (-not $health) { throw "The update server does not answer on port $port" }
"$TaskName is $((Get-ScheduledTask -TaskName $TaskName).State) on port $port"
$health | ConvertTo-Json -Compress
