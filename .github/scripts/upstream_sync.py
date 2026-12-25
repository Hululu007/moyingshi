#!/usr/bin/env python3
"""服务器端上游同步：累计树 diff 三方合并（与本地同步等价）。

base   = 包名变换后的基线版上游文件
theirs = 包名变换后的上游新版文件
ours   = 当前工作区文件（AI影视定制版）
逐文件 git merge-file。冲突/熔断时退出码 3 并写报告，不推 main。
"""
import argparse
import os
import re
import subprocess
import sys
import tempfile

MAX_PRODUCT_FILES = 300
MAX_CONFLICT_HUNKS_PER_FILE = 20

PATH_TRANSFORMS = [
    ("com/fongmi/android/tv/", "com/github/aiyingshi/osc/tv/"),
    ("com/fongmi/quickjs/", "com/github/aiyingshi/osc/tv/quickjs/"),
    ("com/fongmi/chaquo/", "com/github/aiyingshi/osc/tv/chaquo/"),
]
CONTENT_TRANSFORMS = [
    ("com.fongmi.android.tv", "com.github.aiyingshi.osc.tv"),
    ("com.fongmi.quickjs", "com.github.aiyingshi.osc.tv.quickjs"),
    ("com.fongmi.chaquo", "com.github.aiyingshi.osc.tv.chaquo"),
    ("com/fongmi/android/tv", "com/github/aiyingshi/osc/tv"),
    ("com/fongmi/quickjs", "com/github/aiyingshi/osc/tv/quickjs"),
    ("com/fongmi/chaquo", "com/github/aiyingshi/osc/tv/chaquo"),
]
SEGMENT_TRANSFORMS = [
    (re.compile(r'"com"\s*,\s*"fongmi"\s*,\s*"android"\s*,\s*"tv"'),
     '"com", "github", "aiyingshi", "osc", "tv"'),
    (re.compile(r'"com"\s*,\s*"fongmi"\s*,\s*"quickjs"'),
     '"com", "github", "aiyingshi", "osc", "tv", "quickjs"'),
    (re.compile(r'"com"\s*,\s*"fongmi"\s*,\s*"chaquo"'),
     '"com", "github", "aiyingshi", "osc", "tv", "chaquo"'),
]


def git(*args, check=True):
    return subprocess.run(["git", *args], capture_output=True, check=check)


def transform_path(path):
    for old, new in PATH_TRANSFORMS:
        if old in path:
            path = path.replace(old, new)
    return path


def transform_content(data):
    """文本做包名变换；二进制（无法 UTF-8 解码或含 NUL）原样返回。"""
    if b"\x00" in data:
        return data
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError:
        return data
    for old, new in CONTENT_TRANSFORMS:
        text = text.replace(old, new)
    for pattern, repl in SEGMENT_TRANSFORMS:
        text = pattern.sub(repl, text)
    return text.encode("utf-8")


def is_skipped(path):
    if path.startswith("docs/") or path.startswith(".github/"):
        return True
    if re.search(r"(^|/)VideoPlaybackDetailsTest\.[^/]+$", path):
        return True
    return False


def show(rev, path):
    r = git("show", f"{rev}:{path}", check=False)
    return r.stdout if r.returncode == 0 else None


def mode_of(rev, path):
    r = git("ls-tree", rev, "--", path, check=False)
    out = r.stdout.decode().strip()
    return out.split()[0] if out else None


def write_file(path, data, mode=None):
    os.makedirs(os.path.dirname(path) or ".", exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)
    if mode == "100755":
        os.chmod(path, 0o755)


def read_ours(path):
    if os.path.isfile(path):
        with open(path, "rb") as f:
            return f.read()
    return None


