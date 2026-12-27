#!/usr/bin/env python3
"""服务器端上游同步：累计树 diff 三方合并（与本地同步等价）。

base   = 包名变换后的基线版上游文件
theirs = 包名变换后的上游新版文件
ours   = 当前工作区文件（AI影视定制版）
逐文件 git merge-file。冲突/熔断时退出码 3 并写报告，不推 main。

简单冲突自动解（2026-12-27 用户批准）：仅限可证明安全的并集型冲突——
冲突块内每一行都是同一类单行声明（Java/Kotlin import、XML 资源条目、
Gradle 依赖行），且无同 key 不同值、无同名类碰撞、本地包 import 目标
文件存在时，取并集去重。任何一行不合规、或拿不准，整文件保持转人工。
自动解后仍由 upstream-sync-checks.sh 跑全部检查，不过照样不推。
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
            ["git", "merge-file", "--diff3", "-L", "ours", "-L", "base",
             "-L", "theirs", paths[0], paths[1], paths[2]],
            capture_output=True)
        with open(paths[0], "rb") as f:
            merged = f.read()
        hunks = merged.count(b"\n<<<<<<< ") + (1 if merged.startswith(b"<<<<<<< ") else 0)
        if r.returncode < 0:
            return None, 1
        return merged, hunks


IMPORT_RE = re.compile(
    r"^\s*import\s+(static\s+)?([\w.]+?)(\.\*)?\s*(?:as\s+(\w+))?;?\s*$")
RESOURCE_RE = re.compile(
    r'^\s*<(string|color|dimen|bool|integer|item|attr)\s+name="([\w.]+)"'
    r"[^>]*(?:/>|>.*</\1>)\s*$")
DEPENDENCY_RE = re.compile(
    r"^\s*(implementation|api|compileOnly|runtimeOnly|testImplementation|"
    r"androidTestImplementation|kapt|ksp|annotationProcessor)\s*\(?\s*"
    r"['\"]([\w.-]+:[\w.-]+):[^'\"]+['\"]\)?\s*$")
CATEGORY_EXTS = {
    "import": (".java", ".kt", ".kts"),
    "resource": (".xml",),
    "dependency": (".gradle", ".kts"),
}
# 生成类无源文件，import 存在性检查豁免
GENERATED_SEGMENTS = {"R", "BuildConfig", "BR"}


def classify_line(line):
    """返回 (类别, key, 附加信息)；不合规返回 None。空行类别为 blank。"""
    if not line.strip():
        return ("blank", None, None)
    m = IMPORT_RE.match(line)
    if m:
        static, fqcn, wildcard, alias = m.groups()
        simple = alias or fqcn.rsplit(".", 1)[-1]
        return ("import", (bool(static), fqcn, bool(wildcard), alias),
                (fqcn, simple, bool(wildcard)))
    m = RESOURCE_RE.match(line)
    if m:
        return ("resource", m.group(2), None)
    m = DEPENDENCY_RE.match(line)
    if m:
        return ("dependency", (m.group(1), m.group(2)), None)
    return None


def parse_conflicts(text):
    """拆成 [('text', lines) | ('conflict', ours, base, theirs)]；畸形返回 None。"""
    lines = text.split("\n")
    segments, buf = [], []
    i = 0
    while i < len(lines):
        if lines[i].startswith("<<<<<<< "):
            if buf:
                segments.append(("text", buf))
                buf = []
            ours, base, theirs = [], [], []
            i += 1
            while i < len(lines) and not lines[i].startswith("||||||| "):
                if lines[i].startswith(("<<<<<<< ", "=======", ">>>>>>> ")):
                    return None
                ours.append(lines[i])
                i += 1
            if i >= len(lines):
                return None
            i += 1
            while i < len(lines) and lines[i] != "=======":
                if lines[i].startswith(("<<<<<<< ", "||||||| ", ">>>>>>> ")):
                    return None
                base.append(lines[i])
                i += 1
            if i >= len(lines):
                return None
            i += 1
            while i < len(lines) and not lines[i].startswith(">>>>>>> "):
                if lines[i].startswith(("<<<<<<< ", "||||||| ", "=======")):
                    return None
                theirs.append(lines[i])
                i += 1
            if i >= len(lines):
                return None
            i += 1
            segments.append(("conflict", ours, base, theirs))
        elif lines[i].startswith(("||||||| ", ">>>>>>> ")) or lines[i] == "=======":
            return None
        else:
            buf.append(lines[i])
            i += 1
    if buf:
        segments.append(("text", buf))
    return segments


def _union_lines(ours, theirs):
    seen, out = set(), []
    for line in ours + theirs:
        if line.strip() and line.strip() not in seen:
            seen.add(line.strip())
            out.append(line)
    return out


def resolve_hunk(ours, base, theirs, path, context, import_exists):
    """可证明安全的并集冲突返回合并行列表，否则 None（转人工）。"""
    sides = {"ours": ours, "base": base, "theirs": theirs}
    classified = {}
    categories = set()
    for name, lines in sides.items():
        entries = []
        for line in lines:
            c = classify_line(line)
            if c is None:
                return None
            if c[0] != "blank":
                categories.add(c[0])
                entries.append((line, c))
        classified[name] = entries
    if len(categories) != 1:
        return None
    category = categories.pop()
    if not path.endswith(CATEGORY_EXTS[category]):
        return None
    # 同 key 不同行（同名资源不同值、同依赖不同版本等）转人工
    by_key = {}
    for entries in classified.values():
        for line, (_, key, _) in entries:
            if key in by_key and by_key[key] != line.strip():
                return None
            by_key[key] = line.strip()
    union = _union_lines(ours, theirs)
    if category == "import":
        ours_keys = {c[1] for _, c in classified["ours"]}
        theirs_keys = {c[1] for _, c in classified["theirs"]}
        simple_to_fqcn = dict(context["import_simples"])
        for line, (_, key, (fqcn, simple, wildcard)) in (
                classified["ours"] + classified["theirs"]):
            if wildcard and not (key in ours_keys and key in theirs_keys):
                return None  # 通配 import 只在一边出现，拿不准
            if simple_to_fqcn.get(simple, fqcn) != fqcn:
                return None  # 同名类不同包，合并后引用歧义
            simple_to_fqcn[simple] = fqcn
            if not import_exists(fqcn):
                return None  # 本地包 import 目标不存在（可能已被上游删除）
        union = [l for l in union
                 if l.strip() not in context["exact_lines"]]
        return sorted(union, key=lambda l: l.strip())
    if category == "resource":
        ours_keys = {c[1] for _, c in classified["ours"]}
        theirs_keys = {c[1] for _, c in classified["theirs"]}
        for line, (_, key, _) in classified["base"]:
            # 被一边删掉又被并集复活的条目若含 @ 引用，目标可能已删，转人工
            if (key not in ours_keys or key not in theirs_keys) and "@" in line:
                return None
        for line, (_, key, _) in classified["ours"] + classified["theirs"]:
            outside = context["resource_names"].get(key)
            if outside is not None and outside != line.strip():
                return None  # 与冲突块外已有同名条目重复定义
        return [l for l in union
                if context["resource_names"].get(
                    classify_line(l)[1]) != l.strip()]
    # dependency：同 key 不同版本已在上面拦下；与块外已有行去重
    return [l for l in union if l.strip() not in context["exact_lines"]]


def resolve_conflicts(text, path, import_exists):
    """整文件冲突全可自动解返回 (新文本, 处数)，否则 None。"""
    segments = parse_conflicts(text)
    if segments is None or not any(s[0] == "conflict" for s in segments):
        return None
    context = {"import_simples": {}, "resource_names": {},
               "exact_lines": set()}
    for seg in segments:
        if seg[0] != "text":
            continue
        for line in seg[1]:
            if line.strip():
                context["exact_lines"].add(line.strip())
            c = classify_line(line)
            if c is None:
                continue
            if c[0] == "import":
                fqcn, simple, _ = c[2]
                context["import_simples"].setdefault(simple, fqcn)
            elif c[0] == "resource":
                context["resource_names"].setdefault(c[1], line.strip())
    out, hunks = [], 0
    for seg in segments:
        if seg[0] == "text":
            out.extend(seg[1])
            continue
        merged = resolve_hunk(seg[1], seg[2], seg[3], path, context,
                               import_exists)
        if merged is None:
            return None
        out.extend(merged)
        hunks += 1
    return "\n".join(out), hunks


def make_import_exists():
    """本地包 import 目标文件存在性（生成类豁免；外部包不查）。"""
    files = None

    def exists(fqcn):
        nonlocal files
        prefix = "com.github.aiyingshi.osc.tv"
        if fqcn != prefix and not fqcn.startswith(prefix + "."):
            return True
        segments = fqcn.split(".")
        if segments[-1] in GENERATED_SEGMENTS or "databinding" in segments:
            return True
        if files is None:
            r = git("ls-files", "--cached", "--others",
                    "--exclude-standard", check=False)
            files = set(r.stdout.decode(errors="replace").splitlines())
        # 嵌套类 import 逐段缩短找外层类文件
        for end in range(len(segments), 4, -1):
            rel = "/".join(segments[:end])
            for ext in (".java", ".kt"):
                if any(f.endswith("/java/" + rel + ext) for f in files):
                    return True
        return False

    return exists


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

    skipped, conflicts, applied, pending, auto_resolved = [], [], [], [], []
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
            if merged is not None and hunks <= MAX_CONFLICT_HUNKS_PER_FILE:
                # 先记下，等全部文件落位后再试简单冲突自动解
                # （import 存在性检查需要本批新增/删除文件都已生效）
                pending.append((ours_path, merged, hunks,
                                mode_of(args.upstream, new_path)))
            else:
                note = f"{ours_path}（冲突 {hunks} 处）"
                if hunks > MAX_CONFLICT_HUNKS_PER_FILE:
                    note += "，超熔断线"
                conflicts.append(note)
        else:
            write_file(ours_path, merged, mode_of(args.upstream, new_path))
            applied.append(f"合并 {ours_path}")

    import_exists = make_import_exists()
    for ours_path, merged, hunks, mode in pending:
        resolved = None
        try:
            resolved = resolve_conflicts(merged.decode("utf-8"), ours_path,
                                         import_exists)
        except UnicodeDecodeError:
            resolved = None
        if resolved is not None:
            write_file(ours_path, resolved[0].encode("utf-8"), mode)
            auto_resolved.append(
                f"{ours_path}（{resolved[1]} 处并集自动解）")
            applied.append(f"合并 {ours_path}")
        else:
            conflicts.append(f"{ours_path}（冲突 {hunks} 处）")

    lines = [
        f"上游范围：{args.baseline[:9]} → {args.upstream[:9]}",
        f"产品文件 {len(product)} 个，跳过 {len(skipped)} 个，冲突 {len(conflicts)} 个。",
    ]
    if skipped:
        lines += ["", "跳过（台账/沿用跳过决定）："] + [f"- {p}" for p in skipped]
    if auto_resolved:
        lines += ["", "简单冲突自动解（并集）："] + \
            [f"- {p}" for p in auto_resolved]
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
