<#
.SYNOPSIS
  개발용 서버(API, 배치, 프런트)를 한 번에 띄우고, Ctrl+C 한 번에 모두 끈다.

.DESCRIPTION
  저장소 루트의 dev-up.cmd로 실행한다(PowerShell 실행 정책과 상관없이 돈다).
    .\dev-up.cmd            PC에서 보기. http://localhost:3000, 프런트는 개발 서버(pnpm dev)
    .\dev-up.cmd -Tunnel    휴대폰에서 보기. Cloudflare 임시 터널 주소를 열고 프런트는 빌드해서 띄운다
    .\dev-up.cmd -Stop      지난 실행에서 남은 서버를 끈다(창을 그냥 닫았을 때)
  그 밖의 옵션
    -Prod        프런트를 빌드해서 띄운다(-Tunnel이면 저절로 켜진다)
    -NoBatch     배치 서버를 띄우지 않는다
    -SkipBuild   백엔드 jar와 프런트 빌드를 다시 만들지 않는다(없으면 만든다)
    -FrontendDir 프런트 저장소 경로. 기본은 이 저장소 옆의 kbo-exchange-frontend

  - 서버마다 로그를 .run/logs/{api,batch,front,tunnel}.log에 쓴다. 실행할 때마다 새로 쓴다.
  - 환경 변수가 이 터미널에 없으면 사용자·시스템 변수에서 읽어 온다(VS Code를 다시 켜지 않아도 된다). 값은 화면에 쓰지 않는다.
  - 서버는 숨긴 콘솔에서 돌고, 끌 때는 프로세스 트리를 통째로 끈다. 띄운 프로세스 번호는 .run/dev-pids.json에 남겨
    창을 그냥 닫았어도 다음 실행이나 -Stop이 정리한다.
#>
[CmdletBinding()]
param(
    [switch]$Tunnel,
    [switch]$Prod,
    [switch]$NoBatch,
    [switch]$SkipBuild,
    [switch]$Stop,
    [string]$FrontendDir
)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

$Root = Split-Path -Parent $PSScriptRoot
if (-not $FrontendDir) { $FrontendDir = Join-Path (Split-Path -Parent $Root) 'kbo-exchange-frontend' }
$RunDir = Join-Path $Root '.run'
$LogDir = Join-Path $RunDir 'logs'
$PidFile = Join-Path $RunDir 'dev-pids.json'
$Services = New-Object System.Collections.Generic.List[object]

function Write-Step([string]$Text) { Write-Host "> $Text" -ForegroundColor Cyan }
function Write-Ok([string]$Text) { Write-Host "  $Text" -ForegroundColor Green }
function Write-Note([string]$Text) { Write-Host "  $Text" -ForegroundColor Yellow }

# 스크립트가 알고 멈추는 오류. 메시지만 보여 준다(그 밖의 오류는 위치까지 보여 준다).
function Fail([string]$Message) { throw (New-Object System.ApplicationException $Message) }

# 이 터미널에 없는 환경 변수를 사용자 → 시스템 변수 순서로 읽어 온다. 값은 출력하지 않는다.
function Import-UserEnv([string]$Name) {
    if ([Environment]::GetEnvironmentVariable($Name, 'Process')) { return $true }
    foreach ($scope in 'User', 'Machine') {
        $value = [Environment]::GetEnvironmentVariable($Name, $scope)
        if ($value) {
            [Environment]::SetEnvironmentVariable($Name, $value, 'Process')
            return $true
        }
    }
    return $false
}

function Get-PortOwner([int]$Port) {
    $connection = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $connection) { return $null }
    $process = Get-Process -Id $connection.OwningProcess -ErrorAction SilentlyContinue
    return "$($process.ProcessName) (PID $($connection.OwningProcess))"
}

function Find-Java {
    $candidates = @()
    if ($env:JAVA_HOME) { $candidates += (Join-Path $env:JAVA_HOME 'bin\java.exe') }
    $command = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($command) { $candidates += $command.Source }
    foreach ($java in $candidates) {
        if (-not (Test-Path -LiteralPath $java)) { continue }
        # java -version은 표준 오류로 쓴다. Windows PowerShell은 Stop일 때 이를 오류로 보므로 여기서만 Continue로 둔다.
        $ErrorActionPreference = 'Continue'
        $version = (& $java -version 2>&1 | ForEach-Object { "$_" }) -join ' '
        $ErrorActionPreference = 'Stop'
        if ($version -match 'version "(\d+)' -and [int]$Matches[1] -ge 25) { return $java }
    }
    Fail 'JDK 25를 찾지 못했어요. JAVA_HOME이나 PATH에 JDK 25를 두세요.'
}

