# 校园网自动登录（Android 版）

由 Windows 版 CampusNet 移植的安卓守护应用，解决手机在校园网内**换楼漫游后门户掉线、需要重新输入学号密码**的问题。

- 版本：v1.0.0（release 签名包）
- 发布页：https://github.com/yyjNautilus/CampusNet-AHU/releases/tag/android-v1.0.0
- 安装包：`CampusNet-Android_v1.0.0.apk`（Android 7.1 / API 24 及以上）
- 构建日期：2026-11-29
- 目标平台：Android 7.1（API 24）及以上，targetSdk 33
- 依赖：无第三方库，仅用安卓框架 API

## 一、它做什么 / 不做什么

**做：**
- 后台守护：按轮询间隔探测联网状态，发现被门户劫持就自动提交学号密码登录，再验证是否真正上线；
- 掉线重试带冷却：普通失败按 20 秒 → 逐级退避（上限 10 分钟）；判定为账号密码错误后 30 分钟内不再重试，避免把账号试锁；
- 支持四类门户：Dr.COM（城市热点/哆点，安大 `ahu.portal` 即此类型）、深澜 srun、通用表单、自定义；
- 门户密码经 Android Keystore 生成的 AES/GCM 密钥加密后存在本机，日志不记录密码；
- 常驻通知栏通知；可选开机自启。

**不做：**
- 不管理 WiFi 连接。安卓 10 以后第三方应用不能替用户静默连指定 WiFi，WiFi 连接交给系统：先在系统里连一次 `ahu.portal` 并保存，本应用只负责“连上之后掉线了自动过门户”；
- 不支持 802.1X 弹窗域账号认证（系统凭据第三方无法代填）；
- 不含 PPPoE 拨号、托盘、计划任务等 Windows 专属功能。

## 二、安装与首次使用

