param([Parameter(Mandatory=$true)][ValidateSet('chase','survival')][string]$Mode)
$ErrorActionPreference='Stop'
Push-Location (Join-Path $PSScriptRoot 'server')
try {
$props=Join-Path $PWD.Path 'server.properties'
$raw=[IO.File]::ReadAllText($props,[Text.Encoding]::UTF8)
$current=[regex]::Match($raw,'(?m)^level-name=([^\r\n]+)').Groups[1].Value
if($current -notin @('chase','survival')) {throw 'Unknown world. Check server.properties.'}
foreach($level in 'chase','survival') {
    $lock=Join-Path $PWD.Path "$level/session.lock"
    if(Test-Path -LiteralPath $lock){
        try {
            $handle=[IO.File]::Open($lock,'Open','Read','ReadWrite')
            try { $null=$handle.ReadByte() } finally { $handle.Dispose() }
        } catch { throw 'Server is running. Enter stop in its console and wait for shutdown.' }
    }
}
$plugins=@{chase='TailChase.jar';survival='RealNames.jar'}
$active=Join-Path $PWD.Path ('plugins/'+$plugins[$current])
$inactiveMode=if($current -eq 'chase'){'survival'}else{'chase'}
$parked=Join-Path $PWD.Path ('profiles/'+$plugins[$inactiveMode])
$stash=Join-Path $PWD.Path ('profiles/'+$plugins[$current])
$install=Join-Path $PWD.Path ('plugins/'+$plugins[$inactiveMode])
if(!(Test-Path -LiteralPath $active) -or (Test-Path -LiteralPath $install)) {throw 'Active plugin does not match world.'}
if($current -eq $Mode){Write-Host "Selected: $Mode";return}
if(!(Test-Path -LiteralPath $parked) -or (Test-Path -LiteralPath $stash)){throw 'Check server/profiles before switching.'}
$keys='level-name','level-seed','gamemode','difficulty','motd'
$old=@()
foreach($key in $keys){
    $pattern='(?m)^'+$key+'=[^\r\n]*'
    $entry=[regex]::Match($raw,$pattern)
    if(!$entry.Success){throw "Missing setting $key"}
    $old+=$entry.Value
    $line=Get-Content -Encoding UTF8 -LiteralPath "profiles/$Mode.properties" | Where-Object { $_.StartsWith($key+'=') }
    if(!$line -or $line -is [array]){throw "Invalid setting $key"}
    $raw=[regex]::Replace($raw,$pattern,$line.Replace('$','$$'))
}
if($raw -notmatch "(?m)^level-name=$Mode\r?$"){throw 'Incorrect profile'}
$utf8=New-Object Text.UTF8Encoding($false)
[IO.File]::WriteAllLines((Join-Path $PWD.Path "profiles/$current.properties"),[string[]]$old,$utf8)
$tmp=Join-Path $PWD.Path 'server.properties.next'
[IO.File]::WriteAllText($tmp,$raw,$utf8)
[IO.File]::Move($active,$stash)
try {
    [IO.File]::Move($parked,$install)
    try { [IO.File]::Replace($tmp,$props,(Join-Path $PWD.Path 'profiles/previous.properties')) }
    catch { [IO.File]::Move($install,$parked); throw }
} catch { [IO.File]::Move($stash,$active); throw }
Write-Host "Selected: $Mode"
} finally { Pop-Location }