function Find-Cloudflared {
    $command = Get-Command cloudflared.exe -ErrorAction SilentlyContinue
    if ($command) { return $command.Source }
    foreach ($dir in ${env:ProgramFiles(x86)}, $env:ProgramFiles) {
        if (-not $dir) { continue }
        $path = Join-Path $dir 'cloudflared\cloudflared.exe'
        if (Test-Path -LiteralPath $path) { return $path }
    }
    Fail 'cloudflared가 없어요. winget install Cloudflare.cloudflared 로 설치하세요.'
}

function Find-BootJar([string]$Module) {
    Get-ChildItem -Path (Join-Path $Root "$Module\build\libs") -Filter '*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike '*-plain.jar' } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}

# 서버가 쓰고 있는 로그 파일을 읽는다(쓰기 중인 파일이라 공유 모드로 연다).
function Read-LogText([string]$Path) {
    if (-not (Test-Path -LiteralPath $Path)) { return '' }
    $stream = [System.IO.File]::Open($Path, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite)
    try { return (New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)).ReadToEnd() }
    finally { $stream.Dispose() }
}

function Show-LogTail($Service, [int]$Lines = 30) {
    Write-Host "  --- $($Service.Label) 로그 끝 ${Lines}줄: $($Service.Log)" -ForegroundColor DarkGray
    (Read-LogText $Service.Log) -split "`r?`n" | Select-Object -Last $Lines | ForEach-Object { Write-Host "  $_" }
}

function Save-Pids {
    New-Item -ItemType Directory -Force -Path $RunDir | Out-Null
    $items = @($Services | ForEach-Object { @{ name = $_.Label; pid = $_.Process.Id; start = [string]$_.Process.StartTime.Ticks } })
    ConvertTo-Json -InputObject $items | Set-Content -LiteralPath $PidFile -Encoding UTF8
}

function Stop-Tree([int]$ProcessId) {
    $ErrorActionPreference = 'Continue'
    & taskkill.exe /T /F /PID $ProcessId 2>&1 | Out-Null
}

# 지난 실행의 프로세스를 끈다. 번호가 다른 프로그램에 다시 쓰였을 수 있어 시작 시각까지 같을 때만 끈다.
function Stop-Leftovers {
    if (-not (Test-Path -LiteralPath $PidFile)) { return 0 }
    $count = 0
    $items = Get-Content -LiteralPath $PidFile -Raw -Encoding UTF8 | ConvertFrom-Json
    foreach ($item in $items) {
        $process = Get-Process -Id $item.pid -ErrorAction SilentlyContinue
        if ($process -and [string]$process.StartTime.Ticks -eq [string]$item.start) {
            Stop-Tree $item.pid
            Write-Note "지난 실행에서 남은 서버를 껐어요: $($item.name) (PID $($item.pid))"
            $count++
        }
    }
    Remove-Item -LiteralPath $PidFile -Force
    return $count
}

# cmd가 출력을 로그 파일로 넘긴다. 숨긴 새 콘솔에서 띄우므로 이 창의 Ctrl+C가 서버로 가지 않는다.
function Start-DevServer([string]$Name, [string]$Label, [string]$Dir, [string]$CommandLine) {
    $log = Join-Path $LogDir "$Name.log"
    $info = New-Object System.Diagnostics.ProcessStartInfo
    $info.FileName = $env:ComSpec
    $info.Arguments = "/d /s /c `"$CommandLine > `"$log`" 2>&1`""
    $info.WorkingDirectory = $Dir
    $info.UseShellExecute = $false
    $info.CreateNoWindow = $true
    $process = [System.Diagnostics.Process]::Start($info)
    $service = [pscustomobject]@{ Name = $Name; Label = $Label; Process = $process; Log = $log }
    $Services.Add($service)
    Save-Pids
    return $service
}

function Wait-Ready($Service, [string]$Url, [int]$TimeoutSec, [switch]$Soft) {
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    while ($watch.Elapsed.TotalSeconds -lt $TimeoutSec) {
        if ($Service.Process.HasExited) { break }
        try {
            $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 5
            if ($response.StatusCode -eq 200) {
                Write-Ok ('{0} 준비됨 ({1:N0}초)' -f $Service.Label, $watch.Elapsed.TotalSeconds)
                return
            }
        } catch { }
        Start-Sleep -Seconds 2
    }
    if ($Soft -and -not $Service.Process.HasExited) {
        Write-Note "$($Service.Label): 아직 열리지 않아요($Url). 잠시 뒤 다시 열어 보세요."
        return
    }
    Show-LogTail $Service
    Fail "뜨지 않았어요: $($Service.Label). 위 로그를 확인하세요."
}

