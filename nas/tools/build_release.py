#!/usr/bin/env python3
"""构建并发布红果短剧 NAS 在线更新 Release（免安装更新应用代码）。

用法示例:
  python3 tools/build_release.py \
    --version 1.0.1 \
    --key /path/to/private_ed25519.pem \
    --out /tmp/opencode/hongguo-dist \
    --changelog "更新说明" \
    --publish

更新包只包含 src/ 和 package.json，不包含 node_modules、数据目录和缓存。
"""
import argparse
import hashlib
import io
import json
import os
import re
import subprocess
import sys
import tarfile
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPO_SLUG_DEFAULT = "bxwjn521/hongguo"
PROJECT_ID = "hongguo"
ARCHES = ("x86_64", "aarch64")


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def add_bytes(tf, arcname, data, mode=0o644):
    ti = tarfile.TarInfo(arcname)
    ti.size = len(data)
    ti.mode = mode
    ti.uid = ti.gid = 0
    ti.uname = ti.gname = "root"
    ti.mtime = int(time.time())
    tf.addfile(ti, io.BytesIO(data))


def add_file(tf, src, arcname):
    src = Path(src)
    ti = tf.gettarinfo(str(src), arcname=arcname)
    ti.uid = ti.gid = 0
    ti.uname = ti.gname = "root"
    mode = os.stat(src).st_mode & 0o777
    ti.mode = 0o755 if mode & 0o111 else 0o644
    ti.mtime = int(time.time())
    with open(src, "rb") as f:
        tf.addfile(ti, f)