def merge_three(ours, base, theirs):
    """返回 (merged_bytes, conflict_hunks)。"""
    with tempfile.TemporaryDirectory() as td:
        paths = []
        for name, data in (("ours", ours), ("base", base), ("theirs", theirs)):
            p = os.path.join(td, name)
            with open(p, "wb") as f:
                f.write(data)
            paths.append(p)
        r = subprocess.run(
            ["git", "merge-file", "-L", "ours", "-L", "base", "-L", "theirs",
             paths[0], paths[1], paths[2]],
            capture_output=True)
        with open(paths[0], "rb") as f:
            merged = f.read()
        hunks = merged.count(b"\n<<<<<<< ") + (1 if merged.startswith(b"<<<<<<< ") else 0)
        if r.returncode < 0:
            return None, 1
        return merged, hunks


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--baseline", required=True)
    ap.add_argument("--upstream", required=True)
    ap.add_argument("--report", required=True)
    args = ap.parse_args()

    for rev, label in ((args.baseline, "基线"), (args.upstream, "上游")):
        if git("cat-file", "-e", f"{rev}^{{commit}}", check=False).returncode != 0:
            with open(args.report, "w", encoding="utf-8") as f:
                f.write(f"{label}提交 {rev} 不可达（上游可能 force-push），需人工重定基线。\n")
            return 3

    raw = git("diff", "--name-status", "-M", "-z",
              args.baseline, args.upstream).stdout
    fields = raw.split(b"\x00")
    entries = []  # (status, old_path, new_path)
    i = 0
    while i < len(fields):
        status = fields[i].decode()
        if not status:
            break
        if status[0] in "RC":
            entries.append((status[0], fields[i + 1].decode(), fields[i + 2].decode()))
            i += 3
        else:
            entries.append((status[0], fields[i + 1].decode(), fields[i + 1].decode()))
            i += 2

    skipped, conflicts, applied = [], [], []
    product = [e for e in entries if not is_skipped(e[2]) and not is_skipped(e[1])]
    skipped = [e[2] for e in entries if e not in product]

    if len(product) > MAX_PRODUCT_FILES:
        with open(args.report, "w", encoding="utf-8") as f:
            f.write(f"熔断：产品文件 {len(product)} 个 > {MAX_PRODUCT_FILES}，"
                    "疑似上游大重构，转人工同步。\n")
        return 3

    for status, old_path, new_path in product:
        ours_path = transform_path(new_path)
        old_ours_path = transform_path(old_path)
        base_raw = show(args.baseline, old_path)
        base = transform_content(base_raw) if base_raw is not None else None
        theirs_raw = None if status == "D" else show(args.upstream, new_path)
        theirs = transform_content(theirs_raw) if theirs_raw is not None else None
        ours = read_ours(ours_path)

        if status == "D":
            if ours is None:
                continue
            if base is not None and ours == base:
                os.remove(ours_path)
                applied.append(f"删除 {ours_path}")
            else:
                conflicts.append(f"{ours_path}（上游删除、本地已改）")
            continue

        if status in "RC" and old_ours_path != ours_path:
            old_ours = read_ours(old_ours_path)
            if old_ours is not None:
                if base is not None and old_ours == base:
                    os.remove(old_ours_path)
                elif ours is None:
                    conflicts.append(f"{old_ours_path}（上游改名、本地已改旧文件）")

        if ours is None:
            if status == "M" and base is not None and theirs != base:
                conflicts.append(f"{ours_path}（本地已删、上游已改）")
            else:
                write_file(ours_path, theirs, mode_of(args.upstream, new_path))
                applied.append(f"新增 {ours_path}")
            continue
        if ours == theirs:
            continue
        if base is not None and ours == base:
            write_file(ours_path, theirs, mode_of(args.upstream, new_path))
            applied.append(f"更新 {ours_path}")
            continue
        if base is not None and theirs == base:
            continue
        merged, hunks = merge_three(ours, base or b"", theirs)
        if merged is None or hunks > 0:
            if merged is not None:
                write_file(ours_path, merged)
            note = f"{ours_path}（冲突 {hunks} 处）"
            if hunks > MAX_CONFLICT_HUNKS_PER_FILE:
                note += "，超熔断线"
            conflicts.append(note)
        else:
            write_file(ours_path, merged, mode_of(args.upstream, new_path))
            applied.append(f"合并 {ours_path}")

    lines = [
        f"上游范围：{args.baseline[:9]} → {args.upstream[:9]}",
        f"产品文件 {len(product)} 个，跳过 {len(skipped)} 个，冲突 {len(conflicts)} 个。",
    ]
    if skipped:
        lines += ["", "跳过（台账/沿用跳过决定）："] + [f"- {p}" for p in skipped]
    if conflicts:
        lines += ["", "冲突（转人工）："] + [f"- {p}" for p in conflicts]
    if applied:
        lines += ["", "已应用："] + [f"- {p}" for p in applied]
    with open(args.report, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print("\n".join(lines[:2]))
    return 3 if conflicts else 0


if __name__ == "__main__":
    sys.exit(main())
