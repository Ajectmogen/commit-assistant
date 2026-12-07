#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""commitcraft 的 git 侧客户端。

用法（都在仓库根目录下执行）：

  python tools/commitcraft.py suggest         # 只看建议，不改动仓库
  python tools/commitcraft.py commit          # 生成并直接提交，跳过编辑器
  python tools/commitcraft.py install [仓库]  # 装 prepare-commit-msg 钩子（可带仓库路径）
  python tools/commitcraft.py uninstall       # 卸载钩子
  # 以及作为 prepare-commit-msg 钩子被 git 自动调用：
  python tools/commitcraft.py hook <msgfile> [source]

环境变量 COMMITCRAFT_URL 可覆盖服务地址，默认 http://localhost:8099/api/commit。
"""

import json
import os
import subprocess
import sys
import urllib.request

API = os.environ.get("COMMITCRAFT_URL", "http://localhost:8099/api/commit")
TIMEOUT = float(os.environ.get("COMMITCRAFT_TIMEOUT", "90"))


def git(*args):
    """跑一条 git 命令，返回 stdout（UTF-8）。"""
    out = subprocess.run(
        ["git", *args],
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        env=dict(os.environ, GIT_PAGER="cat"),
    )
    if out.returncode != 0:
        raise SystemExit("[commitcraft] git %s 失败：%s" % (" ".join(args), out.stderr.decode("utf-8", "replace").strip()))
    return out.stdout.decode("utf-8", "replace")


def staged_diff():
    """暂存区相对上次提交的改动，也就是你马上要提交出去的东西。"""
    return git("diff", "--cached", "--no-color", "--no-ext-diff")


def ask_model(diff):
    """把 diff 发给本地服务，拿回一条提交信息。失败返回 None，钩子不能因此让提交失败。"""
    payload = json.dumps({"diff": diff}).encode("utf-8")
    req = urllib.request.Request(API, data=payload, headers={"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=TIMEOUT) as resp:
            data = json.loads(resp.read().decode("utf-8"))
    except Exception as exc:  # 服务没起 / 模型没装 / 超时
        print("[commitcraft] 跳过（%s）" % exc, file=sys.stderr)
        return None
    message = (data.get("message") or "").strip()
    if message:
        print(
            "[commitcraft] %s  | valid=%s model=%s %dms%s"
            % (
                message,
                data.get("valid"),
                data.get("model"),
                data.get("elapsedMs", 0),
                " (缓存)" if data.get("fromCache") else "",
            ),
            file=sys.stderr,
        )
    return message or None


def cmd_suggest():
    diff = staged_diff()
    if not diff.strip():
        print("[commitcraft] 暂存区没有改动，先 git add")
        return 1
    message = ask_model(diff)
    if not message:
        return 1
    print(message)
    return 0


def cmd_commit():
    diff = staged_diff()
    if not diff.strip():
        print("[commitcraft] 暂存区没有改动，先 git add")
        return 1
    message = ask_model(diff)
    if not message:
        return 1
    # -F 从文件读入，避免命令行引号/换行/中文转义问题
    path = os.path.join(git("rev-parse", "--git-dir").strip(), "COMMITCRAFT_MSG")
    with open(path, "w", encoding="utf-8") as fh:
        fh.write(message + "\n")
    try:
        out = subprocess.run(
            ["git", "commit", "-F", path],
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
        )
        sys.stdout.write(out.stdout.decode("utf-8", "replace"))
        sys.stderr.write(out.stderr.decode("utf-8", "replace"))
        return out.returncode
    finally:
        if os.path.exists(path):
            os.remove(path)


def has_user_content(msg_file):
    """git 会先写好注释模板，所以不能只看文件大小。"""
    if not os.path.exists(msg_file):
        return False
    with open(msg_file, encoding="utf-8", errors="replace") as fh:
        for line in fh:
            stripped = line.strip()
            if stripped and not stripped.startswith("#"):
                return True
    return False


def cmd_hook(msg_file, source):
    """prepare-commit-msg 钩子：只在用户没自己写信息时填充。"""
    # message=用户用了 -m；merge/squash=合并场景；commit=--amend -c，都不该覆盖
    if source in ("message", "merge", "squash", "commit"):
        return 0
    if has_user_content(msg_file):
        return 0
    diff = staged_diff()
    if not diff.strip():
        return 0
    message = ask_model(diff)
    if not message:
        return 0
    # 保留 git 原有的注释模板，把生成的草稿放在最上面
    comments = []
    if os.path.exists(msg_file):
        with open(msg_file, encoding="utf-8", errors="replace") as fh:
            comments = [line.rstrip("\n") for line in fh if line.strip().startswith("#")]
    with open(msg_file, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(message + "\n\n")
        for line in comments:
            fh.write(line + "\n")
        fh.write("# 由 commitcraft 生成，改完保存即可；想丢弃就清空本文件\n")
    return 0


HOOK_STUB = """#!/bin/sh
# commitcraft: git 提交时自动生成提交信息，删除本文件即可卸载
exec "%s" "%s" hook "$@"
"""


def cmd_install(repo=None):
    """把 prepare-commit-msg 钩子写进仓库的 .git/hooks/。可传仓库路径，默认当前目录。"""
    if repo:
        os.chdir(repo)
    git_dir = git("rev-parse", "--git-dir").strip()
    hooks = os.path.join(git_dir, "hooks")
    os.makedirs(hooks, exist_ok=True)
    script = os.path.abspath(__file__)
    stub_path = os.path.join(hooks, "prepare-commit-msg")
    with open(stub_path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write(HOOK_STUB % (sys.executable, script))
    print("[commitcraft] 已安装钩子：%s" % os.path.abspath(stub_path))
    print("[commitcraft] python：%s" % sys.executable)
    print("[commitcraft] 下一步：改一个文件 → git add → 执行不带 -m 的 git commit，编辑器里就已经有草稿了")
    return 0


def cmd_uninstall():
    git_dir = git("rev-parse", "--git-dir").strip()
    stub_path = os.path.join(git_dir, "hooks", "prepare-commit-msg")
    if os.path.exists(stub_path):
        os.remove(stub_path)
        print("[commitcraft] 已卸载：%s" % stub_path)
    else:
        print("[commitcraft] 本仓库没有装钩子")
    return 0


def main(argv):
    if len(argv) < 2:
        print(__doc__)
        return 1
    command = argv[1]
    if command == "suggest":
        return cmd_suggest()
    if command == "commit":
        return cmd_commit()
    if command == "install":
        return cmd_install(argv[2] if len(argv) > 2 else None)
    if command == "uninstall":
        return cmd_uninstall()
    if command == "hook":
        return cmd_hook(argv[2], argv[3] if len(argv) > 3 else "")
    print(__doc__)
    return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))