def build_core_tar(src_root, out_path, version):
    src_root = Path(src_root)
    pkg_path = src_root / "package.json"
    if not pkg_path.exists():
        raise RuntimeError("缺少 package.json")
    pkg = json.loads(pkg_path.read_text(encoding="utf-8"))
    pkg["version"] = version
    pkg_bytes = (json.dumps(pkg, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    src_dir = src_root / "src"
    if not src_dir.is_dir():
        raise RuntimeError(f"缺少源码目录: {src_dir}")
    with tarfile.open(out_path, "w:gz", compresslevel=9) as tf:
        add_bytes(tf, "package.json", pkg_bytes)
        ti = tarfile.TarInfo("src")
        ti.type = tarfile.DIRTYPE
        ti.mode = 0o755
        ti.uid = ti.gid = 0
        ti.uname = ti.gname = "root"
        tf.addfile(ti)
        for dirpath, dirnames, filenames in os.walk(src_dir):
            dirnames[:] = sorted([d for d in dirnames if d not in ("__pycache__", ".git")])
            rel_dir = Path(dirpath).relative_to(src_root).as_posix()
            if rel_dir != "src":
                dti = tarfile.TarInfo(rel_dir)
                dti.type = tarfile.DIRTYPE
                dti.mode = 0o755
                dti.uid = dti.gid = 0
                dti.uname = dti.gname = "root"
                dti.mtime = int(time.time())
                tf.addfile(dti)
            for fn in sorted(filenames):
                if fn.endswith((".pyc", ".map")) or fn == ".DS_Store":
                    continue
                full = Path(dirpath) / fn
                rel_full = full.relative_to(src_root).as_posix()
                add_file(tf, full, rel_full)
    return out_path


def sign_manifest(manifest_path, sig_path, key_path):
    r = subprocess.run(
        ["openssl", "pkeyutl", "-sign", "-inkey", str(key_path), "-rawin",
         "-in", str(manifest_path), "-out", str(sig_path) + ".bin"],
        capture_output=True, text=True, timeout=60,
    )
    if r.returncode != 0:
        raise RuntimeError(f"签名失败: {r.stderr}")
    raw = Path(str(sig_path) + ".bin").read_bytes()
    Path(str(sig_path) + ".bin").unlink()
    if len(raw) != 64:
        raise RuntimeError("签名长度异常")
    Path(sig_path).write_text(raw.hex() + "\n", encoding="utf-8")


def read_token():
    tok = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if tok:
        return tok.strip()
    hosts = Path("/root/.config/gh/hosts.yml")
    if hosts.exists():
        m = re.search(r"oauth_token:\s*(\S+)", hosts.read_text(encoding="utf-8"))
        if m:
            return m.group(1).strip()
    raise RuntimeError("未找到 GitHub Token")


def api(token, method, path, data=None, timeout=60, raw_body=None, content_type="application/json"):
    body = raw_body if raw_body is not None else (json.dumps(data).encode() if data is not None else None)
    req = urllib.request.Request(
        "https://api.github.com" + path,
        data=body,
        method=method,
        headers={
            "Authorization": "Bearer " + token,
            "Accept": "application/vnd.github+json",
            "User-Agent": "hongguo-nas-release",
            "Content-Type": content_type,
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            raw = r.read().decode()
            return r.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        try:
            return e.code, json.loads(raw) if raw else {}
        except Exception:
            return e.code, {"message": raw}


def publish_release(repo, token, tag, name, body, files):
    code, release = api(token, "GET", f"/repos/{repo}/releases/tags/{tag}")
    if code == 200 and release.get("id"):
        rel = release
        print(f"复用已有 Release: {tag}")
    else:
        code, rel = api(token, "POST", f"/repos/{repo}/releases", {
            "tag_name": tag,
            "name": name,
            "body": body,
            "draft": False,
            "prerelease": False,
        })
        if code not in (200, 201):
            raise RuntimeError(f"创建 Release 失败: HTTP {code} {rel}")
        print(f"创建 Release: {tag}")
    rel_id = rel["id"]
    existing = {a.get("name"): a for a in rel.get("assets", []) if isinstance(a, dict)}
    upload_base = "https://uploads.github.com"
    for fp in files:
        fp = Path(fp)
        if fp.name in existing:
            asset_id = existing[fp.name]["id"]
            api(token, "DELETE", f"/repos/{repo}/releases/assets/{asset_id}")
        data = fp.read_bytes()
        u = f"{upload_base}/repos/{repo}/releases/{rel_id}/assets?name={urllib.request.quote(fp.name)}"
        req = urllib.request.Request(
            u, data=data, method="POST",
            headers={
                "Authorization": "Bearer " + token,
                "Accept": "application/vnd.github+json",
                "User-Agent": "hongguo-nas-release",
                "Content-Type": "application/octet-stream",
                "Content-Length": str(len(data)),
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=180) as r:
                out = json.loads(r.read().decode() or "{}")
                print(f"  上传成功: {fp.name} ({len(data)} bytes)")
        except urllib.error.HTTPError as e:
            raise RuntimeError(f"上传 {fp.name} 失败: HTTP {e.code} {e.read().decode()[:300]}")
    code, rel = api(token, "GET", f"/repos/{repo}/releases/tags/{tag}")
    return rel


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", default=json.loads((ROOT / "package.json").read_text(encoding="utf-8")).get("version", "1.0.0"))
    ap.add_argument("--key", default=os.environ.get("XIAOBU_SIGN_KEY", "/vol1/1000/Docker/小龙虾工作区/.secrets/xiaobu_update_ed25519.pem"))
    ap.add_argument("--out", required=True)
    ap.add_argument("--changelog", default="")
    ap.add_argument("--min-version", default="1.0.0")
    ap.add_argument("--repo", default=REPO_SLUG_DEFAULT)
    ap.add_argument("--tag", default="")
    ap.add_argument("--publish", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()
    version = args.version.lstrip("v")
    if not re.match(r"^\d+\.\d+\.\d+$", version):
        raise RuntimeError("版本号必须为 x.y.z")
    if not Path(args.key).exists():
        raise RuntimeError(f"找不到签名私钥: {args.key}")
    # 单仓库内按端区分 tag，NAS 端使用 nas-vX.Y.Z，避免与 TV 端 tv-vX.Y.Z 冲突
    tag = args.tag.lstrip("/") if getattr(args, "tag", "") else "nas-v" + version
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    print(f"构建红果短剧 NAS {version} -> {out}")
    core_name = f"Hongguo-NAS-Server-core-{version}.tar.gz"
    core_fp = out / core_name
    build_core_tar(ROOT, core_fp, version)
    published_at = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    base_url = f"https://github.com/{args.repo}/releases/download/{urllib.request.quote(tag)}"
    core_meta = {
        "url": f"{base_url}/{urllib.request.quote(core_name)}",
        "sha256": sha256_file(core_fp),
        "size": core_fp.stat().st_size,
    }
    manifest = {
        "schema": 1,
        "release": tag,
        "published_at": published_at,
        "changelog": args.changelog,
        "projects": {
            PROJECT_ID: {
                "version": version,
                "min_version": args.min_version,
                "full_required": False,
                "published_at": published_at,
                "changelog": args.changelog,
                "core": {arch: dict(core_meta) for arch in ARCHES},
            }
        },
    }
    manifest_name = "Hongguo-NAS-Server-update.json"
    manifest_path = out / manifest_name
    manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    sig_path = out / (manifest_name + ".sig")
    sign_manifest(manifest_path, sig_path, args.key)
    files = [core_fp, manifest_path, sig_path]
    for f in files:
        print(f"  {f.name}  {f.stat().st_size} bytes  sha256={sha256_file(f)[:16]}...")
    if args.publish and not args.dry_run:
        token = read_token()
        rel = publish_release(args.repo, token, tag, f"红果 NAS服务端 v{version}", args.changelog or f"v{version}", files)
        print(f"Release 发布完成: {rel.get('html_url') or tag}")
    else:
        print("未发布")


if __name__ == "__main__":
    main()
