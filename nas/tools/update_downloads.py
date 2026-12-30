#!/usr/bin/env python3
"""更新仓库根目录 downloads.json 中某一端（TV / 手机 / 平板）的最新安装包信息。

downloads.json 是网页端“软件下载”数据源：NAS 直接读取该静态文件生成下载地址和二维码，
不依赖 GitHub Releases API，因此不会受到匿名 API 限流影响。

用法示例:
  python3 nas/tools/update_downloads.py \
    --platform phone --version 0.1.5 --tag phone-v0.1.5 --version-code 6 \
    --apk /path/Hongguo-Phone-v0.1.5.apk \
    --notes "更新说明" --publish

约定:
- 默认先从 GitHub raw / jsDelivr 读取最新 downloads.json 作为基础，只更新指定端的条目，
  保留其他端最新版本；远端读取失败时退回本地仓库文件。
- --publish 时自动执行 git add/commit/push（仅提交 downloads.json）；
  不加 --publish 只更新本地文件，方便检查后再提交。
"""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import quote

REPO_SLUG = "bxwjn521/hongguo"
PLATFORMS = ("tv", "phone", "tablet")
LABELS = {"tv": "TV端", "phone": "手机端", "tablet": "平板端"}
DEFAULT_APK_PREFIX = {"tv": "Hongguo-TV-v", "phone": "Hongguo-Phone-v", "tablet": "Hongguo-Tablet-v"}
MANIFEST_RELATIVE = "downloads.json"
ROOT_DEFAULT = Path(__file__).resolve().parents[2]
MANIFEST_URLS = [
    f"https://raw.githubusercontent.com/{REPO_SLUG}/main/{MANIFEST_RELATIVE}",
    f"https://cdn.jsdelivr.net/gh/{REPO_SLUG}@main/{MANIFEST_RELATIVE}",
    f"https://fastly.jsdelivr.net/gh/{REPO_SLUG}@main/{MANIFEST_RELATIVE}",
]


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def load_base(manifest_path: Path, manifest_urls):
    if manifest_urls:
        for url in manifest_urls:
            try:
                req = urllib.request.Request(
                    f"{url}?t={int(time.time() * 1000)}",
                    headers={"User-Agent": "hongguo-downloads-updater", "Cache-Control": "no-cache"},
                )
                with urllib.request.urlopen(req, timeout=15) as response:
                    data = json.loads(response.read().decode("utf-8"))
                if isinstance(data, dict) and isinstance(data.get("platforms"), dict):
                    return data
            except Exception as error:  # noqa: BLE001
                print(f"提示: 远端基础清单读取失败（{url}）: {error}", file=sys.stderr)
    if manifest_path.exists():
        try:
            data = json.loads(manifest_path.read_text(encoding="utf-8"))
            if isinstance(data, dict) and isinstance(data.get("platforms"), dict):
                return data
        except Exception as error:  # noqa: BLE001
            print(f"提示: 本地 downloads.json 读取失败: {error}", file=sys.stderr)
    return {"schema": 1, "updatedAt": "", "platforms": {}}


def run_git(root: Path, args):
    env = dict(os.environ)
    env.setdefault("HOME", "/root")
    env.setdefault("GIT_TERMINAL_PROMPT", "0")
    return subprocess.run(["git", "-C", str(root)] + args, env=env, text=True, capture_output=True)