function Wait-TunnelUrl($Service, [int]$TimeoutSec = 60) {
    $watch = [System.Diagnostics.Stopwatch]::StartNew()
    while ($watch.Elapsed.TotalSeconds -lt $TimeoutSec) {
        if ($Service.Process.HasExited) { break }
        # api.trycloudflare.com은 터널을 요청하는 주소라 뺀다.
        $match = [regex]::Match((Read-LogText $Service.Log), 'https://(?!api\.)[-a-z0-9]+\.trycloudflare\.com')
        if ($match.Success) { return $match.Value }
        Start-Sleep -Milliseconds 500
    }
    Show-LogTail $Service
    Fail '터널 주소를 받지 못했어요. 인터넷 연결이나 위 로그를 확인하세요.'
}

function Invoke-Pnpm([string[]]$Arguments) {
    Push-Location $FrontendDir
    try { & pnpm @Arguments } finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { Fail "실패했어요: pnpm $($Arguments -join ' ')" }
}

$exitCode = 0
$interactive = $false
try {
    if ($Stop) {
        if ((Stop-Leftovers) -eq 0) { Write-Ok '끌 서버가 없어요.' }
        return
    }
    if ($Tunnel) { $Prod = $true }

    Write-Step '준비 확인'
    Stop-Leftovers | Out-Null
    New-Item -ItemType Directory -Force -Path $LogDir | Out-Null
    if (-not (Test-Path -LiteralPath (Join-Path $FrontendDir 'package.json'))) {
        Fail "프런트 저장소를 찾지 못했어요: $FrontendDir (-FrontendDir로 경로를 주세요)"
    }
    if (-not (Get-PortOwner 3306)) { Fail 'MariaDB가 꺼져 있어요. 관리자 PowerShell에서 Start-Service MariaDB로 켜세요.' }
    $ports = @(8080, 3000)
    if (-not $NoBatch) { $ports += 8081 }
    foreach ($port in $ports) {
        $owner = Get-PortOwner $port
        if ($owner) { Fail "포트 ${port}을 이미 다른 프로그램이 쓰고 있어요: $owner. 그 프로그램을 끄고 다시 실행하세요." }
    }
    if (-not ((Import-UserEnv 'KBO_DB_USERNAME') -and (Import-UserEnv 'KBO_DB_PASSWORD'))) {
        Fail 'KBO_DB_USERNAME, KBO_DB_PASSWORD 환경 변수가 없어요(README 로컬 실행 2번).'
    }
    $kakao = (Import-UserEnv 'KAKAO_CLIENT_ID') -and (Import-UserEnv 'KAKAO_CLIENT_SECRET')
    foreach ($name in 'OPS_ALERT_WEBHOOK_URL', 'APP_COLLECTOR_SOURCE', 'API_SPORTS_KEY') { Import-UserEnv $name | Out-Null }
    $java = Find-Java
    if (-not (Get-Command pnpm -ErrorAction SilentlyContinue)) { Fail 'pnpm을 찾지 못했어요.' }
    if ($Tunnel) { $cloudflared = Find-Cloudflared }
    Write-Ok 'MariaDB 켜짐, DB 계정 있음'
    if ($kakao) { Write-Ok '카카오 키 있음' } else { Write-Note '카카오 키가 없어요. 서버는 뜨지만 카카오 로그인은 실패해요.' }

    $apiJar = Find-BootJar 'api'
    $batchJar = Find-BootJar 'batch'
    if (-not $SkipBuild -or -not $apiJar -or -not $batchJar) {
        Write-Step '백엔드 빌드 (api, batch jar)'
        & (Join-Path $Root 'gradlew.bat') -p $Root ':api:bootJar' ':batch:bootJar' --quiet
        if ($LASTEXITCODE -ne 0) { Fail '백엔드 빌드가 실패했어요.' }
        $apiJar = Find-BootJar 'api'
        $batchJar = Find-BootJar 'batch'
    }
    if (-not (Test-Path -LiteralPath (Join-Path $FrontendDir 'node_modules'))) {
        Write-Step '프런트 의존성 설치'
        Invoke-Pnpm @('install', '--frozen-lockfile')
    }

    $baseUrl = 'http://localhost:3000'
    if ($Tunnel) {
        Write-Step 'Cloudflare 임시 터널 열기'
        $tunnelService = Start-DevServer 'tunnel' '터널' $Root "`"$cloudflared`" tunnel --no-autoupdate --url http://localhost:3000"
        $baseUrl = Wait-TunnelUrl $tunnelService
        Write-Ok "주소: $baseUrl"
    }
    # 카카오 로그인 돌아오는 주소와 리그 초대 링크가 이 주소를 쓴다.
    $env:APP_BASE_URL = $baseUrl

    Write-Step '서버 띄우기'
    $javaOptions = '-Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8'
    $api = Start-DevServer 'api' 'API 서버' (Join-Path $Root 'api') "`"$java`" $javaOptions -jar `"$apiJar`""
    $batch = $null
    if (-not $NoBatch) {
        $batch = Start-DevServer 'batch' '배치 서버' (Join-Path $Root 'batch') "`"$java`" $javaOptions -jar `"$batchJar`""
    }
    if ($Prod) {
        if (-not $SkipBuild -or -not (Test-Path -LiteralPath (Join-Path $FrontendDir '.next\BUILD_ID'))) {
            Write-Step '프런트 빌드 (백엔드가 뜨는 동안)'
            Invoke-Pnpm @('build')
        }
        $front = Start-DevServer 'front' '프런트' $FrontendDir 'pnpm start'
    } else {
        $front = Start-DevServer 'front' '프런트' $FrontendDir 'pnpm dev'
    }

    Write-Step '뜰 때까지 기다리기'
    Wait-Ready $api 'http://localhost:8080/actuator/health' 180
    if ($batch) { Wait-Ready $batch 'http://localhost:8081/actuator/health' 180 }
    Wait-Ready $front 'http://localhost:3000/login' 180
    if ($Tunnel) { Wait-Ready $tunnelService "$baseUrl/login" 60 -Soft }

    Write-Host ''
    Write-Host '모두 떴어요' -ForegroundColor Green
    if ($Tunnel) {
        $redirect = "$baseUrl/api/auth/callback/kakao"
        Write-Host "  화면   $baseUrl  (PC에서도 이 주소로 들어가야 로그인돼요)"
        Write-Note '카카오 콘솔 [앱] > [플랫폼 키] > [REST API 키] > [리다이렉트 URI]에 아래 주소를 추가하세요. 터널 주소는 켤 때마다 바뀌어요.'
        Write-Note "  $redirect"
        try { Set-Clipboard -Value $redirect; Write-Host '  (클립보드에 복사해 뒀어요)' } catch { }
    } else {
        Write-Host "  화면   $baseUrl"
    }
    Write-Host '  API    http://localhost:8080'
    if ($batch) { Write-Host '  배치   http://localhost:8081  (5분마다 정산)' }
    Write-Host "  로그   $LogDir"
    Write-Host ''

    # 사람이 보는 창이면 Ctrl+C를 키 입력으로 받아 직접 정리한다. 입력이 없는 실행(자동화)은 서버가 멈출 때까지 지켜본다.
    $interactive = -not [Console]::IsInputRedirected
    if ($interactive) {
        Write-Host '끄려면 Ctrl+C 또는 Q' -ForegroundColor Cyan
        [Console]::TreatControlCAsInput = $true
    }
    while ($true) {
        if ($interactive) {
            $quit = $false
            while ([Console]::KeyAvailable) {
                $key = [Console]::ReadKey($true)
                if ($key.Key -eq 'Q' -or ($key.Key -eq 'C' -and ($key.Modifiers -band [ConsoleModifiers]::Control))) { $quit = $true }
            }
            if ($quit) { break }
        }
        $dead = $Services | Where-Object { $_.Process.HasExited } | Select-Object -First 1
        if ($dead) {
            Show-LogTail $dead
            Fail "멈춘 서버가 있어요: $($dead.Label). 위 로그를 확인하세요."
        }
        Start-Sleep -Milliseconds 300
    }
} catch {
    Write-Host ''
    if ($_.Exception -is [System.ApplicationException]) {
        Write-Host "  $($_.Exception.Message)" -ForegroundColor Red
    } else {
        Write-Host ($_ | Out-String) -ForegroundColor Red
    }
    $exitCode = 1
} finally {
    if ($interactive) { [Console]::TreatControlCAsInput = $false }
    if ($Services.Count -gt 0) {
        Write-Step '서버 끄기'
        foreach ($service in $Services) {
            if (-not $service.Process.HasExited) { Stop-Tree $service.Process.Id }
        }
        Remove-Item -LiteralPath $PidFile -Force -ErrorAction SilentlyContinue
        Write-Ok '모두 껐어요.'
    }
}
exit $exitCode
