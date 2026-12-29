# 小布短剧 TV（Android 原生 Kotlin 原型）

> 本目录是单仓库 [`bxwjn521/hongguo`](https://github.com/bxwjn521/hongguo) 的 TV 端，TV 发布 tag 使用 `tv-vX.Y.Z`。

原生 Android TV 客户端第一版，连接 NAS 上的 `hongguo-nas` 服务，不使用 WebView。

## 当前已实现

- 启动先连接 NAS：地址 + 端口输入弹窗，各带清空按钮，自动拼接 `http://地址:端口`
- 连接测试：`GET /api/system/version`，成功保存并进入首页，失败留在弹窗提示
- 下次启动自动使用已保存地址连接，失败回到弹窗修改
- 顶栏：登录入口 / 我的-榜单-筛选-真人-AI-推荐 / 搜索 / 设置（参考网页端）
- 推荐、真人、AI：`/api/catalog` 海报墙，支持官方角标、集数、续播角标和分页加载
- 我的：历史 / 预约 / 收藏子标签（历史、收藏本地未登录数据；预约后续接入账号）
- 榜单：官方分类、榜单、频道切换 + 海报墙
- 筛选：体裁切换 + 筛选结果海报墙
- 搜索：关键词搜索页
- 详情页：封面、简介、标签、选集、立即播放
- 播放页：Media3 ExoPlayer 通过 NAS `/api/stream/:vid` 播放
- 遥控器焦点：方向键移动、焦点框高亮、确认键进入、返回键返回

## 未完成 / 后续迭代

- 红果账号登录、预约列表、云端收藏/历史同步
- 完整筛选条件（所有筛选维度）
- 演员榜/角色榜/演员弹窗
- 剧集自动播放流（真人/AI/推荐全屏自动播放）
- 弹幕与评论
- 设置页完整功能（解码方式、清晰度、版本更新）
- TV Leanback banner / 发布签名与正式包

## 构建

```bash
cd tv
export ANDROID_HOME=/opt/android-sdk ANDROID_SDK_ROOT=/opt/android-sdk
GRADLE=$(find /root/.gradle/wrapper/dists/gradle-9.3.1-bin -type f -path '*/bin/gradle' | head -1)
"$GRADLE" :app:assembleDebug
```

APK 输出：`app/build/outputs/apk/debug/app-debug.apk`

## 调试设备

- ADB：`192.168.1.230:5555`（MuMu 安卓模拟器，Android 12，x86_64，1920×1080 横屏）
- NAS 服务：`http://192.168.1.2:8898`
