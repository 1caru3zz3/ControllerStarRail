# 更新日志

本项目遵循语义化版本，日期格式为 YYYY-MM-DD。

## 0.4.7 — 2026-12-15

### 新增与修复

- 新增九尾狐一代 / T3 Pro 的 `t3pro` 映射：针对移动端有线 DS4 模式下 X / Y 相反的用户反馈，仅交换 `BTN_NORTH` / `BTN_WEST`，不改动其他按键、摇杆、扳机和自动设备发现。默认 `auto` 不会套用到其他 GameSir 手柄。
- 新增默认关闭的摇杆中心防漂移选项：八爪鱼 3 等设备可开启 10% 中心死区，剩余行程重新拉伸，左右摇杆均生效；默认值为 0，不改变 REDMI 和其他手柄行为。诊断报告记录实际死区百分比。
- App 按 Android 版本引导后端：Android 17（API 37）优先推荐 Shevery 14.6.5+，旧系统继续推荐官方 Shizuku；检测到 Shevery 但缺少 Shizuku 兼容存根时，明确提示安装位置。
- 诊断报告新增 `sheveryInstalled`、实际 `backend` 和 `recommendShevery`，正常连接提示会显示 Shevery / Shizuku 名称。
- 映射下拉框显示九尾狐中文说明，连接帮助补充 DS4 有线模式与 X / Y 修复方法；星铁仍应保持 Xbox 360 虚拟身份。

### 验证

- 25 项主机端检查通过，覆盖九尾狐只交换 X / Y、可选死区的边界和全行程、Android 17 判断、Shevery 存根引导和诊断字段。
- Shevery 14.6.5 + 手柄桥 0.4.7 在 HyperOS OS4.0.4 / Android 17 上已验证正常 UserService、桥启停和服务重启恢复，不使用远程进程兼容模式。
- REDMI 手柄在 Shevery + Android 17 + 0.4.7 下回归通过：正确选择 redmi Profile，X/Y/A 键值正常，左摇杆满行程和回中正常，deadzone=0 时无额外偏移。九尾狐与八爪鱼 3 的专用选项仍需对应设备用户复验。
- NDK 三架构静态编译、Gradle `lintRelease` 与 `assembleRelease` 通过；APK 为 0.4.7 / versionCode 14。

## 0.4.6 — 2026-11-30

### 修复与诊断

- 诊断报告通过 Shizuku shell 收集最近 500 行 `ShizukuServiceStarter`、`ShizukuApplication`、`ShizukuRemoteProcess`、`X360Bridge` 与 `AndroidRuntime` 日志，覆盖 UserService `procName` 空指针、Android 接口不兼容和远程进程回退失败；先按标签过滤再截断，避免被 HyperOS 高频日志冲掉。
- 新增 HyperOS 版本、系统构建号、`ro.hardware`、`ro.board.platform` 与 `ro.vendor.mediatek.platform`，报告同时记录 UserService 与兼容模式的实际状态，便于跨设备定位同一 Shizuku 问题。
- 修正分享标题中的旧版本号，界面明确说明报告包含 Shizuku 上游崩溃日志；日志仍仅保存在本机并由用户主动导出。

### 验证

- 21 项主机端检查通过，新增上游日志标签、平台属性与报告字段约束。
- REDMI K Pad / HyperOS / Android 17 + Shizuku 13.6.0 真机核对过滤后的日志包含完整 `NullPointerException` 和 `LoadedApk.makeApplicationInner()` 堆栈，0.4.5 的远程进程兼容修复继续有效。
- Gradle `lintRelease` 与 `assembleRelease` 通过；APK 已核对为 `0.4.6` / versionCode 13，签名与旧版一致。

## 0.4.5 — 2026-11-30

### 修复

- **Shizuku 13.6 / 联发科 HyperOS 无法连接**：UserService 因系统 `LoadedApk.makeApplicationInner()` 的 `procName` 空指针启动失败后，改用 Shizuku 主服务的远程进程执行 shell 命令，避开 UserService 的 Application 初始化路径。正常设备仍优先使用 UserService，回退成功后停止无效重试并显示「已连接 · 兼容模式」。
- 回退资格使用独立状态记录，后续绑定尝试清空错误文案时不会阻止回退；Binder 死亡或新 Binder 到达时重新评估连接路径。
- 诊断报告新增 `commandReady` 与 `remoteProcessFallback`，区分 UserService 已连接和兼容模式可执行命令。

