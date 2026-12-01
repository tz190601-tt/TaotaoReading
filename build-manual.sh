#!/usr/bin/env sh
# 兼容入口：统一交给 build.ps1，避免 Windows 与 POSIX 构建逻辑漂移。
set -eu

if ! command -v pwsh >/dev/null 2>&1; then
    echo "需要 PowerShell 7（pwsh），或直接在 Windows 上运行 .\\build.ps1" >&2
    exit 1
fi

exec pwsh -NoProfile -File "$(dirname "$0")/build.ps1" "$@"
