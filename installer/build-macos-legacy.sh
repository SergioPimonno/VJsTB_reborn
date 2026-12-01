#!/usr/bin/env bash
# Earlier clients request this exact name without including CPU architecture.
# Keep both verified engineer apps in one image, so their update cannot select AVM or the wrong CPU.
set -euo pipefail
tag=${1:?release tag required}
packages=${2:-}
[[ "$tag" =~ ^v[0-9]+\.[0-9]+(\.[0-9]+)?$ ]]
root=$(pwd)
out="$root/dist/macos-legacy"
test ! -e "$out"
mkdir -p "$out/input" "$out/content"
for arch in arm64 x64; do
  if [[ -n "$packages" ]]; then
    cp "$packages/AVE_ToolBox-$tag-mac-$arch.dmg" "$packages/SHA256-mac-$arch.txt" "$out/input/"
  else
    gh release download "$tag" --repo "$GITHUB_REPOSITORY" --pattern "AVE_ToolBox-$tag-mac-$arch.dmg" --pattern "SHA256-mac-$arch.txt" --dir "$out/input"
  fi
  (cd "$out/input" && grep "  AVE_ToolBox-$tag-mac-$arch.dmg$" "SHA256-mac-$arch.txt" | shasum -a 256 --check)
  mount="$out/mount-$arch"
  hdiutil attach -readonly -nobrowse -mountpoint "$mount" "$out/input/AVE_ToolBox-$tag-mac-$arch.dmg"
  trap 'hdiutil detach "$mount" || true' EXIT
  if [[ "$arch" == arm64 ]]; then folder='Apple Silicon'; else folder='Intel'; fi
  mkdir -p "$out/content/$folder"
  ditto "$mount/AVE_ToolBox.app" "$out/content/$folder/AVE_ToolBox.app"
  ln -s /Applications "$out/content/$folder/Applications"
  hdiutil detach "$mount"
  trap - EXIT
done
cat > "$out/content/READ-ME.txt" <<'TEXT'
AVE_ToolBox: обновление инженерного приложения / engineer application update.
Apple Silicon (M1 и новее): откройте папку Apple Silicon.
Intel: откройте папку Intel.
Перетащите AVE_ToolBox в Applications с заменой прежней версии.
Open the folder matching your Mac, then drag AVE_ToolBox to Applications.
Данные пользователя сохраняются / Your projects and settings are preserved.
TEXT
hdiutil create -volname "AVE Toolbox ${tag#v}" -srcfolder "$out/content" -ov -format UDZO "$out/LED-Scheme-Designer-$tag-mac.dmg"
hdiutil verify "$out/LED-Scheme-Designer-$tag-mac.dmg"
(cd "$out" && shasum -a 256 *.dmg > SHA256-mac-legacy.txt)
if [[ -z "$packages" ]]; then
  gh release upload "$tag" "$out/LED-Scheme-Designer-$tag-mac.dmg" "$out/SHA256-mac-legacy.txt" --repo "$GITHUB_REPOSITORY" --clobber
fi