### 验证

- 20 项主机端事件模型与源码约束检查通过，覆盖远程进程回退资格、慢启动超时和界面状态。
- REDMI K Pad（联发科 mt6991、HyperOS / Android 17）+ Shizuku 13.6.0 真机验证：UserService 原异常后自动进入兼容模式，状态刷新、设备扫描、停止桥、冷启动自动恢复均通过；强制退出 App 后 native 桥继续独立常驻。
- Shizuku 13.5.4 对照测试因 Android 17 的 `IProcessObserver` 接口不兼容而失败，已恢复 Shizuku 13.6.0；降级不作为解决方案。
- Gradle `lintRelease` 与 `assembleRelease` 通过；APK 已核对为 `0.4.5` / versionCode 12，签名与 0.4.4 一致。

## 0.4.4 — 2026-11-30

### 修复

- **方向键或摇杆操作后持续移动**：移除 HAT 轴事件对后续 `BTN_DPAD_*` 松开事件的永久屏蔽，上下左右改为独立记录，交叉方向松开时不再覆盖仍按住的方向。
- `EV_KEY value == 2` 仅作为自动重复处理，不再被当作越界 HAT 方向值。
- 收到 `SYN_DROPPED` 后先释放虚拟按键、摇杆回中并归零扳机与方向，再通过 `EVIOCGKEY` / `EVIOCGABS` 恢复物理设备的当前状态；普通映射和 legacy 映射共用该恢复路径。
- **Shizuku 13.6 / HyperOS 反复重连**：UserService 客户端等待从 8 秒调整为 35 秒，覆盖 Shizuku 自身的 30 秒启动窗口；重试改为逐级退避，定时刷新不再重置次数或打断等待，连接期间不排队执行状态刷新和设备扫描。
- Binder 死亡、空／失效绑定和远程调用异常均写入诊断并清理旧连接；只接受非空且存活的 UserService Binder，Shizuku 恢复后自动重连，手动重试可重新建立连接。
- Shizuku 未运行时增加小米 / HyperOS 后台、自启动、电池与 ADB 设置提示。应用只能修复自身连接管理，不能代替系统重启已被停止的 Shizuku，也不能修复 13.6 自身在部分 Android 17 设备上的 UserService 启动故障。

### 新增

- App 私有目录自动保存运行事件，当前与上一份日志分别限制为 192 KB 并自动轮转。
- 「运行日志」区域新增「保存诊断日志」与「分享诊断日志」：报告包含版本、设备、Shizuku 应用版本与服务端 API／补丁版本、授权和连接状态、设置、桥状态、设备扫描和最近 native 日志，便于附到 Issue 定位问题。
- 记录未捕获崩溃堆栈并继续交给 Android 原有崩溃处理器；文件选择界面重建后恢复待保存报告，覆盖导出使用截断写入，保留最近 5 份报告以免接收应用异步读取时 URI 提前失效。
- 日志仅保存在本机，由用户主动导出或分享；只读诊断 ContentProvider 使用授权 URI，不新增网络或存储权限。
- 新增品牌自适应应用图标：白色手柄融合 `CSR / STARRAIL` 字标，搭配青色星轨、星形符号与项目全称，并提供普通与圆形图标。

### 验证

- 19 项主机端事件模型与源码约束检查通过，覆盖输入状态、日志保存／分享、Shizuku 重试预算、退避锁、慢启动等待和连接期间命令队列；这些检查不代替 Android 真机验证。
- NDK r26d 三架构静态编译通过（`-Wall -Wextra` 无 native 告警），Gradle `lintRelease` 与 `assembleRelease` 通过；Lint 为 0 错误，剩余 12 项为既有界面硬编码文案等提示。
- APK 已核对为 `0.4.4` / versionCode 11，签名、zipalign、manifest、自适应图标声明和三架构内置二进制哈希均已检查。
- 当前环境无可用 Android 真机；持续移动修复、诊断日志的实际保存／分享、手柄热插拔及 Shizuku 13.6 在 HyperOS / Android 17 上的实际重连仍待设备复验。

## 0.4.3 — 2026-11-28

### 修复

