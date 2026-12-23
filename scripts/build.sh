#!/bin/bash
set -euo pipefail
umask 077
cd "$(dirname "$0")/.."
root=$PWD
work=$root/build
[ "$(dpkg --print-architecture)" = amd64 ]
mkdir -p "$work"/{cache,home,clean}
if [ ! -d upstream ]; then
  git init -q upstream
  git -C upstream remote add origin https://github.com/deepseek-ai/deepseek-harness.git
  tag=$(python3 -I scripts/upstream.py --tag)
  git -C upstream fetch --depth=1 --no-tags origin "refs/tags/$tag:refs/tags/$tag"
  git -C upstream checkout -q --detach "$tag"
fi
python3 -I scripts/upstream.py
node=node-v24.22.3-linux-x64
download_checked() {
  local dest="$1" url="$2" digest="$3" program="$4"
  if [ ! -f "$dest" ]; then
    curl --proto '=https' --proto-redir '=https' -fLSs --retry 4 "$url" -o "$dest.part"
    printf '%s  %s\n' "$digest" "$dest.part" | "$program" -c -
    mv "$dest.part" "$dest"
  fi
  printf '%s  %s\n' "$digest" "$dest" | "$program" -c -
}
download_checked "$work/$node.tar.xz" "https://nodejs.org/dist/v24.22.3/$node.tar.xz" 4f2b175a6d53a5c617a80dba2676238a0688cef28c6da4eba35c7d844e66fcfb sha256sum
download_checked "$work/electron-v44.11.5-linux-x64.zip" https://github.com/electron/electron/releases/download/v44.11.5/electron-v44.11.5-linux-x64.zip 765b846228245704d7796aaa8621b753cc5bbb9aec8d7ccd32c5fc268aa0348a sha256sum
download_checked "$work/pnpm.tgz" https://registry.npmjs.org/pnpm/-/pnpm-11.28.5.tgz "$(python3 -c 'import base64;print(base64.b64decode("SEVj0wtMKtJ8tIqpT/KzAtvOvI/2vyiBbCWJiG4UbOf3bzVPO8GkOOb16XaMMCqgpvet2CMpA81M+BQmy8FNng==").hex())')" sha512sum
if [ ! -d "$work/$node" ]; then tar -xJf "$work/$node.tar.xz" -C "$work"; fi
cmp "$work/$node/bin/node" <(tar -xJOf "$work/$node.tar.xz" "$node/bin/node")
if [ -e "$work/clean/node_modules" ]; then mv "$work/clean" "$work/clean-old-$$"; mkdir "$work/clean"; fi
cp package*.json "$work/clean/"
(
  cd "$work/clean"
  env -i HOME="$work/home" PATH="$work/$node/bin:/usr/bin:/bin" LANG=C.UTF-8 npm_config_cache="$work/cache" \
    npm_config_userconfig="$work/home/.npmrc" npm_config_registry=https://registry.npmmirror.com/ \
    npm_config_fetch_retries=4 npm_config_maxsockets=14 "$work/$node/bin/npm" ci --ignore-scripts --no-audit --no-fund
)
source scripts/layout.sh
if [ -e "$pkg" ]; then mv "$pkg" "$pkg-old-$$"; fi
bash scripts/prepare.sh
bash scripts/static.sh
bash scripts/package.sh
