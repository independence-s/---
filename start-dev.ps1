[CmdletBinding()]
param([switch] $Configure, [switch] $InitializeAdmin, [switch] $OpenDemo)

$ErrorActionPreference = 'Stop'
if ($env:OS -ne 'Windows_NT') {
    throw '此启动脚本需要在 Windows PowerShell 或 PowerShell 中运行。'
}

$root = $PSScriptRoot
$frontend = Join-Path $root 'frontend'
$configFile = Join-Path $root '.env.canteen.local.xml'
$logDir = Join-Path $root '.dev-logs'
$defaultDbUrl = 'jdbc:mysql://127.0.0.1:3306/canteen_ordering'
$defaultDemoPassword = 'CanteenDemo2026!'
$apiPort = if ($env:CANTEEN_API_PORT) { [int]$env:CANTEEN_API_PORT } else { 8080 }
$webPort = if ($env:CANTEEN_WEB_PORT) { [int]$env:CANTEEN_WEB_PORT } else { 5173 }
$demoEnabled = -not $env:CANTEEN_DEMO_DATA -or $env:CANTEEN_DEMO_DATA -eq 'true'

function Save-LaunchSettings {
    $dbUrl = Read-Host "MySQL JDBC 地址（回车使用 $defaultDbUrl）"
    $dbUser = Read-Host 'MySQL 用户名（回车使用 canteen_app）'
    if (-not $dbUrl) { $dbUrl = $defaultDbUrl }
    if (-not $dbUser) { $dbUser = 'canteen_app' }
    $dbCredential = [pscredential]::new($dbUser, (Read-Host 'MySQL 密码' -AsSecureString))

    $demoCredential = $null
    if ($demoEnabled) {
        while ($true) {
            $inputPassword = Read-Host '演示账号密码（至少 12 个字符，回车使用默认密码初始化）' -AsSecureString
            if ($inputPassword.Length -eq 0) { break }

            $candidate = [pscredential]::new('demo-diner', $inputPassword)
            $demoPassword = $candidate.GetNetworkCredential().Password
            if ([string]::IsNullOrWhiteSpace($demoPassword) -or
                $demoPassword.Length -lt 12 -or [Text.Encoding]::UTF8.GetByteCount($demoPassword) -gt 72) {
                Write-Host '演示密码至少需要 12 个字符，最多 72 个 UTF-8 字节，且不能全为空白。请重新输入或回车使用默认密码。'
                continue
            }

            $demoCredential = $candidate
            break
        }
    }

    $settings = @{ DbUrl = $dbUrl; Database = $dbCredential; Demo = $demoCredential }
    Export-Clixml -InputObject $settings -LiteralPath $configFile
    return $settings
}

function Test-Listening([int] $Port) {
    $socket = [Net.Sockets.TcpClient]::new()
    try {
        $socket.Connect('127.0.0.1', $Port)
        return $true
    } catch {
        return $false
    } finally {
        $socket.Dispose()
    }
}

function Invoke-WithBackendEnvironment([hashtable] $Variables, [scriptblock] $Action) {
    $previous = @{}
    try {
        foreach ($name in $Variables.Keys) {
            $previous[$name] = [Environment]::GetEnvironmentVariable($name)
            [Environment]::SetEnvironmentVariable($name, $Variables[$name])
        }
        & $Action
    } finally {
        foreach ($name in $previous.Keys) {
            [Environment]::SetEnvironmentVariable($name, $previous[$name])
        }
    }
}

if ($apiPort -notin 1..65535 -or $webPort -notin 1..65535 -or $apiPort -eq $webPort) {
    throw '前后端需要使用不同的有效端口。'
}
$occupiedPort = @($apiPort, $webPort) | Where-Object { Test-Listening $_ } | Select-Object -First 1
$initializeOnly = $InitializeAdmin -and ($null -ne $occupiedPort)
if ($occupiedPort -and -not $initializeOnly) {
    throw "端口 $occupiedPort 已被占用。请先停止已有服务，或设置 CANTEEN_API_PORT / CANTEEN_WEB_PORT。"
}

$dbFromEnvironment = $env:CANTEEN_DB_USERNAME -and (Test-Path Env:CANTEEN_DB_PASSWORD)
$demoFromEnvironment = -not $demoEnabled -or [bool]$env:CANTEEN_DEMO_PASSWORD
$settings = $null
if ($Configure -or -not $dbFromEnvironment -or
    (-not $demoFromEnvironment -and (Test-Path -LiteralPath $configFile))) {
    if (-not $Configure -and (Test-Path -LiteralPath $configFile)) {
        try {
            $settings = Import-Clixml -LiteralPath $configFile
        } catch {
            throw '无法读取本机凭据。请执行 .\start-dev.ps1 -Configure 重新填写。'
        }
    } else {
        $settings = Save-LaunchSettings
    }
}

