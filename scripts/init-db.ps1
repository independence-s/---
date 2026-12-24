# 初始化 canteen_ordering 数据库与 canteen_app 账号
# 用法：在项目根目录执行  .\scripts\init-db.ps1
# 需要一个已有的 MySQL 管理员账号（默认 root），密码交互式输入，不写盘。

[CmdletBinding()]
param(
    [string]$AdminUser = 'root',
    [string]$MySQLHost = '127.0.0.1',
    [int]$Port = 3306,
    [string]$Database = 'canteen_ordering',
    [string]$AppUser = 'canteen_app',
    [int]$MinPasswordLength = 12
)

$ErrorActionPreference = 'Stop'
if ($env:OS -ne 'Windows_NT') {
    throw '此脚本需要在 Windows PowerShell 或 PowerShell 中运行。'
}

# 1. 定位 mysql.exe
$mysql = (Get-Command mysql.exe -ErrorAction SilentlyContinue).Source
if (-not $mysql) {
    $candidates = @(
        'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe',
        'C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe',
        'C:\Program Files\MySQL\MySQL Server 9.0\bin\mysql.exe',
        'C:\ProgramData\MySQL\MySQL Server 8.0\bin\mysql.exe'
    )
    foreach ($c in $candidates) {
        if (Test-Path -LiteralPath $c) { $mysql = $c; break }
    }
}
if (-not $mysql) { throw '未找到 mysql.exe。请确认 MySQL 8 已安装，或把它所在目录加入 PATH。' }
Write-Host "使用 mysql：$mysql"

# 2. 读取管理员凭据
$adminCred = Get-Credential -UserName $AdminUser -Message "输入 MySQL 管理员账号（默认 $AdminUser）的密码"
$adminUser = $adminCred.UserName
if (-not $adminUser) { $adminUser = $AdminUser }
$adminPwd = $adminCred.GetNetworkCredential().Password
if (-not $adminPwd) { throw '管理员密码不能为空。' }

# 3. 读取 canteen_app 密码（二次确认 + 长度校验，与 start-dev.ps1 演示密码一致）
function Get-AppPassword {
    while ($true) {
        $c1 = Read-Host "为 $AppUser 设置密码（至少 $MinPasswordLength 位）" -AsSecureString
        $c2 = Read-Host '再次输入以确认' -AsSecureString
        $p1 = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
            [Runtime.InteropServices.Marshal]::SecureStringToBSTR($c1))
        $p2 = [Runtime.InteropServices.Marshal]::PtrToStringBSTR(
            [Runtime.InteropServices.Marshal]::SecureStringToBSTR($c2))
        if ($p1 -cne $p2) {
            Write-Warning '两次输入不一致，请重试。'; continue
        }
        $bytes = [Text.Encoding]::UTF8.GetByteCount($p1)
        if ($p1.Length -lt $MinPasswordLength) {
            Write-Warning "密码至少需要 $MinPasswordLength 个字符。"; continue
        }
        if ($bytes -gt 72) {
            Write-Warning '密码最多 72 个 UTF-8 字节（BCrypt 限制）。'; continue
        }
        return $p1
    }
}
$appPwd = Get-AppPassword

# 4. SQL 单引号转义
function Escape-Sql([string]$s) { return $s -replace "'", "''" }
$appPwdEsc = Escape-Sql $appPwd
$dbEsc = Escape-Sql $Database
$userEsc = Escape-Sql $AppUser

# 5. 用临时 defaults-extra-file 传 root 凭据，执行后立即删除
function New-TempCnf([string]$user, [string]$pwd) {
    $path = [IO.Path]::GetTempFileName()
    $ini = "[client]`r`nuser=$user`r`npassword=`"$pwd`"`r`nhost=$MySQLHost`r`nport=$Port`r`n"
    [IO.File]::WriteAllText($path, $ini, [Text.Encoding]::ASCII)
    return $path
}

$adminCnf = New-TempCnf $adminUser $adminPwd
try {
    Write-Host "连接 $MySQLHost`:$Port 并创建数据库 $Database ..."
    $sql = @"
CREATE DATABASE IF NOT EXISTS ``$dbEsc`` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$userEsc'@'%' IDENTIFIED BY '$appPwdEsc';
ALTER USER '$userEsc'@'%' IDENTIFIED BY '$appPwdEsc';
GRANT ALL PRIVILEGES ON ``$dbEsc``.* TO '$userEsc'@'%';
FLUSH PRIVILEGES;
"@
    & $mysql --defaults-extra-file="$adminCnf" --comments -e $sql
    if ($LASTEXITCODE -ne 0) { throw "创建数据库或账号失败，mysql 退出码 $LASTEXITCODE。" }
} finally {
    Remove-Item -LiteralPath $adminCnf -Force -ErrorAction SilentlyContinue
}

# 6. 用 canteen_app 验证连接
$appCnf = New-TempCnf $AppUser $appPwd
try {
    Write-Host "验证 $AppUser 可访问 $Database ..."
    & $mysql --defaults-extra-file="$appCnf" -D $Database -e "SELECT CURRENT_USER() AS auth_user, DATABASE() AS db, VERSION() AS ver;"
    if ($LASTEXITCODE -ne 0) { throw "$AppUser 验证失败，退出码 $LASTEXITCODE。" }
} finally {
    Remove-Item -LiteralPath $appCnf -Force -ErrorAction SilentlyContinue
}

Write-Host ''
Write-Host '✓ 数据库与账号就绪。' -ForegroundColor Green
Write-Host '下一步：在项目根目录执行  .\start-dev.ps1 -Configure'
Write-Host "  JDBC 地址：jdbc:mysql://$MySQLHost`:$Port/$Database"
Write-Host "  用户名：    $AppUser"
Write-Host '  密码：      你刚才设置的（不会显示）'
