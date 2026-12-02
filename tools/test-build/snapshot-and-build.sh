#!/usr/bin/env bash
# Пересборка тестового билда с сохранением ПРЕДЫДУЩЕЙ версии (скилл `after-edit`).
#
#   tools/test-build/snapshot-and-build.sh "что изменено — одной строкой" [--restart]
#
# 1. Кладёт текущий testbuild/led-scheme-test.jar в testbuild/previous/<метка>/ вместе с
#    patch'ем незакоммиченных правок (git diff HEAD) и списком новых (untracked) файлов —
#    чтобы правку можно было откатить: либо запустить старый jar, либо вернуть код.
# 2. Дописывает запись в testbuild/previous/INDEX.md (метка, HEAD, описание).
# 3. Оставляет только KEEP последних снимков.
# 4. mvn -DskipTests package -> копия в testbuild/led-scheme-test.jar.
# 5. С --restart закрывает ТОЛЬКО процессы приложения (командная строка содержит led-scheme,
#    vjstb, ave_tb или AVE_ToolBox) и запускает свежий jar. Чужие java/javaw (Minecraft,
#    IDE, Maven и т.д.) не трогаются — НИКОГДА не блочный taskkill по имени процесса.
#
# Ничего не коммитит и не пушит (Золотое правило 1): снимок — обычные файлы в testbuild/ (вне git).
set -euo pipefail

KEEP=10
DESC="${1:-без описания}"
RESTART="${2:-}"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$ROOT"
# Единый путь тестового билда — в ГЛАВНОМ чекауте, даже если собираем из worktree
# (.claude/worktrees/<имя>): раньше брался "$ROOT/testbuild", и сборка из worktree молча
# ложилась в его собственный testbuild/, а ярлык пользователя запускал старый jar.
MAIN_ROOT="$(cd "$(git rev-parse --git-common-dir)/.." && pwd)"
TESTBUILD="$MAIN_ROOT/testbuild"
# TESTBUILD_JAR — свой файл для параллельной ветки: общий led-scheme-test.jar затирает любая другая сессия,
# собирающая из своего worktree (так затёрли сборку sc-dev сборкой Планера, 2026-10-26).
JAR="${TESTBUILD_JAR:-$TESTBUILD/led-scheme-test.jar}"
# Isolate the app-image too: a custom jar must not replace another branch's exe payload.
APPNAME="${TESTBUILD_APP_NAME:-AVE_ToolBox_test}"
[[ "$APPNAME" =~ ^AVE_ToolBox(_[A-Za-z0-9]+)*_test$ ]] || { echo "Invalid test app name" >&2; exit 1; }
# An isolated package experiment must not rotate another branch's rollback history.
PREV="${TESTBUILD_PREVIOUS:-$TESTBUILD/previous}"
mkdir -p "$PREV"

# Delete only verified descendants of our build directory, including when a directory is a symlink/junction.
remove_build_directory() {
  [ -e "$1" ] || return 0
  local allowed target
  allowed="$(cd "$TESTBUILD" && pwd -P)"
  target="$(cd "$1" && pwd -P)"
  case "$target" in
    "$allowed"/*) rm -rf -- "$target" ;;
    *) echo "Refusing to remove a directory outside testbuild: $target" >&2; return 1 ;;
  esac
}

export JAVA_HOME="${JAVA_HOME:-/c/Program Files/Java/jdk-21.0.10}"
IDEA_MVN="$(ls -d "/c/Program Files/JetBrains/"IntelliJ*/plugins/maven/lib/maven3/bin 2>/dev/null | tail -1 || true)"
export PATH="$IDEA_MVN:$JAVA_HOME/bin:$PATH"

STAMP="$(date +%Y%m%d-%H%M%S)"
HEAD_SHA="$(git rev-parse --short HEAD)"
SNAP="$PREV/$STAMP-$HEAD_SHA"

# --- 1. снимок предыдущего состояния ---------------------------------------------------
if [ -f "$JAR" ]; then
  mkdir -p "$SNAP"
  cp "$JAR" "$SNAP/led-scheme-test.jar"
  # Optional packages are versioned with the host snapshot for a usable rollback.
  if [ -d "$TESTBUILD/addons" ]; then cp -R "$TESTBUILD/addons" "$SNAP/addons"; fi
  git diff HEAD > "$SNAP/uncommitted.patch" || true
  git ls-files --others --exclude-standard > "$SNAP/untracked.txt" || true
  # новые (untracked) исходники копируем целиком — в diff HEAD их нет
  while IFS= read -r f; do
    case "$f" in
      src/*|app/src/*|core/src/*|tools/*|addons/*|*.md|*.html) mkdir -p "$SNAP/untracked/$(dirname "$f")"; cp "$f" "$SNAP/untracked/$f" ;;
    esac
  done < "$SNAP/untracked.txt"
  printf '%s | HEAD %s | предыдущий билд ПЕРЕД правкой: %s\n' "$STAMP" "$HEAD_SHA" "$DESC" >> "$PREV/INDEX.md"
  echo "[snapshot] предыдущий билд сохранён: $SNAP"
else
  echo "[snapshot] предыдущего тестового jar нет — снимок пропущен"
fi

# --- 3. ротация ------------------------------------------------------------------------
# shellcheck disable=SC2012
# `|| true`: в свежем worktree каталог previous/ пуст, ls возвращает ошибку, и под set -e/pipefail скрипт
# молча завершался до сборки.
{ ls -1d "$PREV"/*/ 2>/dev/null || true; } | sort | head -n -"$KEEP" | while IFS= read -r old; do remove_build_directory "$old"; done