def main():
    parser = argparse.ArgumentParser(description="更新仓库根目录 downloads.json 中某一端的最新安装包")
    parser.add_argument("--platform", required=True, choices=PLATFORMS)
    parser.add_argument("--version", required=True, help="版本号，例如 0.1.5")
    parser.add_argument("--tag", default="", help="Release tag，默认 {platform}-v{version}")
    parser.add_argument("--version-code", type=int, default=0)
    parser.add_argument("--apk", default="", help="APK 文件路径（用于计算 sha256 与文件名）")
    parser.add_argument("--apk-name", default="", help="APK 资产文件名，默认取 --apk 文件名或 Hongguo-{端}-v{version}.apk")
    parser.add_argument("--sha256", default="", help="APK SHA-256（不传 --apk 时可手动指定）")
    parser.add_argument("--notes", default="", help="更新说明")
    parser.add_argument("--published-at", default="", help="发布时间（UTC），默认当前时间")
    parser.add_argument("--repo", default=REPO_SLUG)
    parser.add_argument("--root", default=str(ROOT_DEFAULT), help="仓库根目录")
    parser.add_argument("--manifest", default="", help="downloads.json 路径，默认 {root}/downloads.json")
    parser.add_argument("--offline", action="store_true", help="不从远端读取基础清单，仅使用本地 downloads.json")
    parser.add_argument("--publish", action="store_true", help="提交并推送 downloads.json（git add/commit/push）")
    parser.add_argument("--dry-run", action="store_true", help="只打印结果，不写入文件")
    args = parser.parse_args()

    version = args.version.strip().lstrip("v")
    if not re.match(r"^\d+\.\d+\.\d+$", version):
        raise SystemExit("版本号必须为 x.y.z")
    platform = args.platform
    tag = args.tag.strip() or f"{platform}-v{version}"
    root = Path(args.root).resolve()
    manifest_path = Path(args.manifest).resolve() if args.manifest else root / MANIFEST_RELATIVE

    apk_path = Path(args.apk).resolve() if args.apk else None
    apk_name = args.apk_name.strip() or (apk_path.name if apk_path else f"{DEFAULT_APK_PREFIX[platform]}{version}.apk")
    sha256 = args.sha256.strip()
    if apk_path:
        if not apk_path.is_file():
            raise SystemExit(f"找不到 APK 文件: {apk_path}")
        if not sha256:
            sha256 = sha256_file(apk_path)
    if not sha256:
        raise SystemExit("需要提供 --apk 或 --sha256")

    manifest_urls = [] if args.offline else MANIFEST_URLS
    base = load_base(manifest_path, manifest_urls)
    platforms = base.get("platforms") if isinstance(base.get("platforms"), dict) else {}
    published_at = args.published_at.strip() or datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    apk_url = f"https://github.com/{args.repo}/releases/download/{quote(tag)}/{quote(apk_name)}"
    platforms[platform] = {
        "label": LABELS[platform],
        "version": version,
        "versionCode": int(args.version_code),
        "tag": tag,
        "apkName": apk_name,
        "apkUrl": apk_url,
        "sha256": sha256,
        "notes": args.notes,
        "publishedAt": published_at,
    }
    ordered_platforms = {key: platforms[key] for key in PLATFORMS if key in platforms}
    for key, value in platforms.items():
        if key not in ordered_platforms:
            ordered_platforms[key] = value
    manifest = {
        "schema": 1,
        "updatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "platforms": ordered_platforms,
    }
    text = json.dumps(manifest, ensure_ascii=False, indent=2) + "\n"
    if args.dry_run:
        print(text)
        return
    manifest_path.parent.mkdir(parents=True, exist_ok=True)
    manifest_path.write_text(text, encoding="utf-8")
    print(f"已更新 {manifest_path}: {platform} v{version} ({apk_name})")
    if args.publish:
        rel_path = str(manifest_path.relative_to(root)) if manifest_path.is_relative_to(root) else str(manifest_path)
        added = run_git(root, ["add", rel_path])
        if added.returncode != 0:
            raise SystemExit(f"git add 失败: {added.stderr.strip()}")
        committed = run_git(root, ["commit", "-m", f"下载清单：更新{LABELS[platform]}最新安装包 v{version}"])
        if committed.returncode != 0:
            if "nothing to commit" in (committed.stdout + committed.stderr):
                print("downloads.json 没有变化，无需提交")
                return
            raise SystemExit(f"git commit 失败: {committed.stderr.strip() or committed.stdout.strip()}")
        pushed = run_git(root, ["push", "origin", "main"])
        if pushed.returncode != 0:
            raise SystemExit(f"git push 失败: {pushed.stderr.strip() or pushed.stdout.strip()}")
        print("已提交并推送 downloads.json")


if __name__ == "__main__":
    main()
