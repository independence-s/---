[CmdletBinding(SupportsShouldProcess)]
param(
    [string] $BaseUrl,
    [ValidateLength(1, 64)] [string] $DinerUsername = 'demo-diner',
    [ValidateLength(1, 64)] [string] $StaffUsername = 'demo-staff',
    [ValidateLength(1, 64)] [string] $AdminUsername = 'campus-admin'
)

$ErrorActionPreference = 'Stop'

if (-not $BaseUrl) {
    $webPort = if ($env:CANTEEN_WEB_PORT) { $env:CANTEEN_WEB_PORT } else { '5173' }
    $BaseUrl = "http://127.0.0.1:$webPort"
}

$site = $null
if (-not [Uri]::TryCreate($BaseUrl, [UriKind]::Absolute, [ref]$site) -or
    $site.Scheme -notin @('http', 'https') -or -not $site.Host) {
    throw '请通过 -BaseUrl 指定有效的站点地址，例如 http://127.0.0.1:5173。'
}

$installRoots = @($env:ProgramFiles, ${env:ProgramFiles(x86)}, $env:LOCALAPPDATA) | Where-Object { $_ }
$browser = $null
foreach ($candidate in @(
    @{ Name = 'Chrome'; Executable = 'chrome.exe'; InstallPath = 'Google\Chrome\Application\chrome.exe' },
    @{ Name = 'Edge'; Executable = 'msedge.exe'; InstallPath = 'Microsoft\Edge\Application\msedge.exe' }
)) {
    $browser = (Get-Command $candidate.Executable -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1).Source
    if (-not $browser) {
        $browser = $installRoots | ForEach-Object { Join-Path $_ $candidate.InstallPath } |
            Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
    }
    if ($browser) { break }
}
if (-not $browser) { throw '请先安装 Chrome 或 Microsoft Edge。' }

$profileRoot = Join-Path $env:LOCALAPPDATA "CanteenOrdering\DemoProfiles\$($candidate.Name)"
$pages = @(
    @{ Role = '师生'; Profile = 'diner'; Route = '/orders'; Username = $DinerUsername },
    @{ Role = '商家'; Profile = 'staff'; Route = '/staff'; Username = $StaffUsername },
    @{ Role = '校级管理员'; Profile = 'admin'; Route = '/admin'; Username = $AdminUsername }
)

foreach ($page in $pages) {
    $username = [Uri]::EscapeDataString($page.Username)
    $url = [Uri]::new($site, "$($page.Route)?username=$username").AbsoluteUri
    $profile = Join-Path $profileRoot $page.Profile
    $label = "$($page.Role) $($page.Username) · $url · $profile"
    if ($PSCmdlet.ShouldProcess($label, '打开独立浏览器窗口')) {
        [void][IO.Directory]::CreateDirectory($profile)
        Start-Process -FilePath $browser -ArgumentList @(
            "--user-data-dir=`"$profile`"",
            '--no-first-run',
            '--new-window',
            "`"$url`""
        )
        Write-Host "已打开 $($page.Role) 窗口（$($page.Username)）"
    }
}