# --- 4. сборка -------------------------------------------------------------------------
mvn -q -DskipTests package
cp app/target/led-scheme.jar "$JAR"
echo "[build] $JAR обновлён ($(date +%H:%M:%S))"

# --- 4b. отдельный exe «AVE_ToolBox_test.exe» (jpackage app-image) ------------------------
# Stage a tested JAR before replacing a running API app-image. Its files are installed
# separately after a graceful close; the default remains the ordinary test-build flow.
if [ "${TESTBUILD_UPDATE_EXE:-1}" = "1" ]; then
# Зачем: тестовый билд как `javaw -jar` — процесс «javaw», в списке запущенных приложений он неотличим от чужих
# Java-программ (Minecraft, IDE), поэтому computer-use нельзя безопасно выдать доступ к нему (2026-11-12). Свой exe
# с именем AVE_ToolBox_test — отдельное приложение с понятным именем; на него же ведёт ярлык «AVE_ToolBox test»
# на рабочем столе и в меню «Пуск». Образ создаётся один раз, дальше подменяется только app/led-scheme.jar.
APPDIR="$TESTBUILD/$APPNAME"
EXE="$APPDIR/$APPNAME.exe"
PKGINPUT="$TESTBUILD/pkg-input-$APPNAME"
if [ ! -f "$EXE" ]; then
  remove_build_directory "$PKGINPUT"
  mkdir -p "$PKGINPUT"
  cp "$JAR" "$PKGINPUT/led-scheme.jar"
  RUNTIME_ARGS=()
  if [ -n "${TESTBUILD_RUNTIME_IMAGE:-}" ]; then RUNTIME_ARGS=(--runtime-image "$TESTBUILD_RUNTIME_IMAGE"); fi
  jpackage "${RUNTIME_ARGS[@]}" --type app-image --input "$PKGINPUT" --dest "$TESTBUILD" --name "$APPNAME" \
    --main-jar led-scheme.jar --main-class com.vjstb.ledscheme.App --app-version "$(grep -m1 'VERSION =' core/src/main/java/com/vjstb/ledscheme/AppInfo.java | sed 's/[^"]*"\([^"]*\)".*/\1/')" \
    --java-options "-XX:MaxRAMPercentage=75" --vendor "AVE_ToolBox" --icon packaging/icon-main.ico >/dev/null
  echo "[exe] создан $EXE"
elif cp "$JAR" "$APPDIR/app/led-scheme.jar" 2>/dev/null; then
  # A staged side-by-side update may have pointed the launcher at a versioned payload.
  # Ordinary future builds must restore their own payload, without changing JVM settings.
  LAUNCHER_CFG="$APPDIR/app/$APPNAME.cfg"
  if [ -f "$LAUNCHER_CFG" ]; then
    sed -i 's@^app.classpath=.*@app.classpath=$APPDIR\\led-scheme.jar@' "$LAUNCHER_CFG"
  fi
  # Optional packages (company equipment) live next to the test builds; the launcher must point the host at them.
  if [ -f "$LAUNCHER_CFG" ] && [ -d "$TESTBUILD/addons" ] && ! grep -q 'ave.addons.dir' "$LAUNCHER_CFG"; then
    printf 'java-options=-Dave.addons.dir=%s\n' "$(cygpath -w "$TESTBUILD/addons")" >> "$LAUNCHER_CFG"
  fi
  echo "[exe] $APPDIR/app/led-scheme.jar обновлён"
else
  echo "[exe] приложение запущено — jar в exe не заменён (закрой его или запусти скрипт с --restart)"
fi

# --- 4c. данные тестового билда отдельно от основного (решение пользователя 2026-11-13) ------------------
# portable.flag рядом с exe → AppPaths.dataDir() = AVE_ToolBox_test/data, а не ~/.led-scheme: тест 3.0 не пишет в
# рабочий workspace.json основной версии. Папку data скрипт не трогает (там копия проектов, сделанная один раз).
if [ -d "$APPDIR" ] && [ ! -f "$APPDIR/portable.flag" ]; then
  : > "$APPDIR/portable.flag"
  mkdir -p "$APPDIR/data"
  echo "[data] создан portable.flag: данные теста — $APPDIR/data"
fi

# --- 5. перезапуск (только свои процессы) ------------------------------------------------
if [ "$RESTART" = "--restart" ]; then
  powershell.exe -NoProfile -Command '
    Get-CimInstance Win32_Process |
      Where-Object { $_.Name -match "^(javaw?|AVE_ToolBox_test)\.exe$" -and $_.CommandLine -match "led-scheme|vjstb|ave_tb|AVE_ToolBox" -and $_.CommandLine -notmatch "maven" } |
      ForEach-Object { Write-Host ("[restart] закрываю PID " + $_.ProcessId); Stop-Process -Id $_.ProcessId -Force }
  '
  sleep 2
  cp "$JAR" "$APPDIR/app/led-scheme.jar"
  nohup "$EXE" >/dev/null 2>&1 &
  disown
  echo "[restart] запущен свежий AVE_ToolBox_test.exe"
fi
else
  echo "[exe] TESTBUILD_UPDATE_EXE=0: действующий app-image не изменён"
fi
