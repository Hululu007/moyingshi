#!/usr/bin/env bash
# 服务器端自动同步的自动检查（兜底，不是人工复核）。
# 调用前合并结果须已 git add -A；不过退出码 4。
set -uo pipefail
fail=0
err() { echo "::error title=Auto-sync check::$1"; fail=1; }

# 1. diff 新增行不得带回旧包名/旧仓库（只查新增行，存量测试字面量不误报）
added="$(git diff --cached -U0 -- . ':(exclude).github/upstream-baseline.txt' \
  ':(exclude).github/scripts' \
  | grep '^+' | grep -v '^+++' || true)"
for pat in 'com\.fongmi\.android\.tv' 'com\.github\.moyingshi\.osc\.tv' \
           'xinyonghuu/Mooyingshi' 'com\.fongmi\.quickjs' 'com\.fongmi\.chaquo' \
           'com/fongmi/android/tv'; do
  if printf '%s\n' "$added" | grep -qE "$pat"; then
    err "新增行含旧标识：$pat"
  fi
done

# 2. 冲突标记残留
if printf '%s\n' "$added" | grep -qE '^\+(<<<<<<<|=======|>>>>>>>)'; then
  err "新增行含冲突标记"
fi

# 3. 底栏硬上限 6 项
items="$(grep -c '<item' app/src/mobile/res/menu/menu_nav.xml || true)"
[ "$items" = "6" ] || err "menu_nav.xml item 数=$items，应为 6"

# 4. 模块 zip 数校验未被冲掉
grep -q 'zip_count" -ne 18' .github/workflows/android-release.yml \
  || err "workflow 内 zip_count=18 校验丢失"

# 5. 关键保留项存在性
grep -q 'initLocalOnly' \
  app/src/main/java/com/github/aiyingshi/osc/tv/api/config/VodConfig.java \
  || err "VodConfig.initLocalOnly 丢失（第 156 版修复）"
grep -q 'App.post' \
  app/src/main/java/com/github/aiyingshi/osc/tv/utils/Notify.java \
  || err "Notify 主线程入口丢失（第 158 版修复）"
[ -d app/src/main/java/com/github/aiyingshi/osc/tv/watch ] \
  || err "一起看 watch 包丢失"
grep -q 'ModuleDefinition PYTHON' \
  app/src/main/java/com/github/aiyingshi/osc/tv/module/ModuleDefinition.java \
  || err "Python 模块定义丢失"
grep -q 'ModuleDefinition NEXTLIB' \
  app/src/main/java/com/github/aiyingshi/osc/tv/module/ModuleDefinition.java \
  || err "nextlib 模块定义丢失（Exo 软解第八模块）"
grep -q 'ensureNextlibLoaded' \
  app/src/main/java/com/github/aiyingshi/osc/tv/player/exo/ExoUtil.java \
  || err "ExoUtil nextlib 预载门丢失（没装时会毒化 LibraryLoader 缓存）"
grep -q 'ensureModuleLibSoname' app/build.gradle \
  || err "模块 SONAME 打包检查丢失"
[ -f docs/python-module.md ] || err "docs/python-module.md 丢失"

# 6. diff 格式
git diff --cached --check >/dev/null 2>&1 || err "git diff --check 不干净"

if [ "$fail" -ne 0 ]; then
  echo "自动检查不过，转人工。"
  exit 4
fi
echo "自动检查通过。"
