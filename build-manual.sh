#!/usr/bin/env sh
# 统一入口（POSIX）：指向当前版本的手册构建脚本 build-manual-v2319.sh。
# Windows 侧仍走 build.ps1（语义等价、签名 keystore 不同，不可混装）。
set -eu

exec "$(dirname "$0")/build-manual-v2319.sh" "$@"
