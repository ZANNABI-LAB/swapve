# swapve MCP 서버 설치 — Windows PowerShell 5.1 이상.
#
#   irm https://github.com/ZANNABI-LAB/swapve/releases/latest/download/install.ps1 | iex
#
# 하는 일: Java 17 이상이 있는지 보고, 최신 Release 의 swapve.mcpb 를 받아 풀고, 찾은 클라이언트에
# 등록한다 — Claude Desktop 은 설정 파일(claude_desktop_config.json)의 mcpServers 에, Claude Code 는
# `claude mcp add --scope user` 로. Windows 의 Claude Desktop 은 .mcpb 를 자기와 연결해 두지 않아
# 파일을 더블클릭해도 설치 화면이 뜨지 않는 일이 있어, 확장 대신 설정 파일에 직접 적는다.
#
# `irm | iex` 로 돌기 때문에 param() 을 쓰지 않고, 셸을 닫는 exit 대신 함수에서 return 한다.
# 설치 위치는 환경변수 SWAPVE_MCP_HOME 으로, 받을 번들은 SWAPVE_MCPB_URL 로 바꿀 수 있다(릴리스 전 시험용).

function Install-SwapveMcp {
    $ErrorActionPreference = 'Stop'
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

    $url = if ($env:SWAPVE_MCPB_URL) { $env:SWAPVE_MCPB_URL } else { 'https://github.com/ZANNABI-LAB/swapve/releases/latest/download/swapve.mcpb' }
    $home_ = if ($env:SWAPVE_MCP_HOME) { $env:SWAPVE_MCP_HOME } else { Join-Path $env:LOCALAPPDATA 'swapve-mcp' }

    # 1. Java — 서버는 java -jar 로 뜬다. GUI 앱의 PATH 는 셸과 다를 수 있어 찾은 경로를 그대로 적는다.
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if (-not $javaCmd) {
        Write-Host 'Java 17 or newer is required and was not found on PATH.' -ForegroundColor Red
        Write-Host 'Install it from https://adoptium.net and run this again.'
        return
    }
    $java = $javaCmd.Source
    # java -version 은 stderr 에 쓴다. PowerShell 5.1 은 Stop 아래에서 네이티브 stderr 를 오류로
    # 바꾸므로 이 한 줄 동안만 Continue 로 두고 문자열로 받는다.
    $ErrorActionPreference = 'Continue'
    $versionLine = (& $java -version 2>&1 | ForEach-Object { "$_" } | Select-Object -First 1)
    $ErrorActionPreference = 'Stop'
    if ($versionLine -match 'version "(\d+)(?:\.(\d+))?') {
        $major = [int]$Matches[1]
        if ($major -eq 1) { $major = [int]$Matches[2] }
        if ($major -lt 17) {
            Write-Host "Java $major found at $java; swapve needs 17 or newer. Install it from https://adoptium.net." -ForegroundColor Red
            return
        }
    }

    # 2. 받아서 버전별 폴더에 푼다. 돌고 있는 서버가 예전 jar 를 잡고 있어도 덮어쓰지 않아 실패하지 않는다.
    New-Item -ItemType Directory -Force -Path $home_ | Out-Null
    $bundle = Join-Path $home_ 'swapve.mcpb'
    Write-Host "Downloading $url"
    Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $bundle

    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($bundle)
    try {
        $reader = New-Object IO.StreamReader($zip.GetEntry('manifest.json').Open())
        $version = ($reader.ReadToEnd() | ConvertFrom-Json).version
        $reader.Dispose()
    } finally { $zip.Dispose() }

    $dir = Join-Path $home_ $version
    if (-not (Test-Path $dir)) { [IO.Compression.ZipFile]::ExtractToDirectory($bundle, $dir) }
    # 풀고 나면 받은 번들은 쓰이지 않는다. 남겨 두면 설치할 때마다 16 MB 가 그대로 쌓여 있다.
    Remove-Item -Force $bundle
    $jar = Join-Path $dir "server\lib\mcp-server-$version.jar"
    Write-Host "swapve MCP server $version -> $dir"

    $done = @()

    # 3. Claude Desktop — 설치 방식(Store · 설치 파일)과 버전에 따라 설정 파일 자리가 다르다. 있는 것을 쓴다.
    $candidates = @()
    $candidates += Get-ChildItem (Join-Path $env:LOCALAPPDATA 'Claude-Data') -Directory -Filter 'claude_*' -ErrorAction SilentlyContinue |
        ForEach-Object { Join-Path $_.FullName 'claude_desktop_config.json' }
    $candidates += Get-ChildItem (Join-Path $env:LOCALAPPDATA 'Packages') -Directory -Filter 'Claude_*' -ErrorAction SilentlyContinue |
        ForEach-Object { Join-Path $_.FullName 'LocalCache\Roaming\Claude\claude_desktop_config.json' }
    $candidates += Join-Path $env:APPDATA 'Claude\claude_desktop_config.json'
    $config = $candidates | Where-Object { Test-Path $_ } | Select-Object -First 1

    if ($config) {
        $extensions = Join-Path (Split-Path $config) 'Claude Extensions'
        if (Get-ChildItem $extensions -Directory -Filter '*swapve*' -ErrorAction SilentlyContinue) {
            # 확장으로 이미 깔려 있으면 같은 서버가 두 번 뜨지 않게 설정 파일은 건드리지 않는다.
            $done += 'Claude Desktop: already installed as an extension, left as is'
        } else {
            $text = Get-Content $config -Raw
            $json = if ($text -and $text.Trim()) { $text | ConvertFrom-Json } else { New-Object PSObject }
            if (-not $json.PSObject.Properties['mcpServers']) {
                $json | Add-Member -NotePropertyName mcpServers -NotePropertyValue (New-Object PSObject)
            }
            # 0.5.4 까지는 키가 소문자 swapve 였다. PSObject 의 속성 이름은 대소문자를 가리지 않으므로
            # 예전 키를 먼저 지워야 새 키가 SwapVe 로 적힌다.
            $entry = [pscustomobject]@{ command = $java; args = @('-jar', $jar) }
            $json.mcpServers.PSObject.Properties.Remove('SwapVe')
            $json.mcpServers | Add-Member -NotePropertyName SwapVe -NotePropertyValue $entry
            Copy-Item $config "$config.bak" -Force
            [IO.File]::WriteAllText($config, ($json | ConvertTo-Json -Depth 32), (New-Object Text.UTF8Encoding($false)))
            $done += "Claude Desktop: added to $config (restart Claude Desktop to load it)"
        }
    }

    # 4. Claude Code — 다시 돌리면 새 버전을 가리키도록 지우고 다시 등록한다.
    if (Get-Command claude -ErrorAction SilentlyContinue) {
        # 0.5.4 까지 쓰던 소문자 이름도 함께 지워, 같은 서버가 둘로 남지 않게 한다.
        cmd /c 'claude mcp remove swapve --scope user >nul 2>&1'
        cmd /c 'claude mcp remove SwapVe --scope user >nul 2>&1'
        $argv = @('mcp', 'add', '--scope', 'user', 'SwapVe', '--', $java, '-jar', $jar)
        & claude @argv | Out-Null
        if ($LASTEXITCODE -eq 0) { $done += 'Claude Code: registered for your user (claude mcp list)' }
        else { $done += "Claude Code: registration failed; run: claude mcp add --scope user SwapVe -- `"$java`" -jar `"$jar`"" }
    }

    Write-Host ''
    if ($done.Count -eq 0) {
        Write-Host 'No Claude Desktop or Claude Code found. Register the server with your MCP client:'
    } else {
        $done | ForEach-Object { Write-Host "  - $_" -ForegroundColor Green }
        Write-Host ''
        Write-Host 'Other MCP clients can use the same command:'
    }
    Write-Host "  `"$java`" -jar `"$jar`""
}

Install-SwapveMcp
