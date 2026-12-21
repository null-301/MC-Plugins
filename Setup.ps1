[CmdletBinding()]
param(
    [string]$PaperJar,
    [ValidateSet('chase','survival')][string]$Mode='chase',
    [string]$VoiceHost='',
    [string]$ManagerUUID='',
    [switch]$Interactive
)
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
if(Test-Path -LiteralPath 'server'){throw 'server 폴더가 이미 있습니다. 새 폴더에 압축을 풀어 설치하세요.'}
if($Interactive){
    $PaperJar=(Read-Host 'Paper 26.3 JAR 경로 (Enter = 현재 폴더의 paper.jar)').Trim().Trim('"')
    if((Read-Host '1 꼬리잡기, 2 야생 (Enter = 1)') -eq '2'){$Mode='survival'}
    $VoiceHost=(Read-Host '음성용 도메인 (예 voice.example.org, Enter = 음성 제외)').Trim()
    $ManagerUUID=(Read-Host '게임 관리자 UUID (Enter = 서버 콘솔만)').Trim()
}
if(!$PaperJar){$PaperJar='paper.jar'}
if(!(Test-Path -LiteralPath $PaperJar -PathType Leaf) -or [IO.Path]::GetExtension($PaperJar) -ne '.jar'){throw 'Paper 26.3 JAR 경로를 확인하세요.'}
if($ManagerUUID){$ManagerUUID=[guid]::ParseExact($ManagerUUID,'D').ToString()}
if($VoiceHost){
    $VoiceHost=$VoiceHost.ToLowerInvariant()
    if($VoiceHost -notmatch '^(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\.)+[a-z]{2,63}$'){throw 'https:// 없이 도메인만 입력하세요.'}
}
$hashes=Get-Content -LiteralPath dist/SHA256SUMS
foreach($file in 'TailChase.jar','RealNames.jar','FriendsVoice.jar'){
    $sha=(Get-FileHash -LiteralPath "dist/$file").Hash
    if($hashes -notcontains "$sha  $file"){throw "설치 파일 확인 실패 $file"}
}
$stage=Join-Path $PSScriptRoot ('setup-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path "$stage/profiles","$stage/plugins/TailChase" | Out-Null
function Write-Settings([string]$name,[string]$body){
    [IO.File]::WriteAllText((Join-Path $stage $name),$body,[Text.UTF8Encoding]::new($false))
}
Copy-Item -LiteralPath $PaperJar -Destination "$stage/paper.jar"
$profiles=@{
    chase="level-name=chase`nlevel-seed=`ngamemode=adventure`ndifficulty=easy`nmotd=Tail Chase | 26.3`n"
    survival="level-name=survival`nlevel-seed=`ngamemode=survival`ndifficulty=normal`nmotd=Survival | 26.3`n"
}
foreach($name in 'chase','survival'){
    Write-Settings "profiles/$name.properties" $profiles[$name]
    $jar=if($name -eq 'chase'){'TailChase.jar'}else{'RealNames.jar'}
    $folder=if($name -eq $Mode){'plugins'}else{'profiles'}
    Copy-Item -LiteralPath "dist/$jar" -Destination "$stage/$folder/$jar"
}
Write-Settings 'server.properties' ($profiles[$Mode]+"online-mode=true`nwhite-list=true`nenforce-whitelist=true`nserver-port=25565`nspawn-protection=0`nmax-players=10`npause-when-empty-seconds=-1`n")
$cfg=[IO.File]::ReadAllText((Resolve-Path resources/config.yml).Path)
Write-Settings 'plugins/TailChase/config.yml' $cfg.Replace("manager: ''","manager: '$ManagerUUID'")
if($VoiceHost){
    New-Item -ItemType Directory -Path "$stage/plugins/FriendsVoice" | Out-Null
    Copy-Item -LiteralPath dist/FriendsVoice.jar -Destination "$stage/plugins/FriendsVoice.jar"
    $cfg=[IO.File]::ReadAllText((Resolve-Path voice/resources/config.yml).Path)
    Write-Settings 'plugins/FriendsVoice/config.yml' $cfg.Replace('http://127.0.0.1:8787',"https://$VoiceHost")
    Write-Settings 'Caddyfile' "$VoiceHost {`n    reverse_proxy 127.0.0.1:8787`n}`n"
}
[IO.Directory]::Move($stage,(Join-Path $PSScriptRoot 'server'))
Write-Host "설치 완료 ($Mode). JDK 25로 Start.cmd를 실행하세요. 첫 실행 후 EULA와 화이트리스트 설정이 필요합니다."
