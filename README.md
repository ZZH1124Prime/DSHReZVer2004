# DSHReZVer2004

同一仓库维护 Ubuntu 20.04 amd64 桌面端与 Android 8.0+ 手机端。桌面端基于 [DeepSeek Harness 0.3.0-rc.4](https://github.com/deepseek-ai/deepseek-harness/releases/tag/dsh-v0.3.0-rc.4) 开发。项目独立维护，未获上游背书。上游仍为预发布版。请先在无敏感内容的独立工作区验证权限和恢复行为。

**发布文件与源码分开保存。** Ubuntu 20.04 amd64 的正式包为 `dist/ubuntu/dshrezver2004_0.3.0~rc.4+z1.5-25_amd64.deb`，手机包为 `build/android/release/DSHReZVer2004-Android-0.7.13.apk`。两个路径均从项目根目录算起。Git 仓库不包含安装包、签名私钥或个人数据。 [安装和启动](#安装和启动) 使用系统软件安装器或 apt。个性化主题、应用图标、单字 D 托盘和管理界面沿用方刻版。新安装默认准备局域网和蓝牙，设置连接密码后才开放对应的私有入口。已有通道配置保留，模型直连默认关闭。[验收记录与待测项](docs/acceptance.md) 区分系统包验证和此前界面实测。

桌面实现位于 `src/`，Ubuntu 安装规则位于 `debian/`，手机端位于 `android/`。上游核验共用 `scripts/upstream.py`，私有传输契约见 [transport.json](src/plugins/private-entry/transport.json)。配套发布时，DEB、APK 和各自的 SHA256 文件随同一个版本标签分发。只提交源码、资源、锁文件、测试和文档。

## 架构

桌面窗口、浏览器、CLI 和已授权的手机连接同一用户级 Web Host。桌面壳使用固定版 Electron 44.11.5 和上游完整 Web 前端。参考上游 apps/desktop 的 Windows 标题区、侧栏、会话、工具、设置和审批界面，使用 Linux 原生窗口控件。自带浏览器后备入口。CLI 直接调用这个 Host 的原生认证 RPC。插件控制在本机桌面和 CLI 共用，未向网页、手机或公网提供系统管理 API。

- 核心 Web Host 只监听 IPv4 回环 127.0.0.1 的 32084 端口，使用 systemd 用户服务 dshrezver2004.service。默认工作区和配置根目录均与原版分开。
- 关闭窗口时，已连接的指示器保留在面板。通过托盘的「显示界面」恢复。桌面环境决定单击是弹出菜单还是激活图标。没有可用托盘时退到任务栏。也可以再次点击应用菜单。托盘提供「模型直连」「手机连接」「打开 CLI」和「退出」。选择「退出」直接关闭窗口和托盘，保留 Host。需要停服时执行 service stop --idle。
- 切换前端只改变交互入口。进程和权限仍归同一 Host 管理。关终端不会随之停止用户服务。整机断电、完整注销、用户管理器退出时不保证常驻。安装不启用 linger，不改开关机策略。
- 不内置外部记忆或大脑服务。插件只在 Host 启动时装配。日常控制用本机用户权限，不需要 sudo。

## 从源码构建

在 Ubuntu 20.04 amd64 使用已有的 Bash、Python 3.8+、Git、curl、tar、xz、unzip、gdk-pixbuf-thumbnailer、C 编译器、libc 开发头文件、dpkg-deb 和 desktop-file-validate。准备数 GB 临时空间。构建脚本不安装系统软件。

```bash
bash debian/build.sh
(cd dist/ubuntu && sha256sum -c *.deb.sha256)
```

构建脚本检查官方标签 dsh-v0.3.0-rc.4 对应的完整提交 22a53e17f6b4c38096bfa655da76c46f2f9887b3。上游代码在单独的 upstream 目录中保持干净。运行时代码取自对应的 npm 发布物，锁定版本与 SHA-512。发布物未提供 gitHead，提交与包通过版本及分开的校验值固定。依赖按 package-lock.json 从锁定的 npm 镜像获取。构建目录拥有独立 HOME 和缓存，不使用宿主 npm 缓存或全局安装。重复构建时旧依赖与暂存目录保留在 build 下。

上游要求 Node ^24.22.3 或 >=26.13.1。包内固定 Node 24.22.3、pnpm 11.28.5、原生模块和工具。无需替换系统 Node 或 glibc。scripts/customize.py 只修改待封装副本，锚点数量变化即停止。scripts/static.sh 校验 Python、JS、桌面文件、RPC 接口、插件声明和变更摘要。固定依赖可用于重建，不承诺 npm 解包及文件时间戳跨机器逐字节相同。

桌面和 Android 的源码校验共用 `scripts/upstream.py`。更新上游时，先核对官方标签、完整提交、npm 版本与包摘要，再对干净的 Linux amd64 依赖树运行 `python3 -I scripts/upstream.py --reference`。逐项复核依赖差异、补丁名称、品牌资源、隐私配置和手机接口后再更新基准摘要。Debian 封装会在最终裁剪后执行 `--payload` 检查，离线封装也使用同一基准。

P2P 使用 [iroh-ffi v2.0.0](https://github.com/n0-computer/iroh-ffi/tree/ea9c213ac66d898a4c650c8ae6194ad2a6ed8ccb) 和仓库内的 Cargo.lock。构建机需要 Rust 1.93.0、C/C++ 工具链、binutils 和 pkg-config。Linux 在 Ubuntu 20.04 上由 `scripts/iroh.sh` 从固定提交编译 Node 原生组件，禁用自动端口映射，检查 GLIBC 版本并用包内 Node 试加载。无需用户另外安装 Rust 或手机连接软件。Android 绑定、四种 ABI 的原生库及构建依赖见 [iroh.lock](android/iroh.lock)。手机最低 API 26，原生组件要求 API 24。

如果已经准备好固定版本的 build/carved-pkg 暂存树，可以执行 bash debian/build.sh --prepared 封装。完全离线构建还要保留 build/p2p/iroh-ffi 对应源码和 Cargo 依赖缓存。每次发布先递增 debian/revision 中的整数。已有同版本包时会在重建依赖前退出。系统包构建直接使用准备好的文件树，省去另行压缩旧预览包的步骤。可执行 bash debian/build.sh --upgrade-check 生成下一修订的内部样本，再执行 bash tests/debian/install.sh 用独立数据库测试安装、升级和卸载。内部样本不分发。

主题覆盖侧栏、对话、设置、远程连接、手机登录及配对、本机管理、错误恢复和托盘菜单的操作图标。GNOME 管理原生菜单的背景、文字样式及是否显示图标，程序不会切换系统主题。终端沿用用户字体和背景，只有本地交互 shell 使用标题与提示符配色。NO_COLOR、TERM=dumb、管道和 JSON 输出保留纯文本。界面测试仅创建临时回环 Host 和不可见的隔离渲染器，截图保存在 build/brand-proof。

## 安装和启动

在 Ubuntu 20.04 amd64 桌面上使用「软件安装」打开本地 deb，或在项目根目录执行下列安装命令。只有系统软件包安装需要管理员权限。

```bash
sudo apt install ./dist/ubuntu/dshrezver2004_0.3.0~rc.4+z1.5-25_amd64.deb
```

安装结束后关闭终端，在应用菜单中打开 **DSHReZVer2004**。安装过程不会打开界面。更新后首次从菜单启动时，会请求已核实的旧版本托盘进程退出，以便加载新版界面。请先保存未发送的草稿。菜单入口自动检查本包的用户服务，旧 Host 空闲时自动切换到新版。正在处理任务、队列不空、存在待审批或无法核实状态时会保留原进程。空闲后再从应用菜单打开即可复查。主动选择回退的版本继续保留。

正常桌面入口脱离终端运行。诊断时可用 `dshrezver2004-desktop --foreground` 查看原始输出，或用 `dshrezver2004-desktop --browser` 启动后备浏览器。默认桌面日志保存在用户专用的 `$XDG_RUNTIME_DIR/dshrezver2004/desktop.log`，请勿直接分享。管理命令为 `dshrezver2004 status` 和 `dshrezver2004 doctor`。

首次运行会校验并建立用户级运行时快照，系统安装与每个用户快照分别预留约 1.3 GiB。已识别的 z1.1 旧启动器和用户服务文件会备份至 ~/.local/state/dshrezver2004/apt-migration-*，其中 before.json 记录迁移前的链接及路径。对于来源不明的同名服务，程序会停止迁移并报告路径。独立试用实例保持原样。安装、升级和卸载均不会进入用户目录或自动中断当前 Host。

登录时由用户主动点击。桌面仅接受当前本机主窗口发起的一次性授权请求，通过系统默认 HTTPS 浏览器打开经过校验的 DeepSeek Platform 授权页。原 Host 处理回环回调、状态核对和凭据保存。未设置默认浏览器时可复制登录链接，在本机浏览器中打开。不要将授权链接转发给他人。

可执行 dshrezver2004-desktop --gpu-check 检查实际硬件、WebGL 像素回读和硬件合成。该命令使用隔离的隐藏窗口，无需运行 Host。X11 的 NVIDIA 环境使用 Chromium 原生 GPU 缓冲区。这里的 GPU 用于本机桌面显示，使用 DeepSeek 云端模型时推理在服务器完成。

在设置中输入模型密钥，或用下列本机终端命令交互录入。不要把密钥放在命令参数、截图或仓库中。

```bash
app=/usr/bin/dshrezver2004
"$app" credential status
"$app" credential set
"$app" shell
```

这条 CLI 路径使用上游 Web 配置与原生审批策略。rc.4 的 [headless 配置](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.4/packages/bundle/headless/cordis.patch.yml) 停用交互式凭据存储，因此没有在 Host 失败时另起原版 headless 争用会话。默认工作区写权限仍受 DSH 沙箱和操作系统限制。

## 独立管理与恢复

下表使用 CLI 子命令。通过 shell 交互执行，或在前面加上 /usr/bin/dshrezver2004。任何时刻都可用 help 查看可用命令。

| 现象 | 推荐操作 | 依赖 |
| --- | --- | --- |
| 窗口打不开 | version、status、doctor、logs -n 50、receipts | CLI 可独立执行，Host 可离线 |
| 模型不响应 | credential status，然后按需 doctor --network | 凭据状态来自 Host。默认不发网络请求，显式探测只做 DNS、TCP 与 TLS |
| 服务已停止 | service start，失败限流后先修复再 service recover | systemd 用户管理器 |
| 计划内重启 | 停止各端新提交，再执行 service restart --idle 或 service stop --idle | 活跃任务、积压队列或待审批会阻止操作 |
| 进程完全无响应 | service emergency-stop --ack-unknown | 仅本包进程经身份核验且 RPC 不应答时，明确接受中断风险才停止。之后检查外部结果 |
| 配置错误 | config check 校验。确认工作正常时 config save。无法启动时 config restore 后检查，再手动启动 | 保存需要就绪 Host，恢复可离线。快照只含插件配置 |
| 磁盘不足或属主错误 | doctor 查看剩余空间、敏感文件权限、归属和可写性。logs --export report.json 导出分类 | 不自动删除数据、修改权限或提权 |
| 需要回退 | versions 查看版本，停服后 rollback 或 switch 版本号，最后 service start | 目标包文件清单与配置须通过验证 |

桌面崩溃或退出后，本机 CLI 和已启用的手机连接仍可访问同一 Host。Host 异常退出时，内置手机接入端一同断开，systemd 在 4 秒后尝试重新拉起。手机在应用运行期间自动重连并核对原会话。连接中断期间手机无法区分主机掉电、网络故障和服务退出。90 秒内最多允许 6 次启动，触发限流后需人工排障。托盘切换、CLI 连接和登录本身不重放任务。收到中断、回执未知或工具结果未知时先核实磁盘与外部系统。执行过紧急停止后，保守地要求已有会话走显式接续。

### 会话和审批

```bash
"$app" list
"$app" new --request-id local-demo-001
"$app" show "$sid"
"$app" send "$sid" --request-id local-demo-002
"$app" cancel "$sid"
"$app" approvals "$sid"
"$app" approve "$sid" "$event" --once
"$app" deny "$sid" "$event"
"$app" resume "$sid" --checked --request-id local-recovery-003
```

上面的 sid、event 分别取自 list 和 approvals。发送命令从标准输入读取新指令，返回受理回执。show 查询最近答复和状态。取消只中断当前回合，保留原队列。审批只针对原生 owner 事件流刚交付的指定事件，一次授权或明确拒绝。已失效、别端先决议或无实时事件时不补签。最终以 show 中的 approval_decisions 为准。

本机 CLI 也能浏览历史和调整单个会话。调用方从 `list`、`workspaces` 和 `models` 取得 ID，从 `show` 取得 seq。模型清单不返回凭据。以下命令是各自独立的用法示例。

| 目的 | 命令 |
| --- | --- |
| 在已有工作区发起任务 | `new --workspace ID --request-id 独立请求号`，从标准输入读取问题 |
| 浏览上一页、搜索 | `history SID --limit 20`，用返回的 `--through 序号 --before 序号` 继续翻页。用 `search 关键词 --offset 0 --limit 20` 检索 |
| 等待变化 | `wait SID --after 序号 --seconds 8`，返回原因、当前序号、执行及待处理状态 |
| 修改标题或本会话模型 | `rename SID 新标题 --seq 序号`、`model SID 供应商ID 模型ID --seq 序号`，须空闲且序号仍匹配 |
| 整理会话 | `pin SID`、`unpin SID`、`archive SID`、`unarchive SID` |

这些命令使用本机用户的既有授权。命令行参数可能被保存在终端历史中，请勿将秘密放进标题和搜索词。浏览器 OAuth、图形文件选择和系统授权仍由用户在相应界面完成。向手机授予设备权限不会授予上述本机控制命令。

CLI 未指定工作区的新会话会登记在本地工作区，展开侧栏对应的工作区即可找回。已有旧配置指向本包以外目录时，CLI 只登记自己的隔离工作区，不自动迁移历史。

CLI 读取持久化游标、队列、运行状态和待处理交互。Host 在最后一次同步入队前再次核对游标与空闲状态。会话忙或游标已变更时拒绝提交，GUI 仍保留上游的队列操作。CLI 在发请求前先写入本地回执账本。相同请求号和内容仅查询既有记录，不重发。相同请求号配不同内容会被拒绝。冷会话、历史工具结果未知、上次中断均须核实后以 resume --checked 提交**新的指令**。该保护不能撤销已发生的外部写入，也不等于外部系统保证恰好执行一次。

## 插件

主界面右上角的「模型直连」「手机连接」「CLI」分别打开独立窗口，托盘提供相同入口。重复打开会唤回已有窗口。托盘退出时，这三个窗口随桌面一同关闭，独立启动的终端、Host 和手机连接不受影响。手机连接和模型直连分别开关。局域网和蓝牙无需填写网址。使用 HTTPS 或自建中继时，填写地址后按回车或移开焦点。授权前先确认该地址确有限制设备访问。界面保存后等待会话、队列、审批和当前会话设置操作结束，再尝试应用。共享 Host 重载时连接会短暂中断。CLI 仍支持先暂存再显式执行 reconnect --idle。

两个插件均声明 API 1、兼容上游 0.3.0-rc.4。status、preflight、diagnose、configure、select、enable、disable、restore、reconnect 共用本机实现。select 可选已安装且清单校验通过的兼容版本或 bundled。禁用时回到随包版本。可独立选择接入传输与直连适配器。设备授权、审批、会话写入检查始终使用当前 Host 随附的 scope.mjs 和网关补丁。中继与手机仍需兼容对应的传输协议。更新 Host 授权策略需要更新桌面包。升级上游时需复查插件契约、补丁锚点和回归脚本。

### Android 独立客户端

Android 8.0 及以上使用原生客户端 0.7.13，versionCode 22。传输前在 APK 所在目录执行 `sha256sum -c DSHReZVer2004-Android-0.7.13.apk.sha256`。保留原应用，直接用系统安装器更新。请先升级桌面至 Ubuntu 修订 25，再更新手机。P2P 与空闲速率采样需要修订 25 的 Host。沿用 0.5.0 至 0.7.12 的设备目录和历史，已有私有 HTTPS 设置继续工作。已经信任的同一电脑在局域网和蓝牙之间切换时复用已保存的身份。电脑轮换密码、解除配对后需重新认证。证书变化时须重新核实电脑身份。

在「设置 → 通知」管理回答完成、后台连接与生成、工具审批三个渠道。Android 13 及以上需允许通知。当前正在查看的会话完成时不另行提醒。离开后，点完成通知可打开对应会话，通知不含问题或回答。工具审批仍须回到会话内操作。

远程电脑已连接或正在手机生成时，Android 前台服务维持连接或保存进度。网络断开时最多自动重试三次。后台不扫描设备、不测速、不请求保持亮屏。系统强制停止、省电策略和 Android 15 的数据同步时限仍可能中断服务，重新进入时核对已保存的回执或片段，不自动重发。应用允许截屏和录屏，分享前请检查是否含有敏感内容。

- **远程对话**。白骨状态下在手机选择电脑或填写地址，输入这台电脑的连接密码，点「连接」。手机用系统密钥库保护独立设备凭据，后续从「设备空间」点选电脑或重新查找同一电脑，均优先使用设备凭据。连接密码不存手机、不放备份。电脑模型 Key 始终留在电脑。中断后先读原会话，按请求 ID 核对，不回放指令。
- **远程模型**。打开电脑会话，在输入框下方点模型切换本会话模型。点顶栏「远程对话」或「设置 → 模型与提供商」管理配置。切换模型只影响当前会话。对允许管理设置的设备，Host 在提交时核对会话、目标设备、配置版本和短期授权。可以追加自定义提供商和首个模型，或给支持追加的提供商添加模型。电脑的原生设置会立即更新。手机仅提交本次在「电脑 API Key」手动填写的新凭据，不读取或替换电脑已有密钥，也不转用手机密钥。拒绝、断线或冲突后先回读再操作。工具审批保持原有策略。
- **输入与附件**　点「＋」从相册、文件或系统相机选择内容，在发送前可移除。每条最多 4 件，共 8 MiB。图片支持 JPEG、PNG、WebP。远程附件按授权设备和会话分片上传，转交原生 DSH，支持图片、UTF-8 文本与 PDF。文件接收成功不代表当前模型能直接理解所有文件。独立聊天仅支持 UTF-8 文本及具备图像输入能力的模型，默认 DeepSeek 模型中 [Flash 支持图像](https://api-docs.deepseek.com/guides/vision/)，V4 Pro 不支持。模型不支持时保留当前草稿供切换，不会自动转发给另一服务商。未发送附件保留在内存，退出进程后须重新选择。
- **蓝牙重连**　从「菜单 → 设备空间」选择已配对的电脑。等待握手时可以取消、换设备或切到本地。连接失败后自动重试最多三次。已撤销或密码已更改时，重新输入该电脑的连接密码即可，无需清空其他电脑记录。蓝牙关闭或权限被拒绝时，恢复系统蓝牙或对应权限后再点重试。
- **会话历史**　按设备和工作区的自然日分组，最近活动在前。默认展开手机前 20 条、电脑前 50 条，点击日期栏切换该日展开状态。远程用电脑已有标题，本地只取首条问题的开头，不为标题单独调用模型。每次切换模式进入空白对话，点历史才打开旧会话。打开后从最近几轮开始，向前滚动自动分段加载，独立聊天可用右侧刻度跳转。思考默认折叠，慢连接点开时读取，快连接空闲时可预取一条短内容。
- **历史搜索**　独立聊天在手机检索本地标题和正文。远程使用电脑已有标题、工作区、会话 ID 和原生会话搜索。原生全文索引未启用时不检索正文，客户端不代为开启索引。搜索结果点开后同样从最近内容开始。
- **连接质量**　设备空间显示当前通道最近几次有效请求的应用层延时和有效载荷速率。单位为 ms 与十进制 MB/s。优先使用已有请求。页面前台可见且通道空闲时，最多每 20 秒补测一次 8 KiB 合成载荷。退出页面或进入后台会停止主动采样和刷新。每台电脑按设备身份和地址保留最多 12 条最近读数，过期或离线的值用灰色显示，无样本时显示空值。不会为了测速连接其他电脑或调用模型。

- **独立聊天**。双击右上角白骨进入独立聊天，长按蓝眼回到远程对话。蓝眼表示手机直连模型 API，白骨表示远程电脑。点「独立聊天」或「设置 → 模型与提供商」管理本地模型，默认使用 OpenAI Chat Completions 访问 https://api.deepseek.com 。提供商保存协议、Base URL 和手机 API Key，同一提供商可添加多个模型。新建官方 DeepSeek 模型的上下文和最大输出默认为 1M 和 384K，分别表示 1000000 和 384000。已有配置保留原值。选 Anthropic Messages 时官方地址为 https://api.deepseek.com/anthropic 。自定义地址须使用可信的 HTTPS 服务。换到不同服务地址时需重新输入对应 Key。上下文按 UTF-8 字节保守估算，保留输出预算。支持的官方 DeepSeek 模型会请求思考，返回的公开思考按消息折叠。兼容服务没有返回该内容时不生成占位。仅发送本次输入、主动选择的附件和本地本会话近期完整问答，不发送先前思考、未完成回答或电脑上的数据。独立聊天不执行工具。网络异常保留已生成的片段，由用户主动重试。已到达服务商的调用仍可能产生费用。

设备凭据与回执沿用 Android Keystore 保护。蓝眼另用独立密钥与禁止备份的加密分轮文件，卸载或擦除应用数据会丢失本地记录。普通消息使用原生 Markwon，超长段落分页阅读。Z1 桌面超长代码块保留原文和复制，超过 32768 个字符后使用纯文本显示以控制布局开销。

设备空间保存多台电脑，每次连接一台。连接状态来自该设备最近的活动，超过 60 秒显示状态未知，未选中的电脑不轮询。切换会结束原租约或停止续租。新建远程会话默认跟随电脑上选中的会话所属工作区，无当前选择时采用最近使用的工作区。可在手机的「设置 → 新会话工作区」选定电脑已有工作区。旧工作区和历史保持原位，归档和删除整个工作区均未开放给手机。蓝眼中可单独确认删除当前手机对话。

协议由私有插件的 rez/mode capabilities 提供。协议 v2 通过 chat.create、takeover.device、providers-v1 声明新建会话、会话授权和模型配置能力。旧客户端的租约可继续核对和释放，新客户端没有单独的接管模式。Host 签发身份并校验权限。手机用 Host ID、签发的设备 ID 和会话 ID 共同核对回执、草稿与页面。未开放主机密钥、任意设置、脚本或插件操作。

「设置 → 加密备份与恢复」可导出当前地址和当前选中模型的提供商配置（不包含整个模型列表），选择后才包含手机 API Key。可读取旧版加密备份。使用至少 12 个字符的口令。恢复时可以逐项选择。配对凭据、聊天记录、设备目录及电脑 API Key 不进入备份，卸载后须重新输入连接密码。

首次从源码构建 Android 前，请先按上文构建桌面版，确保已有对应提交的 upstream 目录。Android 构建使用 JDK 17、Android SDK 35、Build Tools 35.0.0、Gson 2.10.1。可通过 JAVA_HOME 和 ANDROID_HOME 指定工具目录。构建脚本按 `android/components.lock` 和 `android/iroh.lock` 从 Maven Central 获取缺少的依赖并核验摘要，不依赖 Gradle 缓存。离线构建可以预先把锁定的 JAR 和 AAR 按两个清单分别放入 `build/android/components/` 和 `build/p2p/maven/`。GSON_JAR 仍可显式指定同版本本地文件，摘要必须匹配。运行 bash android/build.sh --unsigned 验证原生界面编译。运行 bash android/check.sh，使用独立回环 TLS、模拟模型和私有接入插件验证流式接续、丢回执、审批及设备撤销。使用双栈回环的机器还可运行 `bash android/check.sh --roam` 检查限速、切换通道和长历史读取，运行 `bash android/check.sh --hosts` 检查多台电脑的会话隔离，运行 `bash android/check.sh --multi` 验证 30 个合成设备的并发接入。执行 `bash android/check.sh --p2p` 会按需编译测试机的 JVM 原生绑定并验证真实 QUIC 连接、登记、撤销及通道回退。执行 `QA_CONSOLE=1 python3 -I android/tests/controlled.py` 可在隔离 Host 验证 CLI 的会话命令。

发布时保留包名 `io.github.dshrezver2004.phone`。0.1.0-test 使用不同测试证书，请从新签名的首包开始安装。在 android/AndroidManifest.xml 明确递增 versionCode 和 versionName 后运行 `android/build.sh --release`。签名文件、口令及已用版本计数保存在用户私有目录，需由所有者安全保管同一份备份。构建仅核对 android/release-cert.sha256 中的公开指纹，缺少签名时停止。发布包位于 build/android/release，不要分发整个构建目录。`android/build.sh --upgrade-check` 使用下一个递增编号生成内部验证副本，也会占用该版本号。使用 `python3 -I android/verify-release.py 旧包路径 新包路径` 校验两个 APK 的清单和签名。此检查不包含真机覆盖安装。

### 手机私有接入

**快速帮助**

| 场景 | 操作 |
| --- | --- |
| 首次连接 | 电脑点右上角的手机图标并开启「手机连接」，设置「连接密码」。手机「查找电脑」选设备，输入密码。局域网或蓝牙首次连接请核对电脑指纹。 |
| 离开电脑前 | 电脑「导出连接信息」，可信传到手机，在「查找电脑」中「导入电脑连接信息」。已配置可信私有 HTTPS 的电脑也可直接输入地址。跨网仍需可达的私有入口或自建中继。 |
| 切换电脑 | 「设备空间」点已保存的电脑。添加其他电脑用「添加设备」。不必重复输入密码。 |
| 密码已更换 | 选原电脑，连接失效后输入新密码。旧设备凭据和会话授权失效。 |
| 局域网 IP 变了 | 选中原电脑，在「⋯ → 切换通道」填新 IP。「重新连接」优先复用已认证凭据。证书不匹配时先核实电脑身份。 |

**首选局域网。** 电脑「手机连接」选择「局域网与蓝牙」或「局域网」并开启手机连接。待设置生效，点击「设置密码」，输入电脑独立的连接密码并点「确定」。更改密码也使用这个入口。密码至少 12 个字符，最多 256 字节。手机连接同一路由器的普通 Wi-Fi，打开「查找电脑 → 局域网 · 自动查找」，也可以直接输入电脑显示的 IPv4 地址。首次点「连接」会显示 8 组连接指纹。逐组对照电脑「手机连接」，完全一致才确认。后续复连会自动核对完整指纹。

只有启用局域网时才会在物理网卡的 RFC 1918 IPv4 地址绑定 TCP 32085。仅接受同一子网的私有来源。Avahi 可用时通过指定网卡发布 _dshrez._tcp，发现结果只用来选择地址。访客网络、无线隔离、防火墙、组播过滤或系统路由都可能阻断连接，应用不修改这些设置。禁止向公网映射 32085 或 32084。

**离开电脑前可以导出一次连接信息。** 设置连接密码后，在电脑「手机连接」点「导出连接信息」，把 JSON 原文件通过自己可信的方式传到手机，例如 USB。它只记录公开的电脑 ID、完整证书指纹、私有 IPv4 地址和已配置的中继域名。它是身份凭据的核对依据，须防止被替换，勿从陌生人或不可信网页接收。文件不含密码、设备令牌、会话和模型密钥。

手机点「查找电脑 → 导入电脑连接信息」，从系统文件选择器打开本人导出的文件，选择 IP、蓝牙或已配置的中继，输入连接密码。手机先校验电脑证书和 Host ID，随后才发送密码。首次通过自建中继认证也可用这个流程。不导出时仍需当面核对首次指纹，或使用已受信任的私有 HTTPS 域名。导入文件本身不会建立网络通路。密码轮换后须重新认证，证书变化则须先确认电脑为何换证。

**蓝牙。** 电脑开启「手机连接」，选择包含蓝牙的通道，首次配对让电脑蓝牙可被发现。手机在「查找电脑 → 蓝牙」选择电脑，按需确认两端的系统配对。已配对的电脑无需再次系统配对。首次使用时在原页面输入连接密码，点「连接」，核对完整指纹。Android 12 及以上按需请求附近设备权限，Android 8 至 11 查找附近设备需要系统位置权限。设备列表按已配对、可用和其他设备分组。名称与设备类别可稍后更新，电脑图标只表示设备类别。列表显示期间循环扫描，离开或选择设备后停止。两端须支持经典蓝牙 RFCOMM。电脑使用系统 BlueZ，应用不改变系统蓝牙可见性。

**设备空间。** 手机每次连接一台电脑。点已保存电脑可重连。当前电脑有多个已核验通道时，在「⋯ → 切换通道」选择「自动选择」比较可用地址的响应时间，也可指定通道或更新 IP。首次绑定仍需核验可信身份。断线时手机在前台最多自动恢复三轮，达到上限后点状态行重连。手动断开、切换电脑或撤销设备不会触发对原连接的自动重拨。证书、身份有变化时停止自动切换。不会重发未确认请求。电脑端入站服务独立恢复监听，由手机发起实际连接。电脑更换密码使全部旧凭据、流和租约失效。「撤销许可」撤回模型与会话设置资格，「解除配对」使该设备凭据失效。持有连接密码且能到达入口的人可以注册新设备，请为每台电脑设置独立强密码。

一台电脑最多同时接入 30 个认证设备。多个通道属于同一身份时共用名额和队列。每个设备最多有 2 个执行中请求、6 个等待请求，全局最多 8 个执行中请求。订阅不持有查询执行名额。每个会话的设置写入需要独立的短期设备授权。蓝牙可同时连接的实际数量取决于适配器和系统。

**私有 HTTPS。** 旧通道可继续使用。地址须是有设备访问控制、证书受 Android 信任的私有 HTTPS 根地址。该入口须保留 Host，支持 /pairing/request、/pairing/status、/api/ 下受限请求和 /api/remote.mux 的 WebSocket 升级。禁止记录请求正文、Cookie 或密码。

**P2P 与跨网。** 更新两端后，让手机先通过受信的蓝牙或局域网连接一次在线电脑。电脑需启用包含局域网的通道并已设置连接密码。手机会经已认证的连接登记专属公钥。打开「设备空间 → ⋯ → 切换通道」，选择「P2P」或「自动选择」。初次绑定和口令轮换后请先使用原有可信通道。P2P 不接受未登记的首次配对。手机私钥保存在设备空间的加密存储，电脑端私钥只保存在本用户的 nearby 目录。请保留这两个身份，勿分享或提交这些文件。

默认 `p2p://direct` 在选中的物理内网 IPv4 上使用 UDP 32086，不使用公共协调服务。原局域网 TLS 仍使用 TCP 32085。地址可达时可以直接连，只有内网地址且双方分处不同 NAT 时，必须先配置双方可达的 **Iroh 兼容协调服务**。普通 WSS 中继不能代替这个服务。自建服务应有正式 HTTPS 证书、HTTPS/WSS 443 和 QUIC 地址发现 UDP 7842，并控制使用者及带宽。启用后，协调方可看到必要的连接元数据，并可能转发加密流量。打洞成功前及对等 UDP 不通时都会用到中继，手机的「P2P」是通道名称，不能证明全程走直连。

仅当已有自己管理的 Iroh 服务时，将示例域名换成实际域名后执行。使用 `p2p://direct` 可恢复无中继模式，使用 `p2p://off` 可单独关闭 P2P。电脑应用配置后，手机需先用可达的既有通道同步新地址，再到外网尝试。

```bash
app=/usr/bin/dshrezver2004
"$app" plugin private-entry configure p2p://relay.example.org
"$app" plugin private-entry enable --private-confirmed
"$app" plugin private-entry reconnect --idle
"$app" plugin private-entry status
```

**原有可选自建 WSS 中继。** 跨网且双方都在 NAT 或 CGNAT 后时，需要双方可访问的服务。本项目没有预置外部服务器或账号。两端主动建立出站 WSS，内层仍核对电脑 TLS 证书并使用相同设备权限。一个中继房间服务一台电脑，可并行转发多对独立的内层 TLS 连接。

1. 在电脑启用附近连接，设置连接密码，记下电脑上的 8 组连接指纹。
2. 在本人管理的独立服务器上准备 Node 24 和锁文件对应的 ws 模块。部署 src/plugins/private-entry/ 下的 relay.mjs、admission.mjs 和 transport.json，给该进程的环境变量 DSHREZ_ROOM 填入这 8 组指纹，运行 node relay.mjs serve。该程序只监听服务器的 127.0.0.1:32086。服务器仅为 /dshrez/v1 提供有访问控制的 HTTPS WebSocket 升级，使用有效证书和独立域名的 443 端口。中继房间号仅用于会合，仍要独立限制访问与连接频率。
3. 电脑选择「局域网、蓝牙与自建中继」，填入中继 HTTPS 根地址。待显示「中继已连接」，新手机可用此时导出的连接信息直接选择中继。已连接的手机在原局域网或蓝牙上重新点选电脑同步地址，再在「切换通道」选择「HTTPS · 自建中继」。中继离线不影响本地通道。

CLI 的配置参数可用 lan、bluetooth、both、私有 HTTPS 根地址，或 relay:// 后接本人管理的中继域名。以下命令使用局域网与蓝牙。

```bash
"$app" plugin private-entry configure both
"$app" plugin private-entry preflight
"$app" plugin private-entry enable --private-confirmed
"$app" plugin private-entry reconnect --idle
"$app" plugin private-entry diagnose
"$app" phone password
"$app" phone export "$HOME/DSHReZ-link.json"
"$app" phone permissions
"$app" phone devices
"$app" phone revoke "$device_id" --confirm
```

### 模型直连

```bash
"$app" plugin direct-outbound configure enp6s0
"$app" plugin direct-outbound preflight
"$app" plugin direct-outbound diagnose
"$app" plugin direct-outbound enable
"$app" plugin direct-outbound reconnect --idle
"$app" plugin direct-outbound status
"$app" plugin direct-outbound disable
"$app" plugin direct-outbound reconnect --idle
```

自动模式选择唯一优先的已连接物理 IPv4 默认网卡，也可明确选定接口。仅选择网卡不能证明模型出口。界面以当前 Host 进程最近 5 分钟内的实际绑定及 TLS 结果为准，未验证时会标明。示例网卡名须换成实际物理接口。插件只给 DSH 进程访问 api.deepseek.com 的 HTTPS 443 请求绑定 IPv4 套接字。保留 TLS 验证，拒绝非公网 DNS 答案、TUN 假地址、重定向和绑定失败。系统 DNS、其他域名、外部工具、子进程和 Codex 不受这个适配器控制。diagnose 会显式进行无密钥连通性探测。绑定成功不能证明真实出口或模型可用。需要外部路由策略、独立 UID 或额外系统权限时停在预检或连接错误，不自动提权、切换代理或改路由。

## 更新与数据

后续用软件安装器打开新包，或将上述 apt 命令的文件名换成新版。系统包名固定为 dshrezver2004，桌面 ID 为 io.github.dshrezver2004.desktop。普通用户下次启动时校验清单并切换 current，保留 previous 和各历史版本。manager 指向管理版，回退旧 Host 后管理 CLI 仍可用。老 Host 缺少写入互斥保护时只开放相应查询能力。切版不回滚历史数据。上游存储格式变化前须离线备份并检查降级兼容性。

| 路径 | 内容 |
| --- | --- |
| ~/.local/opt/dshrezver2004 | 固定运行时、插件和版本指针 |
| ~/.config/dshrezver2004 | 两个插件的独立 JSON |
| ~/.local/share/dshrezver2004/home | DSH_HOME、模型凭据和历史 |
| ~/.local/share/dshrezver2004/workspace | 默认工作区 |
| ~/.local/state/dshrezver2004 | 本地请求号、摘要、状态、就绪配置与浏览器后备资料 |
| $XDG_RUNTIME_DIR/dshrezver2004 | 当次运行的临时登录材料、有效配置、受保护的 Host 日志 |

**隐私边界**　本包停用额外会话日志上传、插件清单、OTel、产品遥测、后台标题模型调用和推荐入口，移除额外用户与会话标识头、搜索原问题附带字段。日志导出只保留诊断类别。切勿分享原始 Host 日志、运行目录、浏览器资料或凭据文件。正常模型推理会发送输入、必要历史、上下文和工具结果，主动搜索会发送搜索词。工具、第三方插件和外部浏览器可能有自己的网络行为。本包没有把它们置于全机网络隔离环境。

[图标来源](src/brand/SOURCE.md)列出静态资源的用途。Android 的依赖版本和摘要见 [components.lock](android/components.lock)，[构建脚本](android/resources-markdown.sh)将组件声明和许可证写入 APK 的 assets 目录。上游第三方声明按原文保留，其中相对链接指向固定版本的[上游源码树](https://github.com/deepseek-ai/deepseek-harness/tree/22a53e17f6b4c38096bfa655da76c46f2f9887b3)。

上游 MIT 许可和声明见 [LICENSE](LICENSE)、[NOTICE](NOTICE)、[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) 和 [品牌说明](https://github.com/deepseek-ai/deepseek-harness/blob/dsh-v0.3.0-rc.4/BRAND_GUIDELINES.md)。
