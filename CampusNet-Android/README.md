# 校园网自动登录（Android 版）

由 Windows 版 CampusNet 移植的安卓守护应用，解决手机在校园网内**换楼漫游后门户掉线、需要重新输入学号密码**的问题。

- 版本：v1.4.3（versionCode 5；release 用 YyjNautilus 密钥签名，与 v1.4.1/1.4.2 同证书可覆盖安装）
- 发布页：https://github.com/yyjNautilus/CampusNet-AHU/releases/latest
- 安装包：`CampusNet-Android-v1.4.3-signed.apk`（release\ 目录）/ `CampusNet-Android-v1.4.2-signed.apk`（上一版）
- 构建日期：2026-12-31
- 目标平台：Android 7.1（API 24）及以上，targetSdk 33
- 依赖：仅 `androidx.core:core:1.9.0`（提供 FileProvider；1.10+ 要求 compileSdk 34，与 AGP 7.4.2 不兼容）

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
| 登录页地址 | 打开应用会自动探测并把当前门户地址写进输入框；也可点“探测并填入”重新探测，或手动粘贴 | 自动填入 |
| 用户名字段名 / 密码字段名 | 填网页表单里的字段名（如 `DDDDD` / `upass`），**不是账号密码**；留空自动识别，一般不用管 | 空 |
| 密码编码 | base64 / raw / urlencode（Dr.COM 提交明文，不受此项影响） | base64 |
| 额外参数 | `k=v,k2=v2` 形式附加到登录请求 | 空 |

## 四、已知限制（务必先看）

1. **后台保活取决于手机 ROM**：小米 / OPPO / vivo / 华为等需要在系统设置里给本应用“允许自启、允许后台弹出界面、锁定后台、关闭省电限制”，否则息屏一段时间后可能被系统冻结，守护停止。
2. **补登不是秒级**：掉线后最多一个轮询周期（默认 30 秒）内自动补上。
3. **仅适用网页门户**：如果某个楼的网是 802.1X 弹窗输域账号密码，本应用无法代填。
4. **签名**：v1.4.0 release 包已用 YyjNautilus 新密钥（`yyjnautilus.p12`，alias `yyjnautilus`）做 v2/v3 签名，SHA256 指纹 `0F:98:28:60:62:ED:0B:8D:94:54:D4:58:ED:C6:2B:98:03:53:21:E2:F4:CB:43:7C:A1:71:0D:66:4A:90:EB:A7`。新密钥与旧 v1.0.0 的 `campusnet.keystore` 不是同一套，覆盖安装会报签名不一致，需先卸载旧版；以后每次发版都必须继续用这套新密钥。
5. **真机未实测**：协议解析逻辑与界面已在本机编译 / 样例自测通过，但尚未在真机走完一轮漫游验收；首次使用请先点“测试登录”确认。
6. **自动更新**：应用内检查到新版本后，需点「下载更新」，下载完成再由系统安装页确认覆盖安装；下载走 8 段并发 + 镜像兜底，不支持分段时回退单连接。

## 五、验收自测步骤

1. 连上校园网，先用浏览器**退出门户登录**；回到应用点 **测试登录** → 提示成功，日志出现“门户登录成功，网络已连通”。
2. 点 **启动守护**，通知栏出现常驻通知，状态显示“已在线”。
3. 走到另一栋楼 / 断开重连校园网，观察一个轮询周期内自动恢复上网，全程不用手输密码。
4. 反向验证：故意填错密码启动守护，日志应提示“账号或密码不对”，且 30 分钟内不再反复重试。
5. 重启手机（勾选了开机自启时）：解锁后守护应自动拉起，通知栏出现通知。

## 六、构建方法（本机 Windows 工具链）

环境：JDK 17、Android SDK（platforms;android-33、build-tools;33.0.2、platform-tools）、Gradle 7.6.4、AGP 7.4.2。工具链路径见仓库根目录 `docs/构建与验证说明.md`。

```powershell
$env:JAVA_HOME   = "D:\my own special applications\jdk-17"
$env:ANDROID_HOME = "D:\my own special applications\AndroidSDK"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:GRADLE_USER_HOME = "D:\my own special applications\gradle-cache"
$gradle = "D:\my own special applications\gradle-7.6.4\bin\gradle.bat"
& $gradle -p CampusNet-Android :app:assembleDebug    # debug 包（调试签名）
& $gradle -p CampusNet-Android :app:assembleRelease  # release 未签名中间包, 再用 apksigner 签
# 产物：app/build/outputs/apk/<debug|release>/
```

签名不在 Gradle 里做：先出 unsigned release 包，再用签名工具目录里的 `Sign-Android.ps1`（或手动 apksigner）对 APK 做 v2/v3 签名。密钥库 `yyjnautilus.p12`、alias 与口令见 `YyjNautilus-Signer\README.md`，私钥不入库、不外发。

`local.properties` 里的 `sdk.dir` 按本机 SDK 位置填写（已在 `.gitignore` 排除，不入库）。

## 七、项目结构

