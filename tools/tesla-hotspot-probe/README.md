# 真实热点静态地址探针

这是单独通过 ADB shell 运行的实验工具，不进入 MediaBridge APK，不需要安装 Shizuku 或 root。它验证的是未来 Shizuku 方案所依赖的系统接口；ADB 通过也不等于 Shizuku 或所有手机已经支持。

前提：Android 11+、已授权的 USB 调试、Android SDK 36/build-tools 36.0.0 和 Android Studio JBR。接口存在与权限均需实机确认。使用现有热点名称和密码，不修改持久化 SoftAp 配置。

## 运行

在项目根目录的 PowerShell 中：

```powershell
# 仅编译和本机 HTTP 检查，不连接设备
.\tools\tesla-hotspot-probe\Invoke-Probe.ps1 -Action Build

# 连接手机后，检查接口和地址冲突，不修改热点
.\tools\tesla-hotspot-probe\Invoke-Probe.ps1 -Action Check

# 暂时重启热点，测试 5 分钟，结束后恢复原开关状态
.\tools\tesla-hotspot-probe\Invoke-Probe.ps1 -Action Run -Seconds 300
```

非默认安装路径可传 `-SdkPath`、`-JavaPath`；连接多台设备时必须传 `-Serial`。

测试前关闭 MediaBridge 的本地显示/VPN 虚拟地址模式，避免 `100.127.77.0/24` 冲突。Run 会断开原热点客户端，自动重新打开热点；候选服务端 `100.127.77.1/24`，唯一 DHCP 客户端 `100.127.77.2`，测试端口 `8766`。

看到 `READY` 后再操作：

1. 先用另一台手机连接热点，确认得到 `.2`，打开 **`http://100.127.77.1:8766/`**。页面每 2 秒刷新计数，不涉及歌词、配对、封面、DNS 或证书。
2. 然后断开测试手机，只让 Tesla 连接。静态 DHCP 只发放一个地址；换设备时若租约不能立即转移，等本轮结束，再运行一轮，仅连接 Tesla。
3. 区分终端日志 `READY`（地址及监听建立）、`TCP_ACCEPTED`（TCP 握手完成）、`HTTP_SERVED`（HTTP 页面发送成功）。网页看见递增计数才是客户端验收证据。显式输入 `http://`，不要省略协议。
4. 连通后还需另做关闭互联网出口的冷启动测试，验证车机不会因为网络无互联网而退出热点；不要把单次连通等同于全部离线要求完成。

## 恢复

正常超时和异常退出路径会关闭测试端口、停止静态地址热点，并根据启动前状态重新开启普通热点或保持关闭。热点名称和密码未被修改；恢复后的 IP 可由 Android 重新分配，不保证与原 IP 相同。

正常结束应看到 `RESTORED`。不要同时启动多个探针，或在探针运行时手动修改热点配置。主机关闭、USB 断开或强制杀进程可能使自动恢复未完成；恢复日志缺失时，先等待实验时限和清理完成，确认上一轮已退出，再运行：

```powershell
.\tools\tesla-hotspot-probe\Invoke-Probe.ps1 -Action Restore
```

恢复标记存放于手机 `/data/local/tmp/mediabridge-hotspot-probe/recovery.txt`，只保存原热点开关状态，不保存密码。恢复成功后删除标记。有未完成标记时拒绝新实验。若恢复 API 也失败，用手机系统设置关闭热点；检查恢复日志，不把失败报告为已经恢复。

## 结果边界

- `PREFLIGHT_OK` 仅说明方法可解析且地址未冲突；`Tethering start error` 表示系统拒绝或启动失败，应保留完整错误码。
- 回调成功但地址没有出现在真实网络接口时，实验失败并恢复，不把回调当作成功。
- 普通手机可访问、Tesla 不可访问时，问题已缩小到车机入口/协议；该工具不添加未经验证的证书或 DNS 绕过。
- 当前没有连接的实机，编译及本机 HTTP 检查不能代替 Android 权限、热点恢复或 Tesla 验证。正式 Shizuku 集成暂未实现。
