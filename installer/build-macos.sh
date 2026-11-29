#!/usr/bin/env bash
# Native macOS packaging; both products use the same verified JAR.
set -euo pipefail
tag=${1:?release tag required}
arch=${2:?arm64 or x64 required}
[[ "$tag" =~ ^v[0-9]+\.[0-9]+(\.[0-9]+)?$ ]]
[[ "$arch" == arm64 || "$arch" == x64 ]]
version=${tag#v}
root=$(cd "$(dirname "$0")/.." && pwd)
cd "$root"
out="$root/dist/macos-$arch"
test ! -e "$out"
mkdir -p "$out/input" "$out/images" "$out/installers" "$out/common"
cp app/target/led-scheme.jar "$out/input/led-scheme.jar"
for product in AVM_Toolbox AVE_ToolBox; do
  if [[ "$product" == AVM_Toolbox ]]; then id=avm; png=packaging/icon-avm.png; else id=ave; png=packaging/icon-main.png; fi
  iconset="$out/$product.iconset"
  mkdir "$iconset"
  for size in 16 32 128 256 512; do
    sips -z "$size" "$size" "$png" --out "$iconset/icon_${size}x${size}.png" >/dev/null
    double=$((size*2))
    sips -z "$double" "$double" "$png" --out "$iconset/icon_${size}x${size}@2x.png" >/dev/null
  done
  iconutil -c icns "$iconset" -o "$out/$product.icns"
  jpackage --type app-image --input "$out/input" --dest "$out/images" --name "$product" \
    --main-jar led-scheme.jar --main-class com.vjstb.ledscheme.App --app-version "$version" \
    --vendor "$product" --mac-package-identifier "ru.ledschemedesigner.$id" \
    --java-options '-XX:MaxRAMPercentage=75' --java-options "-Dave.product=$id" --icon "$out/$product.icns"
  app="$out/images/$product.app"
  grep -q -- "-Dave.product=$id" "$app/Contents/app/$product.cfg"
  grep -q -- '-XX:MaxRAMPercentage=75' "$app/Contents/app/$product.cfg"
  cmp "$out/input/led-scheme.jar" "$app/Contents/app/led-scheme.jar"
  file "$app/Contents/MacOS/$product" | tee "$out/$product-architecture.txt"
  if [[ "$arch" == arm64 ]]; then grep -q arm64 "$out/$product-architecture.txt"; else grep -q x86_64 "$out/$product-architecture.txt"; fi
  smoke="$out/smoke-$id"
  mkdir "$smoke"
  JAVA_TOOL_OPTIONS="-Dave.data=$smoke" "$app/Contents/MacOS/$product" >"$out/$product-launch.log" 2>&1 &
  app_pid=$!
  for check in 1 2 3 4 5; do sleep 3; kill -0 "$app_pid"; done
  kill "$app_pid"
  wait "$app_pid" || true
  if grep -E 'Exception in thread|UnsatisfiedLinkError|NoClassDefFoundError|UnsupportedClassVersionError' "$out/$product-launch.log"; then exit 1; fi
  jpackage --type dmg --app-image "$app" --dest "$out/installers" --name "$product" --app-version "$version"
  mv "$out/installers/$product-$version.dmg" "$out/installers/$product-$tag-mac-$arch.dmg"
  hdiutil verify "$out/installers/$product-$tag-mac-$arch.dmg"
  ditto "$app" "$out/common/$product.app"
done
ln -s /Applications "$out/common/Applications"
cat > "$out/common/READ-ME.txt" <<'TEXT'
AVM_Toolbox — рабочее место менеджера / manager workstation.
AVE_ToolBox — рабочее место инженера / engineer workstation.
Перетащите нужное приложение в Applications. Можно установить оба.
Drag the desired application to Applications. Both can be installed together.
Данные AVM: ~/.avm-toolbox. Данные AVE: ~/.led-scheme.
Projects and settings remain in these directories when replacing the application.
Видео-превью использует внешний ffmpeg/ffprobe; путь задаётся в «Модули…».
Video preview needs native ffmpeg/ffprobe configured under Modules.
TEXT
hdiutil create -volname "AudioVideo Toolbox $version" -srcfolder "$out/common" -ov -format UDZO "$out/installers/AudioVideo_Toolbox-$tag-mac-$arch.dmg"
hdiutil verify "$out/installers/AudioVideo_Toolbox-$tag-mac-$arch.dmg"
(cd "$out/installers" && shasum -a 256 *.dmg > "SHA256-mac-$arch.txt")