1. 从[发布页](https://github.com/yyjNautilus/CampusNet-AHU/releases/tag/android-v1.0.0)下载 APK（或把已有 APK 传到手机），点开安装；若系统提示“未知来源”，按提示允许本次安装。
2. 打开应用，填写：
   - **校园网账号**：学号（如 `E12345678` 仅为格式示例）；
   - **门户密码**：校园网门户密码；
   - **账号后缀（可选）**：仅当门户要求 `@xyw`、`@dx` 这类服务类型后缀时填写。
3. 先点 **测试登录**：提示“登录成功”即说明账号密码和门户类型正确；若失败，看“运行日志”里的 ret_code / 响应片段。
4. 点 **启动守护**，通知栏出现常驻通知即后台运行中；首次启动请允许通知权限。
5. 勾选“开机后自动启动守护”后，还需在系统设置里允许本应用**自启 / 后台运行**（各品牌路径不同，见下节）。

## 三、字段说明（高级选项一般不用改）

| 字段 | 含义 | 默认 |
|---|---|---|
| 门户类型 | auto / drcom / srun / generic / custom | auto（自动探测） |
| 轮询间隔(秒) | 探测一次联网状态的周期，下限 5 秒 | 30 |
| 探测地址 | 判断是否联网的 captive portal 探测地址，逗号分隔 | 内置 4 个 |
| 登录页地址 | 留空由程序自动探测；自定义模式必填 | 空 |
| 用户名字段 / 密码字段 | 仅通用表单/自定义模式需要，留空自动识别 | 空 |
| 密码编码 | base64 / raw / urlencode（Dr.COM 提交明文，不受此项影响） | base64 |
| 额外参数 | `k=v,k2=v2` 形式附加到登录请求 | 空 |

## 四、已知限制（务必先看）

1. **后台保活取决于手机 ROM**：小米 / OPPO / vivo / 华为等需要在系统设置里给本应用“允许自启、允许后台弹出界面、锁定后台、关闭省电限制”，否则息屏一段时间后可能被系统冻结，守护停止。
2. **补登不是秒级**：掉线后最多一个轮询周期（默认 30 秒）内自动补上。
3. **仅适用网页门户**：如果某个楼的网是 802.1X 弹窗输域账号密码，本应用无法代填。
4. **签名**：本包为 release 签名（证书 DN：CN=CampusNet, O=yyjNautilus, OU=Android）；后续同证书出的新版本可直接覆盖安装。早期 debug 签名包与本包签名不一致，需先卸载再装。
5. **真机未实测**：协议解析逻辑已在 JVM 用样例门户页面自测通过（14 项断言），但尚未在真机走完一轮漫游验收；首次使用请先点“测试登录”确认。

## 五、验收自测步骤

1. 连上校园网，先用浏览器**退出门户登录**；回到应用点 **测试登录** → 提示成功，日志出现“门户登录成功，网络已连通”。
2. 点 **启动守护**，通知栏出现常驻通知，状态显示“已在线”。
3. 走到另一栋楼 / 断开重连校园网，观察一个轮询周期内自动恢复上网，全程不用手输密码。
4. 反向验证：故意填错密码启动守护，日志应提示“账号或密码不对”，且 30 分钟内不再反复重试。
5. 重启手机（勾选了开机自启时）：解锁后守护应自动拉起，通知栏出现通知。

## 六、构建方法（在 Linux 构建机上）

环境：Ubuntu 22.04、JDK 17、Android SDK（platforms;android-33、build-tools;33.0.2）、Gradle 7.6.4、AGP 7.4.2。

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
export ANDROID_HOME=$HOME/android-sdk
gradle :app:assembleDebug    # debug 包
gradle :app:assembleRelease  # release 包
# 产物：app/build/outputs/apk/<debug|release>/
```

出 release 包前，在工程根目录放 `keystore.properties`（已在 `.gitignore` 中排除，绝不入库）：

```properties
storeFile=/绝对路径/campusnet.keystore
storePassword=密钥库口令
keyAlias=campusnet
keyPassword=密钥口令
```

工程无第三方依赖；`local.properties` 里的 `sdk.dir` 按本机 SDK 位置填写。

## 七、项目结构

```
CampusNet-Android/
├── app/build.gradle                  # 模块配置：minSdk 24 / targetSdk 33 / Java 11
├── settings.gradle
├── build.gradle
└── src/main/
    ├── AndroidManifest.xml           # 权限、服务、开机广播、明文流量配置
    ├── java/com/campusnet/autologin/
    │   ├── MainActivity.java         # 配置界面、测试登录、启停守护
    │   ├── PortalService.java        # 前台守护服务 + 常驻通知 + WakeLock
    │   ├── BootReceiver.java         # 开机自启广播
    │   ├── PortalEngine.java         # 门户探测/解析/登录/验证核心（对应 campus_net.py 协议段）
    │   ├── PortalClient.java         # HTTP 客户端（不跟随重定向、保留 Cookie、gzip 兜底）
    │   ├── SettingsStore.java        # 配置读写
    │   ├── Crypto.java               # Keystore AES/GCM 加解密
    │   └── LogStore.java              # 进程内日志缓冲
    └── res/
        ├── layout/activity_main.xml
        ├── values/strings.xml
        ├── drawable/ic_launcher.xml
        └── xml/network_security_config.xml
```

## 八、与 Windows 版的对应关系

| Windows 版 | Android 版处理 |
|---|---|
| 门户探测 / 解析 / 组包 / Dr.COM·srun·通用表单登录 / 上线验证 / 失败冷却 | 原样移植到 `PortalEngine` |
| `urllib` HTTP 客户端、Cookie、gzip 兜底 | 移植到 `PortalClient`（HttpURLConnection） |
| tkinter 配置界面 | 重写为安卓原生界面 |
| `netsh wlan` 扫描/连接/写配置 | 删除，WiFi 交系统管理 |
| `rasdial` PPPoE 拨号 | 删除 |
| 计划任务 / 启动文件夹自启 | 换 `BOOT_COMPLETED` 广播 + 前台服务 |
| DPAPI 密码加密 | 换 Android Keystore AES/GCM |
| 托盘图标 / 单实例互斥 / pid 文件 | 删除：安卓用常驻通知，应用进程天然单实例 |

## 九、安全须知

- 密码只存本机，经 Keystore 密钥加密；卸载应用后密钥与配置一并清除。
- 应用只访问校园网门户地址与内置探测地址，不上传任何账号信息。
- 门户是内网 `http` 地址，故网络配置放行明文流量；未加入任何外呼域名。

## 十、回滚 / 卸载

- 停用守护：界面点“停止守护”，或系统设置里强行停止。
- 彻底清除：卸载应用即可，配置、加密密码、Keystore 密钥一并删除，无残留。
