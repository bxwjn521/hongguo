# 红果（hongguo）

红果多端单仓库，集中存放 NAS 端、TV 端、手机端，并为后续平板端预留目录。

## 目录结构

```text
hongguo/
├── nas/      # NAS 端：Node.js 服务 + 网页端（GPL-3.0）
├── tv/       # TV 端：Android TV 原生客户端
├── phone/    # 手机端：Android 原生客户端
└── tablet/   # 平板端：规划中，暂未实现
```

## 各端说明

### NAS 端 `nas/`

- 基于 GPL-3.0 协议，许可证见 [`nas/LICENSE`](nas/LICENSE)。
- 提供红果接口代理、网页播放器、账号同步与免安装在线更新。
- 启动与 Docker 部署说明见 [`nas/README.md`](nas/README.md)。

```bash
cd nas
npm install
npm start
```

或使用 Docker：

```bash
cd nas
docker compose up -d --build
```

### TV 端 `tv/`

- 原生 Android TV 客户端，连接 NAS 服务使用。
- 构建说明见 [`tv/README.md`](tv/README.md)。

```bash
cd tv
export ANDROID_HOME=/opt/android-sdk ANDROID_SDK_ROOT=/opt/android-sdk
gradle :app:assembleDebug
```

### 手机端 `phone/`

- 原生 Android 手机客户端，直连红果接口，支持离线下载、本地播放、横竖屏播放页等。
- 桌面快捷方式名称：`红果`。

```bash
cd phone
export ANDROID_HOME=/opt/android-sdk ANDROID_SDK_ROOT=/opt/android-sdk
gradle :app:assembleDebug
```

### 平板端 `tablet/`

预留目录，后续平板端代码放在此处。

## Release 约定

同一个仓库按端区分发布 tag，避免自动更新互相串用：

- TV 端：`tv-vX.Y.Z`（如 `tv-v0.3.5`）；历史 `vX.Y.Z` TV 发布仍保持兼容。
- NAS 端：`nas-vX.Y.Z`（如 `nas-v1.0.2`）。
- 手机端：后续使用 `phone-vX.Y.Z`。
- 平板端：后续使用 `tablet-vX.Y.Z`。

NAS 更新清单 `latest.json` 与 `latest.json.sig` 作为对应 `nas-vX.Y.Z` Release 的资产上传；TV 更新清单 `latest.json` 作为对应 `tv-vX.Y.Z` Release 的资产上传。

### 网页端下载清单 `downloads.json`

仓库根目录的 `downloads.json` 维护 TV / 手机 / 平板三端最新安装包信息（版本号、tag、apkUrl、sha256、更新说明、发布时间），NAS 网页端“软件下载”直接读取该文件生成固定下载地址与二维码，不依赖 GitHub Releases API。

每次发布三端新安装包后，同步更新对应端条目并推送：

```bash
python3 nas/tools/update_downloads.py \
  --platform phone --version 0.1.5 --tag phone-v0.1.5 --version-code 6 \
  --apk /path/to/Hongguo-Phone-v0.1.5.apk \
  --notes "更新说明" --publish
```

`--platform` 可选 `tv` / `phone` / `tablet`；脚本会读取远端最新的 `downloads.json` 作为基础，只更新指定端，保留其他端条目。