- **部分设备安装后无法连接 Shizuku**：避免启动时重复请求授权；UserService 绑定增加异常捕获、8 秒超时与最多 3 次自动重试，并在 Binder 死亡、空绑定、绑定失效或服务断开后正确复位状态，不再永久停在“连接中”。
- 已授权但 UserService 未连接时，界面现在明确显示连接失败原因并提供手动重试，不再继续引导检测手柄或误报 Shizuku 已就绪。

### 构建

- 发布安装包必须继续通过 `CSR_DEBUG_KEYSTORE` 使用与旧版兼容的固定签名；未设置该变量时构建的 APK 仅用于测试，不能作为覆盖升级包分发。密钥仍不纳入仓库。
- Android Build Tools 固定为项目 CI 已使用的 35.0.0，避免依赖构建机上可能损坏或未安装的旧版本。

### 验证

- Gradle `assembleRelease` 通过；APK 版本、签名与 manifest 已检查。
- 当前环境无可用 Android 设备，Shizuku 授权、服务重启与真机断连恢复仍待复验。

## 0.4.2 — 2026-11-21

### 修复

- **有符号摇杆静止时持续向左上移动**：0.3.0 的扳机静止值归一化误把摇杆的负到正量程改为 `0..max`，导致静止值 `0` 被缩放成虚拟轴最小值。现在仅 LT/RT 应用该规则，摇杆保留完整物理量程，静止值正确映射到虚拟轴中心；Nintendo 等使用有符号摇杆轴的手柄无需单独 Profile 特判。

### 验证

- 有符号 / 无符号摇杆与有符号扳机的边界、中心值缩放用例通过；NDK r26d 三架构静态编译与 Gradle `assembleRelease` 通过。
- 本机无连接手柄，Nintendo 手柄及既有设备的真机回归仍待复验。

## 0.4.1 — 2026-11-18

「十字键兜底 + 飞智识别」版本，不改变任何既有手柄的转发路径。

### 修复

- **按键式十字键在手柄同时声明 `ABS_HAT0*` 时会被丢弃**：此前仅在设备「完全没有 hat」时才把 `BTN_DPAD_*` 转成 hat，声明了 hat 却只用按键上报方向键的手柄（部分国产 DInput 模式）方向键完全无反应。现在改为两者都能驱动同一个 hat：设备一旦真正上报过 hat 轴事件，就锁存并忽略按键式重复上报，因此**现有靠 hat 上报的手柄行为与之前完全一致**。转换时日志打印 `dpad: BTN_DPAD_* reported without ABS_HAT0*`。
- `ABS_HAT0*` 的事件现在会同步更新内部 hat 状态，避免 hat 与按键两路状态不一致导致方向卡住。

### 变更

- `045e:0b13` 不再无条件归入 `redmi`：只有设备名含 `REDMI` 时保留，其余（原厂 Xbox 蓝牙手柄、第三方克隆）归入 `xbox`。该改动只影响 `--list` 的建议值与 `--legacy-mapping` 的轴表选择，非 legacy 模式下轴绑定仍由能力推断。
- 飞智冰原狼（名称含 `Direwolf`）按名称归入 `xbox`，`--list` 不再把它的 Xbox 布局误标成 `android`。
- 物理手柄名为 Xbox 类名称时，启动日志增加一行提示：若游戏已能直接识别，建议停桥避免出现两个手柄。

### 文档

- [兼容性说明](docs/COMPATIBILITY.md) 新增第 9 节：飞智冰原狼4 的三档蓝牙身份、有线 / 2.4G 为何不通、自检顺序；README 增加对应提示。

### 验证

- NDK r26d 三架构静态编译通过（`-Wall -Wextra` 无告警）；本轮改动**尚未真机复验**。

## 0.4.0 — 2026-11-10

「手柄兼容 + 三步引导」版本，继续以《崩坏：星穹铁道》的 Xbox 360 虚拟身份为主要目标。

### 新增

- App 首页改为「① 连接 Shizuku → ② 检测手柄 → ③ 启动桥」的顺序引导；主按钮随当前进度变化，未检测到手柄时提供连接与模式说明。
- 高级设置与日志默认折叠，移除重复的快捷按钮；Shizuku 正常后隐藏处理链接，启动 / 停止期间禁用主按钮防止重复操作。
- Shizuku 状态检查弹窗：区分未安装、已安装未启动、待授权，并提供官方下载、打开 Shizuku、申请授权和重新检查入口；通知权限改为启动桥时再申请。
- 设备列表显示 USB 有线 / 蓝牙、VID:PID、event 节点、建议 Profile 和扳机类型；未启动桥也能确认识别状态，并每 10 秒自动刷新。

