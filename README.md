# AAMediaMate 

<div align="center">
    <img alt="LOGO" src="app\src\main\res\drawable\app_icon.png" width="200" height="200" />
</div>

[For README in English](README_en.md)

 **AAMediaMate (Android Auto Media Mate)** 是一款用于 Android Auto 的媒体桥接工具，可以将当前正在手机上播放的音乐信息同步到车载屏幕上，并支持基础的播放控制与可选的歌词同步功能。

本App主要功能与Readme由ChatGPT, Claude Code辅助编写，Logo由Gemini辅助生成。
---
## It's official now -- AAMediaMate is public available in [Google Play](https://play.google.com/store/apps/details?id=com.gululu.aamediamate&pcampaignid=web_share). Enjoy :)
---

## 📱 功能简介

- 🛰️ 桥接正在播放的音乐 App（无须 App 原生支持 Android Auto）
- ⏯️ 支持基础控制：播放、暂停、上一首、下一首
- 🎤 可选支持歌词显示，通过Android Auto的歌名显示滚动歌词
- 📱 手机端主界面支持管理歌词缓存、修改设置

---

## ⚠️ 使用说明与限制

### Tesla 浏览器显示（实验性）

在「设置 → Tesla 浏览器显示」手动开启，默认关闭。授予通知访问权限、开启手机热点，让车机连接热点后，在浏览器输入设置页显示的地址和六位配对码。页面显示手机音乐 App 的封面和大字滚动歌词，可调整字号、自动跟随、封面显示及歌词延迟。音频继续使用手机现有输出，例如蓝牙。

测试内网地址限制时，先关闭显示，开启「本地虚拟地址（实验）」，再开启显示并同意 Android VPN 授权。监听成功后会出现 `http://100.127.77.1:8765`（端口随设置变化）。让车机连接手机热点并输入完整 HTTP 地址；下方会显示 TCP、页面、配对、实时流到达阶段。它仅创建本机虚拟接口，路由限定到一个地址，不连接远程 VPN，不使用 DNS、证书或公网中转。同一时间只能使用一个 VPN；关闭分享或撤销授权会清理虚拟地址。系统重启不会自动启动。

这是绕过 RFC 1918 私网地址限制的实验实现，不能保证系统允许热点访问虚拟接口，也不能解决车机可能存在的 HTTPS 要求。「离线兼容地址」另行枚举手机已有的 CGNAT/CLAT 地址；没有适用接口时不会生成虚假入口。仅手机预览地址不能填到车机里。连接失败时可进入诊断日志，搜索 `Tesla` 查看监听接口、TCP 连接、页面、配对和事件流记录。

停止分享或重置配对会断开浏览器。配对码限时十分钟、单次使用，运行状态和配对凭证不会备份或自动恢复。此功能不依赖 Android Auto，也不会读取 Tesla 原生音乐播放器。实现范围和验收步骤见 [Tesla 方案](TESLA_SUPPORT_PLAN.md)。

- 本 App 的主要目标是**桥接未支持 Android Auto 的音乐 App**，如 QQ 音乐、网易云音乐、酷狗音乐等。  
  若某 App 原生已支持 Android Auto（如 YouTube Music），本App也可以实现控制及歌词显示，但需要先调整设置。

- 本 App 通过通知监听和媒体 Session 获取播放信息，请务必授权对应权限，否则将无法正常使用。
- **从APK安装本app需要在Android Auto中启用未知来源应用**
---
## 如何开启 Android Auto 的 Unknown Sources（未知来源）
### 1. 启用开发者模式
1. 打开 **Android Auto 应用**（在手机设置中搜索“Android Auto”）。
2. 滚动到页面最底部，找到 **版本号（Version）**。
3. 连续点击 **版本号 10 次**，直到屏幕提示 **“开发者模式已启用”**。

---

### 2. 进入开发者设置
1. 返回 **Android Auto 设置**主界面。
2. 点击右上角的 **三点菜单（⋮） → 开发者设置（Developer settings）**。

---

### 3. 打开 Unknown sources
1. 在开发者设置中找到 **“Unknown sources / 未知来源”** 选项。
2. 打开该开关。
3. 重启 Android Auto 应用。
---
## ⚠️ 安全提示

🚗 **不建议驾驶时使用歌词显示功能。**  
请在驻车或作为乘客时使用歌词功能，确保行车安全！

---

## ⚙️ 歌词设置

AAMediaMate 支持三个歌词源，可在「设置」页面单独启用/禁用并调整优先级。

### 1️⃣ LRCLib（默认）

免费开源的同步歌词数据库，无需任何配置，推荐设为默认。

---

### 2️⃣ Spotify (via [RapidAPI](https://rapidapi.com/nguyenmanhict-MuTUtGWD7K/api/spotify-web-api3))

**设置方法：**

1. 访问 [RapidAPI 页面](https://rapidapi.com/nguyenmanhict-MuTUtGWD7K/api/spotify-web-api3)
2. 注册或登录 RapidAPI 账号
3. 获取你的 `X-RapidAPI-Key`
4. 在 AAMediaMate 的 Spotify 歌词源设置中粘贴该 Key

**注意：** 免费额度有限

---

### 3️⃣ [LrcApi](https://github.com/HisAtri/LrcApi)

社区提供的开源歌词 API，中文歌词支持较好。
无需配置 API Key，但需要手动设置 API 地址。参阅 [LrcApi](https://github.com/HisAtri/LrcApi) 文档设置公开 API 或自己搭建服务器

如果自建服务器开启了鉴权，可在歌词源设置中填写 **Authorization Token**，Token 会直接作为 `Authorization` HTTP header 发送：
```
Authorization: <your-token>
```

---

## 🛠️ 使用方式

1. 下载 Release 页面的 APK 安装到手机
2. 授权通知监听权限（首次启动时会提示）
3. 打开 App 主界面，可查看当前桥接的媒体信息
4. 使用 Android Auto 车机端选择 AAMediaMate 作为媒体来源
5. 播放任意支持的音乐 App，AAMediaMate 将自动同步元数据与封面

---

## 📂 下载发布版 APK

请前往 [Releases 页面](https://github.com/gululu1235/AAMediaMate/releases) 下载最新版 APK  
（建议通过浏览器访问，确保已允许「安装未知来源的应用」）

---

## 📄 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源发布，欢迎二次开发与贡献。

---

## 🙏 鸣谢

- [ChatGPT](https://chatgpt.com/)
- [Gemini](https://gemini.google.com/app)
- [Spotify Lyrics via RapidAPI](https://rapidapi.com/nguyenmanhict-MuTUtGWD7K/api/spotify-web-api3)
- [LrcApi by @HisAtri](https://github.com/HisAtri/LrcApi)

---

## 📷 截图

### Android Auto效果
<div align="center">
<img src="screenshots/%5BCN%5DAndroidAuto_Player.png" alt="车机播放界面" width="600">
</div>

### 手机端主界面
<div align="center">
<img src="screenshots/%5BCN%5DMain.jpg" alt="主界面" width="400">
<img src="screenshots/%5BCN%5DSettings.jpg" alt="设置页面" width="400">
</div>

### 歌词管理
<div align="center">
<img src="screenshots/%5BCN%5DLyricsManager.jpg" alt="歌词管理器" width="400">
<img src="screenshots/%5BCN%5DLyricsEditor.jpg" alt="歌词编辑器" width="400">
</div>

---
欢迎反馈建议或提交 Issue！  
