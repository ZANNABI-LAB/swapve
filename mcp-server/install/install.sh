#!/bin/sh
# swapve MCP 서버 설치 — macOS · Linux.
#
#   curl -fsSL https://github.com/ZANNABI-LAB/swapve/releases/latest/download/install.sh | sh
#
# 하는 일은 install.ps1 과 같다: Java 17 이상을 확인하고, 최신 Release 의 swapve.mcpb 를 받아 풀고,
# 찾은 클라이언트에 등록한다 — Claude Desktop(macOS)은 설정 파일의 mcpServers 에, Claude Code 는
# `claude mcp add --scope user` 로. 설정 파일은 macOS 에 늘 있는 JavaScript for Automation 으로 고친다
# (jq · python 이 없는 기계도 있다). 설치 위치는 SWAPVE_MCP_HOME 으로, 받을 번들은 SWAPVE_MCPB_URL 로
# 바꿀 수 있다(릴리스 전 시험용).
set -eu

url="${SWAPVE_MCPB_URL:-https://github.com/ZANNABI-LAB/swapve/releases/latest/download/swapve.mcpb}"
home_dir="${SWAPVE_MCP_HOME:-${XDG_DATA_HOME:-$HOME/.local/share}/swapve-mcp}"

# 1. Java — GUI 앱의 PATH 는 셸과 다를 수 있어 찾은 절대 경로를 그대로 적는다.
if ! command -v java >/dev/null 2>&1; then
  echo "Java 17 or newer is required and was not found on PATH." >&2
  echo "Install it from https://adoptium.net and run this again." >&2
  exit 1
fi
java_bin="$(command -v java)"
# macOS 의 /usr/bin/java 는 실제 JDK 를 찾아 넘기는 껍데기라 그대로 둔다.
major="$("$java_bin" -version 2>&1 | head -n 1 | sed -n 's/.*version "\([0-9]*\)\.\{0,1\}\([0-9]*\).*/\1 \2/p')"
set -- $major
if [ "${1:-0}" = "1" ]; then major_num="${2:-0}"; else major_num="${1:-0}"; fi
# 버전 줄을 읽지 못하면(0) 막지 않고 넘어간다 — 서버가 뜰 때 Java 가 직접 알려 준다.
if [ "$major_num" -gt 0 ] && [ "$major_num" -lt 17 ]; then
  echo "Java $major_num found at $java_bin; swapve needs 17 or newer. Install it from https://adoptium.net." >&2
  exit 1
fi

# 2. 받아서 버전별 폴더에 푼다.
unzip_to() {
  if command -v unzip >/dev/null 2>&1; then unzip -q -o "$1" -d "$2"
  elif command -v python3 >/dev/null 2>&1; then python3 -m zipfile -e "$1" "$2"
  else echo "Need unzip or python3 to unpack $1" >&2; exit 1
  fi
}

# 번들은 임시 폴더에 받는다. 풀고 나면 쓰이지 않으니, 끝날 때 임시 폴더와 함께 지워진다.
mkdir -p "$home_dir"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
bundle="$tmp/swapve.mcpb"
echo "Downloading $url"
curl -fsSL -o "$bundle" "$url"
unzip_to "$bundle" "$tmp/x"
version="$(sed -n 's/^ *"version": *"\([^"]*\)".*/\1/p' "$tmp/x/manifest.json" | head -n 1)"
dir="$home_dir/$version"
if [ ! -d "$dir" ]; then mkdir -p "$dir" && cp -R "$tmp/x/." "$dir/"; fi
jar="$dir/server/lib/mcp-server-$version.jar"
echo "swapve MCP server $version -> $dir"
echo

found=0

# 3. Claude Desktop (macOS).
config="$HOME/Library/Application Support/Claude/claude_desktop_config.json"
if [ "$(uname)" = "Darwin" ] && [ -d "$(dirname "$config")" ]; then
  found=1
  if ls "$(dirname "$config")/Claude Extensions" 2>/dev/null | grep -q swapve; then
    # 확장으로 이미 깔려 있으면 같은 서버가 두 번 뜨지 않게 설정 파일은 건드리지 않는다.
    echo "  - Claude Desktop: already installed as an extension, left as is"
  else
    [ -f "$config" ] && cp "$config" "$config.bak"
    osascript -l JavaScript - "$config" "$java_bin" "$jar" <<'JXA' >/dev/null
ObjC.import('Foundation');
function run(argv) {
  const [path, java, jar] = argv;
  const fm = $.NSFileManager.defaultManager;
  let conf = {};
  if (fm.fileExistsAtPath(path)) {
    const text = $.NSString.stringWithContentsOfFileEncodingError(path, $.NSUTF8StringEncoding, null).js;
    if (text && text.trim()) conf = JSON.parse(text);
  }
  conf.mcpServers = conf.mcpServers || {};
  // 0.5.4 까지는 키가 소문자 swapve 였다. 같은 서버가 둘로 남지 않게 지우고 SwapVe 로 적는다.
  delete conf.mcpServers.swapve;
  conf.mcpServers.SwapVe = { command: java, args: ['-jar', jar] };
  $(JSON.stringify(conf, null, 2)).writeToFileAtomicallyEncodingError(path, true, $.NSUTF8StringEncoding, null);
}
JXA
    echo "  - Claude Desktop: added to $config (restart Claude Desktop to load it)"
  fi
fi

# 4. Claude Code — 다시 돌리면 새 버전을 가리키도록 지우고 다시 등록한다.
if command -v claude >/dev/null 2>&1; then
  found=1
  # 0.5.4 까지 쓰던 소문자 이름도 함께 지워, 같은 서버가 둘로 남지 않게 한다.
  claude mcp remove swapve --scope user >/dev/null 2>&1 || true
  claude mcp remove SwapVe --scope user >/dev/null 2>&1 || true
  if claude mcp add --scope user SwapVe -- "$java_bin" -jar "$jar" >/dev/null; then
    echo "  - Claude Code: registered for your user (claude mcp list)"
  else
    echo "  - Claude Code: registration failed; run: claude mcp add --scope user SwapVe -- \"$java_bin\" -jar \"$jar\""
  fi
fi

echo
if [ "$found" = 0 ]; then
  echo "No Claude Desktop or Claude Code found. Register the server with your MCP client:"
else
  echo "Other MCP clients can use the same command:"
fi
echo "  \"$java_bin\" -jar \"$jar\""