$dbUrl = $env:CANTEEN_DB_URL
$dbUser = $env:CANTEEN_DB_USERNAME
$dbPassword = $env:CANTEEN_DB_PASSWORD
$demoPassword = $env:CANTEEN_DEMO_PASSWORD
if ($settings) {
    if ($Configure -or -not $dbUrl) { $dbUrl = $settings.DbUrl }
    if ($Configure -or -not $dbFromEnvironment) {
        $dbUser = $settings.Database.UserName
        $dbPassword = $settings.Database.GetNetworkCredential().Password
    }
    if ($demoEnabled -and ($Configure -or -not $demoFromEnvironment)) {
        $demoPassword = if ($settings.Demo) { $settings.Demo.GetNetworkCredential().Password }
    }
}
if (-not $dbUrl) { $dbUrl = $defaultDbUrl }
if ($demoEnabled -and -not $demoPassword) { $demoPassword = $defaultDemoPassword }

$backendEnvironment = @{
    CANTEEN_DB_URL = $dbUrl
    CANTEEN_DB_USERNAME = $dbUser
    CANTEEN_DB_PASSWORD = $dbPassword
    CANTEEN_DEMO_DATA = $demoEnabled.ToString().ToLowerInvariant()
    CANTEEN_DEMO_PASSWORD = $demoPassword
}
$maven = Join-Path $root 'mvnw.cmd'
if ($InitializeAdmin) {
    $campusAdminName = Read-Host '校级管理员账号（回车使用 campus-admin）'
    if ([string]::IsNullOrWhiteSpace($campusAdminName)) { $campusAdminName = 'campus-admin' }
    $campusAdminName = $campusAdminName.Trim()
    if ($campusAdminName.Length -gt 64) { throw '校级管理员账号最多 64 个字符。' }
    do {
        $campusAdminCredential = [pscredential]::new($campusAdminName, (Read-Host '设置校级管理员密码（至少 12 个字符）' -AsSecureString))
        $campusAdminPassword = $campusAdminCredential.GetNetworkCredential().Password
        $validPassword = -not [string]::IsNullOrWhiteSpace($campusAdminPassword) -and
            $campusAdminPassword.Length -ge 12 -and [Text.Encoding]::UTF8.GetByteCount($campusAdminPassword) -le 72
        if (-not $validPassword) { Write-Host '密码至少需要 12 个字符，最多 72 个 UTF-8 字节，请重新输入。' }
    } until ($validPassword)
    $backendEnvironment.CANTEEN_ADMIN_USERNAME = $campusAdminName
    $backendEnvironment.CANTEEN_ADMIN_PASSWORD = $campusAdminPassword
}

if ($initializeOnly) {
    $backendEnvironment.CANTEEN_ADMIN_INITIALIZE_ONLY = 'true'
    $backendEnvironment.CANTEEN_API_PORT = '0'
    $backendEnvironment.CANTEEN_DEMO_DATA = 'false'
    $backendEnvironment.CANTEEN_REDIS_ENABLED = 'false'
    Write-Host '初始化校级管理员，现有前后端继续运行。'
    Push-Location $root
    try {
        Invoke-WithBackendEnvironment $backendEnvironment {
            & $maven -pl backend spring-boot:run
            if ($LASTEXITCODE -ne 0) { throw '管理员初始化失败，请查看上方错误信息。' }
        }
    } finally {
        Pop-Location
    }
    Write-Host "管理员初始化完成，账号 $campusAdminName。"
    return
}

$npm = (Get-Command npm.cmd).Source
if (-not (Test-Path -LiteralPath (Join-Path $frontend 'node_modules\vite\bin\vite.js'))) {
    Write-Host '首次安装 Vue 依赖...'
    Push-Location $frontend
    try {
        & $npm ci
        if ($LASTEXITCODE -ne 0) { throw 'Vue 依赖安装失败。' }
    } finally {
        Pop-Location
    }
}