```
CampusNet-Android/
├── app/build.gradle                  # 模块配置：minSdk 24 / targetSdk 33 / Java 11
├── settings.gradle
├── build.gradle
└── src/main/
    ├── AndroidManifest.xml           # 权限、服务、开机广播、明文流量配置
    ├── java/com/campusnet/autologin/
    │   ├── MainActivity.java         # 配置界面、测试登录、启停守护、更新入口
    │   ├── PortalService.java        # 前台守护服务 + 常驻通知 + WakeLock
    │   ├── BootReceiver.java         # 开机自启广播
    │   ├── PortalEngine.java         # 门户探测/解析/登录/验证核心（对应 campus_net.py 协议段）
    │   ├── PortalClient.java         # HTTP 客户端（不跟随重定向、保留 Cookie、gzip 兜底）
    │   ├── UpdateManager.java        # 查 Release / 挑 APK / 镜像兜底 / 跳系统安装页
    │   ├── FastDownloader.java       # 可复用高速下载器（8 段并发/单连接兜底/校验/原子改名）
    │   ├── SettingsStore.java        # 配置读写
    │   ├── Crypto.java               # Keystore AES/GCM 加解密
    │   └── LogStore.java              # 进程内日志缓冲
    └── res/
        ├── layout/activity_main.xml
        ├── values/colors.xml / themes.xml / strings.xml
        ├── drawable/ic_launcher.xml / bg_card.xml / bg_input.xml / bg_button.xml
        └── xml/network_security_config.xml / provider_paths.xml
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

## 十一、变更记录

### v1.4.3（2026-12-31，真机联调后修）

1. **报错终于能看懂了**：门户返回的是 GB2312 页面，旧代码按 UTF-8 解码只会变成 `����½�˺Ż...`；现在先严格按 UTF-8 试解，解不了就按 GB18030 解，日志里直接是“您登陆账号或密码不对，请检查您的统一身份认证平台密码”原文。
2. 新增 `Dr.COM msga` 解析：把门户的提示语单独打一行 `[ERROR] 门户返回: …`，并在提示含“账号/密码”时补一句处置建议。
3. 门户页面自带 `authloginpath=/eportal/?c=ACSetting&a=Login`（安大 172.16.253.3 就是这种老版 Dr.COM）时，**跳过**老的 `/eportal/?c=Portal&a=login` 请求——那条路在这种门户上只会回 HTTP 500 的“系统发生错误”页，日志里白多一段 HTML。
4. 门户提示“终端已在线”时按已登录处理，不再误报失败。
5. 加固字段名误填清理：学号形态、带连字符的密码串以前能通过字段名正则（1.4.1 的判定太松），所以升级后还留在两个框里；现在按学号形态、大小写数字混排、长串中划线等特征一并清掉。

> 真机结论：平板（W202DS / Android 13）上 v1.4.3 复测，填入正确学号密码后，ACSetting 表单登录返回“门户登录成功，网络已连通”，ping 外网 0% 丢包；此前门户返回“账号或密码不对”系凭据本身，请求格式已正常。

签名沿用 YyjNautilus 密钥（指纹 `0F:98:…:EB:A7`），可直接覆盖安装 v1.4.2 / v1.4.1 / v1.4.0，账号配置保留。

### v1.4.2（2026-12-31）

1. 修「报错信息看不了、选不了、复制不了」：日志框里的文字改为可长按选中复制（`textIsSelectable`），追加日志时自动滚到最新一行。
2. 日志卡片新增 **查看完整日志** 按钮：弹窗里是一整块可上下滚动的日志（外层表单 ScrollView 不再吃掉滚动手势），可拖动查看全部内容、长按复制。
3. 日志卡片新增 **复制日志** 按钮：一键把全部运行日志写进剪贴板并提示，方便直接粘贴反馈（原先嵌套 ScrollView 手势被外层拦截，日志区根本滚不动）。
4. 弹窗内同样提供“复制全部”，两条路径都能拿到完整报错文本。

签名沿用 YyjNautilus 密钥（指纹 `0F:98:…:EB:A7`），可直接覆盖安装 v1.4.1，账号配置保留。

### v1.4.1（2026-12-18）

1. 打开应用即在后台探测一次门户，把当前登录页地址自动写进“登录页地址”输入框（不覆盖手填内容）；高级选项新增 **探测并填入** 按钮，可随时重新探测，同时回填用户名字段名 / 密码字段名。
2. 高级选项里的两个“字段”框改名为 **用户名字段名 / 密码字段名**，加占位提示与说明文字：这里填的是网页里的英文 `name`，不是账号密码。
3. 修复误填导致明文留存的隐患：字段名只接受 `[A-Za-z0-9_.-]`，若填成账号/密码会被拒绝保存；旧版本误存在字段名里的账号密码，启动时自动清掉并提示。
4. 通用表单登录增加兜底：字段名认不出来时，按 `type=password` 的输入框和第一个文本框补发账号密码，不再出现“第二个密码不填就登录失败”。
5. 自定义模式留空字段名时，改用自动识别结果。

签名沿用 YyjNautilus 密钥（指纹 `0F:98:…:EB:A7`），可直接覆盖安装 v1.4.0，账号配置保留。