### 修复与兼容

- `--device` 除 event 路径外支持 VID:PID。App 改为保存稳定设备 ID，避免有线手柄重插或重启后 event 编号变化导致一直等待；旧路径选择会自动迁移。
- 修正「`Z/RZ` 右摇杆 + `BTN_TL2/TR2` 数字扳机」布局：右摇杆不再被误当扳机，数字扳机自动转换为模拟轴，并支持 LT/RT 交换。
- 支持只有标准手柄按键、没有 `EV_ABS` 轴的纯数字手柄；扫描范围从 event0–63 扩至 event0–127。
- 自身虚拟设备仅在 sysfs 确认为 virtual input 时排除，避免真实 Xbox 等同名、同 VID:PID 的物理手柄被误排除。
- 物理手柄断开或读取失败时释放全部虚拟按键、居中摇杆并归零扳机，避免星铁中按键卡住。
- 自定义轴映射增加来源范围校验，独占失败日志明确提示可能产生双重输入。

### 验证

- NDK r26d 三架构静态编译通过，Gradle `assembleRelease` 通过。
- 本轮设备识别与界面逻辑尚未完成真机复验；X5 Lite 仍建议深蓝灯原生 HID 模式 + `auto`。

## 0.3.0 — 2026-11-07

「通用身份 + 扳机修复」版本。借鉴 GitHub 上 `SonicDX12/SteamController-Android`、`misakidebugged/Virtual-Xbox-Controller-Android`、`BoredNewCoder/8bitdo-xbox-bridge`、`MohamedBechirMejri/kishi-controller-bridge` 的公开实现。

### 修复

- **LT / RT 扳机偶发错位**，三个叠加根因：① 内置 `redmi` / `android` Profile 把 `ABS_GAS`（右扳机）与 `ABS_BRAKE`（左扳机）左右写反（Linux gamepad 规范与 AOSP `.kl` 均为 BRAKE→LT、GAS→RT）；② `auto` 只看「有没有 GAS/BRAKE」就套固定轴表，同一虚拟轴可能被多个物理轴写入，出现推右摇杆触发扳机；③ 扳机轴缺 `EVIOCGABS` 时 `scale_value` 原样转发 0..255，在 0..1023 的虚拟轴上只能到四分之一行程。
- 改为在连接时按实际 `EV_ABS` / `EV_KEY` 能力构建绑定表，**一个虚拟轴只接受一个物理源**，未绑定轴直接丢弃，并打印 `bind LX/LY/RX/RY/LT/RT` 表供排查。
- 扳机新增静止值归一（有符号轴静止为 0 而非 min，避免常半按）、量程自适应、运行时二值判定（薄膜开关不再跳变）、`--trigger-swap` / `--trigger-invert` / `--trigger-mode`，以及 `BTN_TL2` / `BTN_TR2` 按键式扳机转模拟轴。
- 按钮式十字键现在对所有 Profile 都转换成 `ABS_HAT0X/Y`（此前仅 `switch` 生效）。
- 创建虚拟轴时补发 `UI_SET_ABSBIT`，与 AOSP / 同类项目一致。
- `looks_like_gamepad()` 改用**当前选中身份**排除自身虚拟设备，切换身份后不会再把自己当物理手柄独占。
- App 设置页新增身份、扳机模式、LT/RT 交换与极性反转；帮助文案不再写死「虚拟 Xbox 360」。

### 新增

- **虚拟设备身份预设**：`xbox360`（默认，已验证星铁）、`xboxone`、`xboxbt`（`Xbox Wireless Controller` / `045e:0b13` / `BUS_BLUETOOTH`）、`ds4`（`054c:05c4`）、`dualsense`（`054c:0ce6`）。后三者对应原神 5.5 与《鸣潮》官方公布的手柄型号，属**实验性**，需真机验证游戏是否额外校验系统蓝牙配对列表。
- `--list` 增加 `layout=` 字段（推断的 LT / RT / 右摇杆来源），启动日志打印完整绑定表与身份。
- `--legacy-mapping` 保留旧 Profile 轴表作为逃生口；`--config` 的 `axis` 规则仍可覆盖自动绑定。
- 构建：`app/build.gradle` 支持 `CSR_DEBUG_KEYSTORE` 环境变量复用项目固定 debug 密钥，本地 release 包可与 0.2.3 覆盖安装（不设该变量时沿用 Gradle 默认密钥，仅供 CI 校验）。