[void][IO.Directory]::CreateDirectory($logDir)
$backend = $null
$web = $null
$client = $null
$oldControlCMode = $null
$taskkill = [IO.Path]::Combine($env:SystemRoot, 'System32', 'taskkill.exe')
$oldApiPort = $env:CANTEEN_API_PORT
try {
    $env:CANTEEN_API_PORT = [string]$apiPort
    $backend = Invoke-WithBackendEnvironment $backendEnvironment {
        Start-Process -FilePath $maven -PassThru -WindowStyle Hidden -WorkingDirectory $root -ArgumentList @('-pl', 'backend', 'spring-boot:run') -RedirectStandardOutput (Join-Path $logDir 'backend.log') -RedirectStandardError (Join-Path $logDir 'backend-error.log')
    }
    $web = Start-Process -FilePath $npm -PassThru -WindowStyle Hidden -WorkingDirectory $frontend -ArgumentList @('run', 'dev', '--', '--port', $webPort) -RedirectStandardOutput (Join-Path $logDir 'frontend.log') -RedirectStandardError (Join-Path $logDir 'frontend-error.log')

    Write-Host "正在启动前后端，日志目录 $logDir"
    Add-Type -AssemblyName System.Net.Http
    $handler = [Net.Http.HttpClientHandler]::new()
    $handler.UseProxy = $false
    $client = [Net.Http.HttpClient]::new($handler)
    $client.Timeout = [TimeSpan]::FromSeconds(2)
    $url = "http://127.0.0.1:$webPort"
    $deadline = [DateTime]::UtcNow.AddMinutes(3)
    $ready = $false
    while ([DateTime]::UtcNow -lt $deadline) {
        if ($backend.HasExited -or $web.HasExited) { throw "启动失败。请查看 $logDir 下的日志。" }
        try {
            $health = $client.GetStringAsync("$url/api/health").GetAwaiter().GetResult() | ConvertFrom-Json
            if ($health.status -eq 'UP') { $ready = $true; break }
        } catch {
            # Startup may still be downloading dependencies or migrating the database.
        }
        Start-Sleep -Seconds 1
    }
    if (-not $ready) { throw "等待联调就绪超时。请查看 $logDir 下的日志。" }

    if ($demoEnabled) { Write-Host '师生账号 demo-diner，商家账号 demo-staff、demo-staff-2 至 demo-staff-12，使用各自初始化时的演示密码。' }
    if ($InitializeAdmin) { Write-Host "校级管理入口 $url/admin，管理员账号 $campusAdminName。" }
    if ($OpenDemo) {
        $demoOptions = @{ BaseUrl = $url }
        if ($InitializeAdmin) { $demoOptions.AdminUsername = $campusAdminName }
        & (Join-Path $root 'open-demo.ps1') @demoOptions
    }
    if (-not [Console]::IsInputRedirected) {
        $controlCMode = [Console]::TreatControlCAsInput
        [Console]::TreatControlCAsInput = $true
        $oldControlCMode = $controlCMode
    }
    Write-Host "运行中 $url（后端端口 $apiPort，前端端口 $webPort）"
    Write-Host '在此终端按 Ctrl+C 一键关闭前后端。'
    while (-not $backend.HasExited -and -not $web.HasExited) {
        if ($null -ne $oldControlCMode -and [Console]::KeyAvailable) {
            $key = [Console]::ReadKey($true)
            if ($key.KeyChar -eq [char]3 -or
                ($key.Key -eq [ConsoleKey]::C -and ($key.Modifiers -band [ConsoleModifiers]::Control))) {
                return
            }
        }
        Start-Sleep -Milliseconds 200
    }
    throw "有一个服务已退出。请查看 $logDir 下的日志。"
} finally {
    if ($client) { $client.Dispose() }
    foreach ($child in @($web, $backend)) {
        if ($child -and -not $child.HasExited) {
            try {
                if ($PSVersionTable.PSEdition -eq 'Core') {
                    $child.Kill($true)
                    [void]$child.WaitForExit(5000)
                } else {
                    $stopInfo = [Diagnostics.ProcessStartInfo]::new($taskkill, "/PID $($child.Id) /T /F")
                    $stopInfo.UseShellExecute = $false
                    $stopInfo.CreateNoWindow = $true
                    $stop = [Diagnostics.Process]::Start($stopInfo)
                    [void]$stop.WaitForExit(5000)
                    $stop.Dispose()
                }
            } catch {
                if (-not $child.HasExited) { [Console]::Error.WriteLine("进程 $($child.Id) 未能自动停止。") }
            }
        }
    }
    [Environment]::SetEnvironmentVariable('CANTEEN_API_PORT', $oldApiPort)
    if ($null -ne $oldControlCMode) { [Console]::TreatControlCAsInput = $oldControlCMode }
    if (($backend -or $web) -and -not (Test-Listening $apiPort) -and -not (Test-Listening $webPort)) {
        [Console]::WriteLine("前后端已关闭，端口 $apiPort 和 $webPort 已释放。")
    }
}
