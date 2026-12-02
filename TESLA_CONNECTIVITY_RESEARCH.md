# Tesla 浏览器本地连接调研

## 2026-11-07：OpenWrt DNAT 实车进展

用户实车测试已确认 `Tesla → TesCudy LAN → TR3000 OpenWrt DNAT → Samsung 真实热点接口 → MediaBridge` 可达。车机访问 `http://198.51.100.10:8765/` 收到手机服务返回的 `403 Invalid host`；电脑通过手机真实热点地址返回 200，通过该入口返回相同 403。此结果证明当前车辆接受这个 HTTP 入口，尚不证明其他 Tesla 版本兼容，或完全断网、长时间运行均已通过。

App 按用户要求开放网络入口：单个服务监听 `0.0.0.0:配置端口`，接受任意语法合法的 Host/IP 与有效入口端口，不再维护域名/IP 白名单，也不要求路由器入口端口与手机监听端口一致。Host 校验不执行 DNS 查询。网卡扫描仅用于显示可选地址，地址变化不会重建监听或清除配对；停止服务、手动重置和凭证过期仍使配对失效。保留严格同源 Origin 校验、配对 Cookie、认证和 CSP；前端使用相对 URL，配对及媒体请求仍通过同一入口，不允许混用不同入口的 Origin。HTTP 默认端口 80 按浏览器 Origin 序列化处理。所有可达 IPv4 接口均可接收连接，不再按来源 IP 过滤。

本车可选短域名入口为 `http://phone.abc:8765/`，需要路由器本地 DNS 配置 `phone.abc → 198.51.100.10`，DNAT 仍转发到手机当前热点地址。其他用户可以自行选择入口 IP、域名和外部端口，无需重新编译或填写 App 白名单。App 不配置路由器 DNS。Cookie 为 host-only，从数字 IP 改用域名后需要重新配对。数字 IP 已实车到达 App；域名解析和域名入口的实车访问尚待验证。

安装修复版后，开启本地显示、关闭实验性 VPN，并在车机打开该入口，以手机显示的当前配对码配对。路由器须已配置到手机当前热点地址的转发；热点重启后真实地址可能变化，不能固定使用历史 IP。当前路由规则的持久化由路由器配置单独处理。

实车待验收：配对、封面和歌词、SSE 持续更新、刷新后的 Cookie 保持、手机锁屏和热点重连。以下内容保留为早期调查记录，不代表最新实车链路仍未连通。

调研日期：2026-09-21。范围：TesAA/WebAA、Tesla Android、TeslaDisplay、TeslaMirror、Castla、TeslaCamFileServer、Tesla Streamer、Moonlight Web Tesla，以及普通浏览器门户项目。只读调查公开文档、网页脚本、源码与问题记录；本轮未改动 Android 功能，也未修改手机设置。ADB 当前无连接设备，未完成新的实机实验。

## 结论

浏览器确实是这些项目的显示入口，但它们解决网络连接的前提各不相同：公网网站、旧系统上的 VPN 地址别名、手机已有的特殊地址，或拥有系统权限的独立硬件。不能从“在 Tesla 浏览器里运行”推导出“普通手机 App 可完全离线通用访问”。

有一个比继续修改 VPN 更值得验证的新候选：使用 Shizuku/ADB，通过 Android 的静态热点地址系统接口，将候选地址直接配置到真实热点接口。它有 AOSP 源码依据，尚无本项目实机验证。即使网络连通，也必须单独验证 Tesla 的 HTTP/IP/HTTPS 行为与完全断网后的热点连接保持。

用户的约束维持不变：歌曲、歌词、封面、DNS 和证书配置均完全离线；不能把运行时数据不出网等同于全部配置离线。尚无已验证满足全部约束的通用交付方案。

## 项目证据

### TesAA / WebAA