### 说明

- 版本 `0.3.0` / versionCode 6；三架构二进制已用 NDK r26d 重新静态编译，APK 仍为 debug 签名。
- 震动（`EV_FF`）、陀螺仪、按前台 App 自动切换身份仍未实现，属下一阶段。
- 本机无连接设备，0.3.0 的扳机修复与身份切换**尚未真机复验**，请按 App 帮助文案与日志 `bind` 表核对。
- **勘误（2026-11-07 联网核实）**：上文把《原神》列为「需换身份攻克」的目标，现已确认社区反馈中《原神》《绝区零》《明日方舟：终末地》多能直接识别 REDMI 手柄的**原生模式**（`045e:0b13` 与 Xbox Series / One 蓝牙控制器同 VID:PID；绝区零与终末地更是「任意手柄按键」的通用检测）。这三款应**先关桥**直连——开桥会独占物理手柄并多出一个虚拟手柄，反而容易双重输入。桥的定位收窄为「星穹铁道这类按设备名白名单的游戏」，身份预设主要留给《鸣潮》及未来白名单变动。详见 [兼容性说明](docs/COMPATIBILITY.md) 第 8 节。

## 0.2.3 — 2026-11-06

- 修复「刷新状态」/「设备列表」/「关闭浮层」三个快捷按钮点击后看似无反应：补齐即时与结果 Toast 反馈，执行结果不再只写入默认折叠的日志区；手动扫描显示「发现 N 个手柄」。
- 手动刷新不再被 3 秒自动刷新的互斥标志吞掉；`execAsync` 增加异常保护，保证回调一定执行、互斥标志不会永久卡住后续操作。
- 点击提示会先取消上一条再显示新提示，连续点击时不再排队错位或停留在旧文案。
- 构建：Gradle 的版本号同步为 `0.2.3`（versionCode 5）；CI 改用 runner 预装的 Android SDK，去掉不稳定的第三方 setup action，CI 只做构建校验，Release 附件由维护者签名后上传（CI 生成的 debug 密钥每次不同，不适合覆盖安装）。

## 0.2.2 — 2026-11-06

修复插件页面相关缺陷。

- **设备列表为空**：App 刷新列表 / 启动桥时会 `cp` 覆盖正在执行的二进制，Linux 返回 `Text file busy`，导致 `--list` 根本没执行。改为写临时文件后 `mv` 原子替换（`rename` 可替换忙碌文件，运行中的进程保留旧 inode）。
- **停止后状态残留**：桥停止时状态文件仍保留上一次的物理手柄名，状态卡会错误地亮绿灯。native 停止时清空物理设备字段，App 也只在桥进程存活时才判定为已连接。
- **列表不随插拔更新**：状态显示已连接手柄但列表为空时，每 10 秒自动重试一次扫描。
- 提示语不再限定「PC/Xbox 模式」（有线手柄不适用）；手动选择非 `auto` 方案时在摘要追加「摇杆错位请改回 auto」提示。

## 0.2.1 — 2026-11-06

- **状态误判**：桥进程被系统回收后状态文件仍停在 `running` / `waiting`，App 误以为在运行，点「启动」实际执行的是停止。状态命令现在同时用 `kill -0` 校验 pid 存活；UI 会如实显示「未运行」并提示重启。
- **重启受阻**：启动前先清理旧 / 僵死实例，避免单例锁阻止重新拉起。
- `auto` 把「`GAS`/`BRAKE` 扳机 + `Z`/`RZ` 右摇杆」这类通用 Android 布局标为 `android`（映射与 `redmi` 等价），避免非 REDMI 设备显示误导性标签。
- 文档补充 X5 Lite 实测轴布局，以及「桥启动后需完全退出游戏重进」的说明。
- 真机复验：盖世小鸡 X5 Lite 经桥接后被《崩坏：星穹铁道》正常识别。

## 0.2.0 — 2026-11-05

本次为通用化重构（v2 架构）。

### 新增

