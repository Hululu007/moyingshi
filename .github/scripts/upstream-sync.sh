#!/usr/bin/env bash
# 服务器端上游同步入口（workflow sync job 调用）。
# 非 sync 模式原样放行；sync 模式拉上游 beta 三方合并，冲突/检查不过
# 开 issue 并失败（不推 main），成功推备份分支 + main 并输出新 sha。
set -uo pipefail
out() { echo "$1=$2" >> "$GITHUB_OUTPUT"; }

if [ "${EVENT:-}" = "push" ] || \
   { [ "${EVENT:-}" = "workflow_dispatch" ] && [ "${SYNC_UPSTREAM:-}" != "true" ]; }; then
  out changed true; out sha "$GITHUB_SHA"; out upstream_sha ""; exit 0
fi

BASELINE="$(tr -d '[:space:]' < .github/upstream-baseline.txt)"
git remote add upstream https://github.com/Silent1566/webhtv.git 2>/dev/null || true
git fetch --no-tags upstream beta || exit 1
UPSTREAM_SHA="$(git rev-parse FETCH_HEAD)"
out upstream_sha "$UPSTREAM_SHA"
if [ "$UPSTREAM_SHA" = "$BASELINE" ]; then
  echo "上游无更新（$BASELINE）"
  out changed false; out sha "$GITHUB_SHA"; exit 0
fi
# 基线对象须可达（force-push 后不可达则转人工）
if ! git cat-file -e "$BASELINE^{commit}" 2>/dev/null; then
  git fetch --no-tags upstream "$BASELINE" 2>/dev/null || true
fi

open_issue() { # $1=类别 $2=报告文件
  local title="自动同步需人工处理：上游 ${UPSTREAM_SHA:0:9}（$1）"
  if [ -n "$(gh issue list --state open --search "上游 ${UPSTREAM_SHA:0:9}" \
             --json number --jq '.[].number' 2>/dev/null)" ]; then
    return 0
  fi
  # gh issue create 走 GraphQL，2026-12-26 三趟定时跑均被拒
  # （Resource not accessible by integration createIssue），尽管 workflow
  # 已声明 issues: write 且 token 权限日志显示 Issues: write。
  # 改走 REST 建 issue，失败再回退 GraphQL，两条都失败把错误打进日志。
  if gh api "repos/${GITHUB_REPOSITORY}/issues" \
       -f title="$title" -F body=@"$2" --jq '.html_url'; then
    return 0
  fi
  echo "::warning title=Auto-sync issue::REST 建 issue 失败，回退 gh issue create"
  gh issue create --title "$title" --body-file "$2" || \
    echo "::warning title=Auto-sync issue::开 issue 失败，靠监控 run 结论兜底"
}

git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"

python3 .github/scripts/upstream_sync.py \
  --baseline "$BASELINE" --upstream "$UPSTREAM_SHA" \
  --report /tmp/sync-report.md
rc=$?
if [ "$rc" -ne 0 ]; then
  echo "合并冲突/熔断（退出码 $rc），不推 main。"
  [ "${SYNC_DRY_RUN:-}" = "true" ] || open_issue "冲突" /tmp/sync-report.md
  cat /tmp/sync-report.md
  exit "$rc"
fi

git add -A
if ! bash .github/scripts/upstream-sync-checks.sh > /tmp/checks.log 2>&1; then
  cat /tmp/checks.log
  cat /tmp/checks.log >> /tmp/sync-report.md
  [ "${SYNC_DRY_RUN:-}" = "true" ] || open_issue "检查不过" /tmp/sync-report.md
  exit 4
fi
cat /tmp/checks.log

echo "$UPSTREAM_SHA" > .github/upstream-baseline.txt
git add .github/upstream-baseline.txt
git commit -q -m "sync(upstream): beta ${UPSTREAM_SHA:0:9} 服务器端自动同步" \
  -m "$(cat /tmp/sync-report.md)"
if [ "${SYNC_DRY_RUN:-}" = "true" ]; then
  echo "dry-run：只出报告，不推 main。"
  git diff HEAD~1 --stat
  cat /tmp/sync-report.md
  out changed false; out sha "$GITHUB_SHA"; exit 0
fi
git push origin "HEAD:refs/heads/auto-sync/upstream-beta-${UPSTREAM_SHA:0:9}"
git push origin HEAD:main
out changed true; out sha "$(git rev-parse HEAD)"