- [官方入口](https://www.androidwheels.com/) 本次实时读取的 HTML 仍显示 Google Play 更新导致 WebAA 失效、可选解决办法有限的提示。网页自身称 Google Play Service，不把这段文字当作精确的系统模块归因。
- [实际网页脚本](https://www.androidwheels.com/main.js) 先请求 `https://api.androidwheels.com:8081/getsocketport`，随后连接该域名的 WSS 音频端口。这证明其入口使用域名、HTTPS/WSS，不能把它简化为任意 HTTP IP 页面。
- 本次电脑 DNS 查询 `api.androidwheels.com` 返回公网地址 `57.128.184.210`。这只是本次查询结果，不能据此判断手机运行 App 后的本地流量路径，也不能证明媒体经过云中转。
- 未取得官方 Android App 源码；本次 Google Play 页面读取失败。第三方转载的 VPN/IP 分配介绍不作为新增机制的充分证据。不宣称其已解决 Android 16 入站过滤。
- 新浏览器从公网入口加载的流程，不能直接计为首次启动也完全离线；需证明其本地入口、页面资源和 DNS 的替代路径。

### Tesla Android：系统级热点地址 + 本地 HTTPS

这是一套运行在树莓派等硬件上的定制 Android，不是安装到普通手机的一个 APK。

- [构建清单](https://github.com/tesla-android/android-manifest/blob/main/tesla-android.xml) 固定了其定制 Connectivity 模块版本 `2ffb7aa900ce31c98f1981fcd6ea2e4bb0905614`。
- [热点地址修改](https://github.com/tesla-android/android-packages-modules-connectivity/commit/2ffb7aa900ce31c98f1981fcd6ea2e4bb0905614) 将系统 `PrivateAddressCoordinator` 的热点地址池由 RFC 1918 改为 `9.9.0.0/16`，并修改地址选取逻辑。它控制的是真实热点接口，不依赖应用 VpnService 上的别名。该公网样式地址仅说明来源项目做法，不是建议我们照抄或宣称它属于项目。
- [lighttpd 配置](https://github.com/tesla-android/android-vendor-tesla-android/blob/6e139bf41585188308e053dcbb34855f644aedba/services/lighttpd/lighttpd.conf) 同时提供 80/443，本地加载 `device.teslaandroid.com` 的证书与私钥，反向代理本机显示、触摸、音频和配置服务。
- [打包配置](https://github.com/tesla-android/android-vendor-tesla-android/blob/6e139bf41585188308e053dcbb34855f644aedba/vendor.mk) 把上述证书文件复制进系统镜像。本次未读取或复用任何私钥。
- [init 配置](https://github.com/tesla-android/android-vendor-tesla-android/blob/6e139bf41585188308e053dcbb34855f644aedba/init/init.tesla-android.rc) 以 root 启动 lighttpd 和配置服务。
- [安装说明](https://github.com/tesla-android/tesla-android.github.io/blob/main/install-guide.md) 描述离线模式。lighttpd 还包含 Tesla 联网检测域名的本地响应。这表明它另外处理热点被车机视为离线的问题；本轮未完整追踪其所有版本的 DNS 实现，不能仅凭 HTTP 配置声称 DNS 全链路已验证。
- [2026 年 SSL 问题 #355](https://github.com/tesla-android/issue-tracker/issues/355) 仍有用户报告证书错误。问题报告是用户观察，不作为唯一根因证据，但足以提醒：镜像预置证书不代表证书永远无需维护。

可借鉴的是“控制真实热点地址、在本地提供服务”的架构。不能照搬其域名、私钥，也不能把运行离线推导为证书的签发和长期更新无需外部供应。

### TeslaDisplay / TeslaMirror / Castla

- [TeslaDisplay 官方兼容说明](https://tesladisplay.com/solution-for-new-update/) 承认相关 Google Play 系统更新使热点访问虚拟地址失效。替代路线是使用运营商已有的可用地址，或旧手机转发；页面中的 root 方案仍标为未完成。日期阈值是该产品的说明，不能用作所有 Android 设备的统一兼容边界。
- [TeslaMirror FAQ](https://teslamirror.com/faq-android) 描述本地 VPN、内部 `100.99.9.9` 和 HTTPS 域名入口，但没有公开其如何处理已确认的 Android 入站过滤。它仍是需要同机对照验证的闭源候选，不能推定可用或不可用。
- [Castla 地址选择](https://github.com/Suprhimp/castla/blob/d0d5d05fa165c0dbe1d02aff984c694a7801c60d/app/src/main/java/com/castla/mirror/network/IpSelector.kt) 枚举已有接口并提供 HTTP IP 入口，源码记录了 `192.0.0.8` 可达而对应 sslip.io 经 NAT64 后失败的案例。当前 Manifest 没有 VPN 服务，MirrorForegroundService 未接入仓库中的 TunTcpRelay。这是能力依赖网络地址的候选，未证明统一解决系统过滤。

### 其他浏览器项目

| 项目 | 连接方式与边界 |
| --- | --- |
| [TeslaCamFileServer](https://github.com/WRXTsla/TeslaCamFileServer/) | 树莓派、root 配置本地地址别名和 hosts。说明了早期项目如何在完全受控的网络设备上绕开私网地址范围，不能证明当前固件仍兼容。 |
| [Tesla Streamer](https://github.com/jreznik/tesla-streamer) | Linux/Steam Deck 自建热点并使用 WebRTC。README 明确写离线模式当前不可用，推荐互联网桥接；它还受到车机联网检测的影响。 |
| [Moonlight Web Tesla](https://github.com/Argon2000/moonlight-web-stream-tsla) | 域名、可信 HTTPS、Let's Encrypt 签发/续期和公网端口配置。不是完全离线方案。 |
| [Homepage for Tesla](https://github.com/JesseWebDotCom/homepage-for-tesla) | 自托管的网页门户，但 README 要求公网暴露。其成功不能证明手机本地入口可达。 |
| [TeslaDash](https://github.com/MichaelTrip/tesladash) | 浏览器链接门户与全屏跳转。全屏能力和本地网络访问能力是两个问题。 |

WebRTC/WebSocket/SSE 是页面打开后的传输方式，本身不解决首次页面加载、DNS、TLS 和入站路由。Wi-Fi Direct、普通 LocalOnlyHotspot 也没有已验证的 Tesla 兼容优势。

## 新候选：Shizuku 配置真实热点地址

源码依据：

1. [TetheringRequest.Builder](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/main/Tethering/common/TetheringLib/src/android/net/TetheringManager.java) 的 `setStaticIpv4Addresses(localIPv4Address, clientAddress)` 可设置服务端和客户端地址，要求同一 IPv4 前缀。它是隐藏 SystemApi，需要 `TETHER_PRIVILEGED`，不是普通 App API。
2. [Android 16 IpServer](https://android.googlesource.com/platform/packages/modules/Connectivity/+/refs/heads/android16-release/Tethering/src/android/net/ip/IpServer.java) 接收静态配置；`requestIpv4Address` 优先使用它，`configureIPv4` 将地址交给接口配置并启动 DHCP。因此候选机制是修改真实热点网卡地址，而非再次建立 TUN。
3. [AOSP Shell Manifest](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/Shell/AndroidManifest.xml) 声明 `TETHER_PRIVILEGED`；[Shizuku API](https://github.com/RikkaApps/Shizuku-API) 支持通过 shell 权限访问系统服务。两者构成实验依据，不等于所有厂商都允许成功调用。
4. [Shizuku 官方指南](https://shizuku.rikka.app/guide/setup/) 说明 Android 11+ 可通过无线调试启动，但非 root 模式重启后需要重新启动，厂商限制仍可能存在。

拟验证路径：`App → Shizuku/shell → TetheringRequest 静态地址 → 真实热点接口 → 本地 HTTP 服务 → Tesla`。

需要先做独立探针，不直接替换生产热点逻辑：

- 在用户知情的实验中保存原热点配置，使用非冲突的候选地址，退出恢复；热点重启会断开现有客户端。
- 首先确认系统 API 权限和签名可用，再确认目标地址出现在真实热点接口，未创建 VPN。
- API 的静态模式只发放指定的单个 DHCP 客户端地址，适合单车实验，不满足多人热点需求；需在产品设计中明确处理。
- 普通客户端先验证 HTTP，再单独换 Tesla，避免二者同时争用单客户端地址。
- 若 Tesla 拒绝 raw IP 或 HTTP，再分开测试域名与 HTTPS，不能用“热点 IP 改成功”代替车机验收。
- 关闭所有互联网出口后冷启动重测，不依赖浏览器缓存；检查是否保留 Wi-Fi、首次加载、重连和停止恢复。

这条候选不需要互联网中转，但还没有解决可信 HTTPS 的完全离线配置，也没有证明所有目标系统都支持。Android 11+ 只能作为 Shizuku 无线启动的基线，不是 Tesla 连通性最低支持版本。

## 路线取舍

| 路线 | 新增条件 | 对当前严格约束的判断 |
| --- | --- | --- |
| 现有普通 App + VPN 地址别名 | 无 | 已在用户设备发现具体系统过滤，不再继续作为主路线。 |
| Shizuku + 真实热点静态地址 | 开发者选项、Shizuku、重启后再启动 | 值得做最小连通性实验；未验收，DNS/TLS 仍是独立关卡。 |
| root 手机/定制 ROM | root 或系统替换 | 可控制网络，但违背普通用户通用安装目标，且 TLS 问题仍独立存在。 |
| OpenWrt/树莓派本地网关 | 一台额外网络设备 | 对网络层控制最充分，可本地 DNS、地址转换和代理；仍须证明当前 Tesla 接受入口，不能宣称完整要求已经满足。 |
| 公网入口/中转/在线证书配置 | 外部服务或联网配置 | 不符合用户现有要求，不作为默认提案。 |

硬件候选可将 MediaBridge 保持为普通局域网服务，网关负责车机入口并代理到手机；媒体仍全部本地。仅显示歌词和封面不必运行完整 Android 或视频编码。以上是架构推导，不是已经完成的硬件兼容测试。

推荐顺序：先做 Shizuku 静态热点地址最小探针；失败时根据失败层级决定是否值得增加本地网关。继续保留 TeslaMirror 的同机对照实验，以发现公开资料未披露的实际连接差异。未获得实测前不承诺通用、永久离线或可信 HTTPS 已解决。

## 独立探针实现（2026-09-21）

已添加 [ADB 静态热点探针](tools/tesla-hotspot-probe/README.md)，通过 `app_process` 以 shell UID 调用系统接口，先验证未来 Shizuku 所依赖的权限和 API。未接入正式 App，也未改变其 VPN 或媒体行为。

探针提供 Build / Check / Run / Restore。Run 保存原热点开关状态、临时启动静态地址热点、确认地址属于非回环/非点对点接口后，在 `100.127.77.1:8766` 提供自动刷新计数页面。默认 5 分钟后恢复普通热点开关状态；恢复标记不含 SSID、密码或媒体信息，恢复未完成时阻止新实验，文件锁防止并发调用。

验证：Java 编译、Android DEX 打包、5 项 HTTP 边界检查和一次真实 TCP 请求通过；`git diff --check` 通过。当前 ADB 无设备，尚未验证 Android 隐藏 API 访问、系统权限、热点配置/恢复及 Tesla 可达性。不把本机检查写作 Shizuku 或车机验证成功。