- **通用手柄自动发现**：扫描 `/dev/input/event*`，按 `EVIOCGNAME` / `EVIOCGID` / `EVIOCGBIT` 判定，排除触屏、传感器与自身虚拟设备。
- **Profile 体系**：`auto` / `redmi` / `xbox` / `ps` / `android` / `switch` / `generic`，按设备名 / VID:PID 或轴布局自动选择，支持 `--config` 自定义映射。
- **轴线性缩放**：依据物理 `EVIOCGABS` 的 min/max 映射到虚拟 Xbox360 轴范围。
- **独立常驻**：`--detach`（fork + setsid）脱离 App 与 Shizuku 生命周期，stdio 全重定向；pid 文件 + flock 单例；热插拔自动重连、虚拟设备不掉线。
- **状态 JSON**：供 App 读取的四路灯状态与错误信息。
- **完整参数**：`--list` / `--device` / `--profile` / `--config` / `--prefix` / `--no-grab` / `--detach` / `--stop` / `--help`；`EVIOCGRAB` 独占。
- **App 新 UI**：状态卡片四路灯、一键启停、已发现手柄列表与选择、Profile 选择、开机自启与独占开关、可折叠日志。
- **开机自启**：`BOOT_COMPLETED` 接收者 + 短暂前台服务轮询拉起；通知栏控制与快捷设置磁贴。
- **多 ABI**：按 `Build.SUPPORTED_ABIS` 从 `assets/bin/<abi>/uinput_x360` 选二进制（`arm64-v8a` / `armeabi-v7a` / `x86_64`）。
- **工程化**：Gradle（AGP）构建、CMake/NDK 脚本重建 native、GitHub Actions CI、`scripts/` 一键构建脚本。

### 说明

- 未 root 时设备重启后仍可能需要 Shizuku 重新启动一次；启动后桥独立常驻，直到设备重启前都不需要再开 Shizuku / 无线调试 / App。
- **真机复验（2026-11-05）**：REDMI 游戏手柄（蓝牙 PC / Xbox 模式）在 v0.2.0 下完整跑通，虚拟设备被系统识别为 `GAMEPAD`，游戏设置出现「切换控制模式」。其它手柄仍未逐一实测。
- 真机验证期间修复：静态二进制改用 API 34 sysroot 编译（低版本 sysroot 会被 ARM64 Bionic 以 TLS 段对齐不足拒绝）；手柄扫描排除带 `INPUT_PROP_DIRECT` 的触摸屏 / 手写笔设备，避免误判后被错误独占。

## 0.1.0 — 2026-11-03

初版，验证方案可行性。

- 单手柄转发：把 REDMI 游戏手柄事件转发为 `Microsoft X-Box 360 pad`（`045e:028e`）虚拟设备。
- 借 Shizuku shell 权限运行静态编译的 `uinput_x360`，使《崩坏：星穹铁道》出现「切换控制模式」。
- 手工构建：`aidl` → `javac` → `d8` → `aapt2` → `zipalign` → `apksigner`。
- App 为四按钮简易界面（启动 / 停止 / 列表 / 关于），无 Profile、无常驻、无自启。

### 已知不足

- 仅支持单一固定手柄、无轴缩放、无独立常驻、无开机自启、无 CI，均已在 0.2.0 解决。

## 版本对比

| 能力 | 0.1.0 | 0.2.0 |
| --- | --- | --- |
| 手柄支持 | 单一固定 REDMI 手柄 | 通用自动发现 + 7 个 Profile |
| 轴处理 | 原样转发 | 按 min/max 线性缩放 |
| 进程生命周期 | 跟随 App / Shizuku | `--detach` 独立常驻 |
| 单例与热插拔 | 无 | pid + flock、自动重连 |
| 开机自启 | 无 | 广播接收者 + 前台服务轮询 |
| UI | 四按钮 | 状态卡片四路灯 + 列表 + 日志 |
| 构建 | 手工链路 | Gradle + NDK 脚本 + CI + scripts |

## 升级提示

- 从 0.1.0 升级无需迁移数据；首次启动会重新释放对应 ABI 的 `uinput_x360` 二进制。
- 升级后建议重新执行一次「一键启动」，并确认状态卡片四路灯全绿。
- 升级后原有的开机自启、独占、Profile 偏好建议在新 UI 中重新确认一次。
