#!/usr/bin/env python3
"""upstream_sync 简单冲突自动解自测：python3 .github/scripts/test_upstream_sync.py"""
import importlib.util
import os
import unittest

_spec = importlib.util.spec_from_file_location(
    "upstream_sync",
    os.path.join(os.path.dirname(os.path.abspath(__file__)), "upstream_sync.py"))
sync = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(sync)

EXISTS = lambda fqcn: True
MISSING_LOCAL = lambda fqcn: not fqcn.startswith("com.github.aiyingshi")


def conflict(ours, base, theirs):
    return ("<<<<<<< ours\n" + ours + "||||||| base\n" + base +
            "=======\n" + theirs + ">>>>>>> theirs\n")


class ImportUnionTest(unittest.TestCase):
    PATH = "app/src/main/java/com/github/aiyingshi/osc/tv/Foo.java"

    def test_union_dedupe(self):
        text = conflict(
            "import com.github.aiyingshi.osc.tv.ui.dialog.LightDialog;\n"
            "import com.github.aiyingshi.osc.tv.ui.dialog.TmdbSourceDialog;\n",
            "import com.github.aiyingshi.osc.tv.ui.dialog.LightDialog;\n",
            "import com.github.aiyingshi.osc.tv.ui.dialog.RatingApiKeyDialog;\n"
            "import com.github.aiyingshi.osc.tv.ui.dialog.TmdbSourceDialog;\n")
        resolved = sync.resolve_conflicts(text, self.PATH, EXISTS)
        self.assertIsNotNone(resolved)
        out, hunks = resolved
        self.assertEqual(hunks, 1)
        for name in ("LightDialog", "RatingApiKeyDialog", "TmdbSourceDialog"):
            self.assertEqual(out.count(name), 1, name)
        self.assertNotIn("<<<<<<<", out)

    def test_same_simple_name_different_package_manual(self):
        text = conflict(
            "import com.github.aiyingshi.osc.tv.a.Foo;\n", "",
            "import com.github.aiyingshi.osc.tv.b.Foo;\n")
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_collision_with_context_import_manual(self):
        text = ("import com.github.aiyingshi.osc.tv.a.Foo;\n" + conflict(
            "import java.util.List;\n", "",
            "import com.github.aiyingshi.osc.tv.b.Foo;\n"))
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_wildcard_one_side_manual(self):
        text = conflict(
            "import java.util.*;\n", "",
            "import java.util.List;\n")
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_missing_local_class_manual(self):
        text = conflict(
            "import com.github.aiyingshi.osc.tv.gone.Deleted;\n",
            "import com.github.aiyingshi.osc.tv.gone.Deleted;\n",
            "import java.util.List;\n")
        self.assertIsNone(
            sync.resolve_conflicts(text, self.PATH, MISSING_LOCAL))

    def test_duplicate_with_context_import_deduped(self):
        text = ("import com.github.aiyingshi.osc.tv.ui.dialog.TmdbSourceDialog;\n"
                + conflict(
                    "import com.github.aiyingshi.osc.tv.ui.dialog.LightDialog;\n",
                    "",
                    "import com.github.aiyingshi.osc.tv.ui.dialog.TmdbSourceDialog;\n"))
        resolved = sync.resolve_conflicts(text, self.PATH, EXISTS)
        self.assertIsNotNone(resolved)
        self.assertEqual(resolved[0].count("TmdbSourceDialog"), 1)

    def test_code_line_manual(self):
        text = conflict(
            "    private static final int VERSION = 51;\n",
            "    private static final int VERSION = 50;\n",
            "    private static final int VERSION = 52;\n")
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))


class ResourceUnionTest(unittest.TestCase):
    PATH = "app/src/main/res/values/strings.xml"

    def test_union(self):
        text = conflict(
            '    <string name="back_to_top">回到顶部</string>\n'
            '    <string name="nav_fold_show">显示底栏</string>\n',
            "",
            '    <string name="backup_delete_fail">删除备份失败</string>\n')
        resolved = sync.resolve_conflicts(text, self.PATH, EXISTS)
        self.assertIsNotNone(resolved)
        out, _ = resolved
        for name in ("back_to_top", "nav_fold_show", "backup_delete_fail"):
            self.assertEqual(out.count(name), 1, name)

    def test_same_name_different_value_manual(self):
        text = conflict(
            '    <string name="app_name">AI影视</string>\n',
            '    <string name="app_name">墨影视</string>\n',
            '    <string name="app_name">WebHTV</string>\n')
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_duplicate_outside_hunk_manual(self):
        text = ('    <string name="dup">旧</string>\n' + conflict(
            '    <string name="a">甲</string>\n', "",
            '    <string name="dup">新</string>\n'))
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_resurrected_with_reference_manual(self):
        text = conflict(
            '    <string name="alias">@string/target</string>\n',
            '    <string name="alias">@string/target</string>\n',
            '    <string name="other">乙</string>\n')
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_multiline_entry_manual(self):
        text = conflict(
            '    <string name="long">第一行\n', "",
            '    <string name="x">丙</string>\n')
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))


class DependencyUnionTest(unittest.TestCase):
    PATH = "app/build.gradle"

    def test_union(self):
        text = conflict(
            "    implementation 'com.squareup.okhttp3:okhttp:4.12.0'\n", "",
            "    implementation 'com.google.code.gson:gson:2.11.0'\n")
        self.assertIsNotNone(sync.resolve_conflicts(text, self.PATH, EXISTS))

    def test_same_artifact_different_version_manual(self):
        text = conflict(
            "    implementation 'com.squareup.okhttp3:okhttp:4.12.0'\n",
            "    implementation 'com.squareup.okhttp3:okhttp:4.11.0'\n",
            "    implementation 'com.squareup.okhttp3:okhttp:5.0.0'\n")
        self.assertIsNone(sync.resolve_conflicts(text, self.PATH, EXISTS))


class WholeFileTest(unittest.TestCase):
    def test_one_bad_hunk_whole_file_manual(self):
        good = conflict("import java.util.List;\n", "",
                        "import java.util.Map;\n")
        bad = conflict("    int a = 1;\n", "    int a = 0;\n",
                       "    int a = 2;\n")
        self.assertIsNone(sync.resolve_conflicts(
            good + bad, "Foo.java", EXISTS))

    def test_no_conflict_returns_none(self):
        self.assertIsNone(sync.resolve_conflicts(
            "import java.util.List;\n", "Foo.java", EXISTS))

    def test_malformed_markers_manual(self):
        self.assertIsNone(sync.resolve_conflicts(
            "<<<<<<< ours\nimport java.util.List;\n", "Foo.java", EXISTS))


if __name__ == "__main__":
    unittest.main(verbosity=2)
