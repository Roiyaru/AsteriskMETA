# PROGRESS.md

最后更新：2026-12-07 04:21（本地时间）

## 2026-12-06：出口节点显示 IPv4/IPv6 + 合并上游新基线

- 基线：先合并 `upstream/main`（`c625ecc`）到 `main`，合并提交 `d4a5137`。
- 合并时按上游实现收敛：上游已自带仅限 VPN Service 的私有地址绕过（`b89ce9c` + `effcce2`，
  `PrivateAddressRoutes` / `VpnRoutes`），因此删除 fork 重复的 `PrivateNetworkRoutes`、
  `PrivateNetworkRoutesTest`、`globalBypassPrivateNetwork` 及其设置/备份/字符串条目。
  合并后 `app/src`、`asteriskd`、`bpf2socks`、`bpfmatcher`、`hevtun`、`enhance` 与上游完全一致。
- 保留的 fork 差异仅限构建与分发：`settings.gradle.kts` 的 `kernelRepoDir`、`app/build.gradle.kts`
  的 `-Pabi` 与 junit 测试依赖、CI/发布工作流、`signing/` 测试证书、README、PROGRESS。
- 新功能：代理页「选择最终出口节点」处，仅在当前选中的出口节点卡片上显示入口地址族
  （`IPv4` 或 `IPv6`，只显示一个）。组条目（Selector/URLTest/Balance 等）与未选中节点不显示。
- 实现：`AndroidNetworkMonitor.resolveEntryFamily`（显式 `ip-version` → 单一解析族 → 双栈时对入口端口
  连接测速取先连通者；走底层非 VPN 网络，TCP 超时 3s）、`NetworkModels.entryAddressFamilies`（纯函数，
  含单测 `EntryAddressFamiliesTest`）、`MonitoringRepository.resolveEntryFamily`、
  `MihomoProxyListReducer.isMihomoProxyGroupNode`、`MihomoProxyPage` 按当前分组选中节点解析后传入
  `ProtocolDelayLine`。入口信息扩展为 `MihomoProxyEntry(host, port, ipVersion)`
  （`mihomoProxyEntries` / `mihomoProviderShareLinkEntry`，旧 `mihomoProxyServers`、
  `mihomoProviderShareLinkServer` 已删除，`proxyEntryHosts` 由 endpoints 映射）。
- pre-release 说明：`.github/release-notes-intro.md` 存在时，release notes 只输出该文件内容，不再附带
  上游提交列表；pre 包应用名改为 `AsteriskMETA Dev`（包名仍为 `org.asterisk.zcc.ameta.pre`）。
- 踩坑：首版把双栈显示成 `IPv4/IPv6`，用户要求只显示主要流量实际走的那一个；
  CI 单测曾抓出 `linkedSetOf` 保序导致 `IPv6/IPv4` 的顺序问题（`9cc1d7b` 前已修）。
- **第三轮（用户要求：不能以本地信息为准，读不到实时流量信息就不显示）**：
  - 移除基于本地 DNS 解析 + 本机 TCP 测速 + `ip-version` 的判定（`AndroidNetworkMonitor.resolveEntryFamily`
    及 `connectMillis`/`declaredFamily`/`preferredFamily` 全部删除，`MihomoProxyEntry` 去掉 `ipVersion`）。
  - 新增 `engine/network/CoreSockets.kt`：`parseProcNetSockets`（解析 `/proc/<pid>/net/tcp{,6}`，
    仅保留 `st=01` 已建立连接）、`parseSocketInodes`（从 fd 链接取 `socket:[inode]`），含单测。
  - 新增 `engine/vpn/VpnCoreSockets.kt` + `ACTION_QUERY_CORE_SOCKETS`：`AsteriskVpnService` 自采样
    `/proc/self/net/tcp{,6}` 与 `/proc/self/fd` 并通过 ResultReceiver 回传；`AsteriskVpnService.queryCoreSockets`。
  - `MonitoringRepository.resolveExitNodeFamily(appState, node)`：VPN 走服务查询（不触碰 ROOT），
    ROOT 用 `RootSupervisorController.runningCorePid()` + root 读 `/proc/<pid>/...`；
    `NetworkModels.selectEntryFamily(entries, sockets)` 只在存在到入口服务器的实时连接且地址族一致时返回，
    否则 null（不显示）。含单测 `SelectEntryFamilyTest`。
  - 已知边界：域名单入口只能按端口匹配；若同端口存在多个不同地址族的实时连接，按「不一致」处理不显示。
  - CI 修复（`bca445d`）：`MonitoringRepository` 构造参数 `rootAccess` 缺 `val`，成员函数
    `rootCoreSockets()` 内不可见导致编译失败（`Unresolved reference 'rootAccess'` 及 `errno`/`stdout`
    级联错误）；从云端 job 日志定位后改为 `private val`，未做本地构建。
  - 云端验证通过：CI Build（run 47649613668）与 Build Release APKs（run 47649613699）均 success。
  - pre-release `v1.3.3-dev-187`（version code 682）已发布，说明仅含本次工作内容，应用名
    `AsteriskMETA Dev`，产物 `AsteriskMETA_1.3.3-ameta-pre-682-arm64-v8a.apk`。
- **第四轮（修复 683 中 v4/v6 标签完全不显示）**：
  - 根因：入口连接是「按需建立」的——核心仅在该节点存在实时流时才持有到入口服务器的已建立
    连接（SS/Trojan 无传输层保活），而解析只在进入页面瞬间执行一次；取样时刻无连接 → 永不显示。
    排查已排除：entries 解析（组成员 id 携带 providerName，`proxyEntryEndpoints` 正常返回，
    phase-1 标签曾显示可证）、`fallbackGroupName` 早退（上游 `53a6503` 起既有）、
    run mode 覆盖（0 走 VPN 服务查询，1-4 走 ROOT）、套接字解析（`CoreSocketsTest` 覆盖）。
  - 修复：`MihomoProxyPage` 的 LaunchedEffect 改为 3 秒周期轮询（`ExitNodeFamilyRefreshIntervalMillis`），
    持续从核心进程实时套接字刷新；有真实已建立连接时显示地址族，连接消失即隐藏（仍只认实时连接，
    无连接/无法匹配不显示）。入口端点一轮解析缓存复用、为空时逐轮重试（provider 文件延迟就绪可恢复）。
  - `MonitoringRepository.resolveExitNodeFamily` 拆出 `(appState, entries)` 重载供轮询复用，
    旧 `(appState, node)` 委托之；`SelectEntryFamilyTest` 语义不变。
- **第五轮（684 仍不显示 + 用户重定义检测逻辑）**：
  - 根因（684 仍无标签）：`selectEntryFamily` 对**域名入口只按端口**匹配套接字（字面 IP 才比地址）。
    机场节点几乎全走 443，健康检查对全组节点的入口连接把同端口套接字池灌成 v4/v6 混杂，
    `singleOrNull()` 恒为 null → 永不显示。设备日志证实节点（`[Car] HK 1|2.0x|SZ`、`[SNTP] SG03`）
    在 22:52 前后确有真实连接在用（core.log `[TCP] ... using Final[[Car]🇭🇰 HK 1|2.0x|SZ]` 等），
    匹配环节是唯一断点。
  - 匹配修复：域名入口先经**核心自身 DNS**（外部控制 API `GET /dns/query`，A+AAAA）映射为字面地址，
    再按「地址+端口」与核心 `/proc` 真实套接字精确匹配（`MihomoControlClient.resolveHostAddresses`、
    `MihomoRuntimeRepository.resolveProxyEntryEndpoints`；无法解析的入口直接不匹配、不显示）。
    仍不使用本地 DNS/本机测速/`ip-version`；判定依据依旧只有核心进程的实时已建立连接。
  - 双栈裁决改为「主要流量走哪个显示哪个」：匹配连接按族计数取多数，平票不显示；
    `SelectEntryFamilyTest` 重写覆盖新契约（字面地址精确匹配、主机名不推断、多数族、平票隐藏）。
  - 检测逻辑按用户新定义重做（`MihomoProxyPage`）：连接状态（核心启停 `runtimeEpoch`、代理启停
    `proxyRunning`、WiFi/数据切换 `NetworkTransport`、配置重载 profileKey）构成「状态纪元」；
    纪元内检测到结果即冻结显示并暂停轮询，状态未变一直保持上一次结果（不再因连接消失即隐藏）；
    纪元变化（含核心关闭/启动、代理关闭/启动、网络切换）才清空重检。网络切换事件源：
    `AndroidNetworks.versions`（网络增删回调）→ `AndroidNetworkMonitor.transports()` →
    `MonitoringRepository.networkTransports()`。
  - `MihomoProxyPageRuntimeState` 增加 `runtimeEpoch` 供纪元判定；`SelectEntryFamilyTest` 同步改写。
- **第六轮（685 仍无标签：入口端点提取静默断点修复）**：
  - 排查结论：685 的核心 DNS 精确匹配方向正确（上游 v1.19.34 `/dns/query` 存在且走真实上游 DNS、
    不受 fake-ip 影响，响应 `Answer[].data` 与解析代码一致），但入口端点提取链路存在多个
    **静默返回空**的断点，任何一处失败都表现为「永远无标签」：
    1. provider 载荷文件查找失配：声明 `path: ./providers/x.yaml`（官方文档写法）被
       `startsWith("providers/")` 前置检查拒绝，回退候选又把 `providers/` 重复拼接
       （`providers/providers/x.yaml`），真实文件 `dataDir/providers/x.yaml` 两路都找不到；
       无 `path` 时核心按 URL MD5 命名，候选路径同样对不上。
    2. `override` 只按单个 map 解析：转换工具输出的数组形式（逐项顺序生效）被当成空覆盖，
       `additional-prefix`/`additional-suffix` 不剥离 → 节点名在载荷里对不上 → 空表。
    3. `override` 含 `proxy-name`/`override-expr` 时直接早退空表。
    4. 组成员身份无法解析时 id 被打上 `fallbackGroupName`，`proxyEntryEndpoints` 早退空表。
  - 修复：节点匹配改为**正向重放核心改名管线**（`ProviderNamePipeline`：proxy-name 正则替换 →
    additional-prefix/suffix，map 与数组形式皆可），不再需要反向剥离，`override-expr` 不再整体早退
    （无法仿真的改名自然匹配不中，安全方向）；provider 载荷候选路径放宽为核心 home 相对路径、
    `providers/` 布局、`providers/proxies/<md5(url)>`、URL MD5 命名四种落点全覆盖；
    查找失败回退**全局 provider 唯一归属**（按各 provider 管线重放改名，唯一命中才采纳），
    `fallbackGroupName` 早退移除；IPv6 字面地址的 `[]` 括号剥离；核心 DNS 响应同时扫描
    `Answer`/`Additional` 段并剔除 fake-ip 段（198.18.0.0/15）与未指定地址。
  - 新增 `MihomoProxyEntriesTest`（改名管线、数组形式 override、全局唯一归属、歧义拒绝、
    载荷缺失、候选路径覆盖）；诊断日志（`ExitNodeFamily`/`MihomoEntryResolve`/`MihomoProviderEntries`）
    按签名去重输出各段计数（entries/resolved/sockets/family + 早退原因），一次日志导出即可定位剩余断点。
- **第七轮（686 仍无标签：Android proc_net SELinux 拦截 → 套接字采样重做 + DNS 轮转并集）**：
  - 排查结论：686 诊断日志证实入口提取与核心 DNS 均已打通（`resolved=1`），断点只剩
    `sockets=0`（`VpnCoreSockets` 采样恒为空）。根因：**Android 10+ SELinux 禁止应用读
    `/proc/self/net/tcp{,6}`**（proc_net 类型），`runCatching` 吞掉 EACCES 后表解析为空 →
    真实连接永远匹配不上。参照 run `47641233369`（`631f2d7`）显示正常是靠本地 DNS 推断
    地址族（违反红线），仅作显示机制参考，判定依据仍须真实连接。
  - 修复 1（`VpnCoreSockets` 采样重做）：改走 `/proc/self/fd` 枚举 + `ParcelFileDescriptor.fromFd`
    dup + `Os.getpeername` 直读自身套接字对端（own fd 操作不受 SELinux 限制）；「只认已建立连接」
    由内核语义保证——`inet_getname` 对 TCP_SYN_SENT/TCP_CLOSE/未连接套接字的 getpeername 一律返回
    ENOTCONN，握手中的连接根本取不到对端（曾尝试 `Os.getsockoptInt(TCP_INFO)` 校验状态，但该方法
    是 `@hide` 非公开 API 无法编译，且无需反射冒险）；IPv4-mapped IPv6 解包。`/proc` 表解析保留为
    旧系统回退，两路合并去重。IPC 链路（`:service` 进程 → ResultReceiver）确认无损，核心确在
    `:service` 进程内（`MihomoBridge.initialize`），getpeername 可行。
  - 修复 2（DNS 轮转并集缓存）：核心日志证实同一入口域名核心解析出 5A+1AAAA，而
    `/dns/query`（不同上游）单轮只回子集 → 精确匹配可能永远配不中实际拨号 IP。
    `resolveProxyEntryEndpoints` 增加按 host 的跨轮 DNS 并集缓存（运行期累积、runtimeEpoch
    变化清空；只有已建立套接字才能命中匹配，陈旧并集成员不造成假阳性）。
  - 判定依据不变：只认核心进程到所选节点入口服务器的真实已建立连接，不使用本地 DNS 解析、
    本机测速或配置里的 `ip-version`；无连接/无法匹配不显示，主要流量走哪个显示哪个。
- **第八轮（688 仍无标签：按用户要求回滚对照测试，689）**：
  - 用户指令：回滚到 12-06 19:14 反馈「test包我试了可以」的那版（`5ceef3b`+`631f2d7`，
    run `47641233369`，versionCode 678）重新构建对照测试。该版显示正常但判定用本地 DNS
    （违反红线），已获用户确认作显示链路对照。
  - 回滚内容：`git checkout 631f2d7 --` 恢复 11 个功能文件（MihomoProviderModels、
    MihomoProviderShareLinks、MihomoControlClient、MihomoRuntimeRepository、
    AsteriskVpnService、AsteriskVpnServiceIntent、MihomoProxyPage、MonitoringRepository、
    AndroidNetworkMonitor、NetworkModels、AndroidNetworks），删除重写期新增的 5 个文件
    （CoreSockets.kt、VpnCoreSockets.kt、MihomoProxyEntriesTest、CoreSocketsTest、
    SelectEntryFamilyTest）；release.yml（应用名 Dev、说明只写本次工作）与 ci-job.log 清理保留。
  - 回滚后逻辑（`5ceef3b` 原文）：字面地址直接分类，域名在底层（非 VPN）网络本地 DNS 解析
    后按返回地址分类，双栈显示 `IPv4/IPv6`（`631f2d7` 固定 IPv4 优先排序）；显示范围不变。
  - 对照意义：本包显示正常 → 显示链路（UI/渲染/轮询）无问题，断点在重写版「真实连接」检测
    链路（套接字采样或匹配）；仍不显示 → 环境或 UI 层另有问题。
  - 时间线勘误：683 破坏点是 `294ec72`+`17d266e`（红线重写「只认真实连接」），
    非 `631f2d7`；678（run 47641233369）验证过显示链路是好的。
- **第九轮（689 对照成功：显示代码冻结，检测改回真实连接单族判定）**：
  - 用户确认 689 显示正常，唯一问题：v4/v6 双栈入口同时显示 `IPv4/IPv6`；要求「实际跑在
    v4 网络就显示 v4，跑 v6 网络就显示 v6」，显示部分代码固定，仅优化检测部分。
  - 实施：显示链路（`entryFamilies` 集合渲染、`entryFamilyText` 拼接、仅选中节点显示的门控）
    冻结不动；检测接缝从 `resolveEntryFamilies`（本地 DNS 分类，违反红线）替换为
    `resolveExitNodeFamily`（只认真实连接，返回至多单一 `AddressFamily`，映射层折成单元素
    集合喂给冻结的渲染层）。
  - 从 `d04efc8`/`13a2b6f` 移植检测链：`mihomoProxyEntries` 入口提取（host+port、供应商
    重命名流水线重放、payload 路径全覆盖、唯一全局归属回退）、`resolveProxyEntryEndpoints`
    核心 DNS 映射（跨轮并集）、`VpnCoreSockets` getpeername 采样（`/proc/self/fd` + 内核
    ENOTCONN 语义保证只认已建立连接）+ root 模式 `/proc/<pid>/net` 解析、`selectEntryFamily`
    地址+端口精确匹配多数族裁决（平票不显示）、VPN 服务 IPC 采样通道。
  - 粘性调度（用户语义）：连接建立后每 3s 轮询至出结果即冻结；核心/代理开关、WiFi/数据
    切换、配置重载（`ExitNodeFamilyEpoch`）才清空重检，状态不变保持上次结果。
  - 688 失败教训对策：保留 `ExitNodeFamily`/`VpnCoreSockets`/`MihomoEntryResolve` 分段
    诊断日志（688 失败点未隔离）；本轮额外健壮性——采样补 UDP 表（QUIC/Hysteria 入口）、
    proc 解码统一 IPv4-mapped 解包（与 getpeername 路径对齐）、`fallbackGroupName` 防护
    保留（687 轮曾误删）。
  - 判定红线不变：只认真实已建立连接，不使用本地 DNS 推断/本机测速/`ip-version`；
    无连接或无法匹配不显示。已知局限：`dialer-proxy` 链式节点的实连在外层中转入口，
    尚未跟随归属（如有日志证实再处理）。
- **第十轮（690 严重回归：节点策略页卡死崩溃 → 根因确诊并修复）**：
  - 现象（用户 A/B 双图对照）：组条目页（选中项是 Selector/URLTest 等组节点）完全正常；
    节点条目页（选中项是真实节点）只要开启代理、点开即「正在加载代理」后卡死，需上滑
    清理；不看该页则应用与代理全程正常。系统 logcat 两次复现均为冻结型卡死（无 Java
    崩溃栈，进程被 SwipeUpClean 杀死）。
  - 根因（三条证据链闭合）：①页面相关性 = 检测循环只在选中项为真实节点时激活（组节点
    被 `isMihomoProxyGroupNode` 短路）；②应用内日志显示轮询同时处理 `🟢 直连`、
    `COMPATIBLE`、`[Car]` 三节点，`entries=0` 节点触发 `mihomoProxyEntries` 全局归属
    回退（全量 readText + age 解密 + snakeyaml 解析全部订阅 payload）且空结果不缓存、
    每 3s 重扫；③检测诊断 `logExitFamilyDiagnostic` 在**主线程**调 `AndroidAppLogger` →
    `SharedLogFile.append` 同步跨进程文件锁写入，与 `:service` 进程 mihomo 核心高频日志
    （43s 4183 行 + 周期性 trim 整文件重写长时间持锁）抢锁，`FileChannel.lock` 非公平 →
    主线程可被无限期阻塞 → UI 冻结在「正在加载代理」最后一帧。三者叠加即秒冻且不恢复。
  - 修复（检测语义与冻结显示层零改动）：
    ① 入口提取结果按 profile 签名缓存（`proxyEntryCache`，非空结果存活到 runtimeEpoch
    变化，空结果 ~60s 低频重试）+ profile YAML 解析缓存（`parsedMihomoProfile`）——
    轮询间成本降至缓存命中；
    ② 跳过 mihomo 本地内置出站（DIRECT/REJECT/REJECT-DROP/PASS/COMPATIBLE，按名字或
    类型判别 `isMihomoLocalBuiltinNode`）——永不拨入口的节点不再触发任何扫描；
    ③ 套接字采样每轮一次全节点共享（批量接口 `resolveExitNodeFamilies`），诊断日志与
    全部匹配工作移出主线程（`withContext(Dispatchers.IO)`），消除与核心日志的锁竞争；
    ④ 匹配诊断增强：`family=null` 且有套接字时追加 `peers=` 对端摘要，解释匹配落空。
  - 附带修正：`runCatching` 重新抛出 `CancellationException`（此前被吞，切页取消恢复
    变慢）。新增单测 `MihomoProxyListReducerTest`（内置节点短路/远端节点不误伤）。
  - 诊断证据留存：690 检测链路本身已全通（`sockets=59 tables=0 merged=15` getpeername
    采样正常、`resolved=1` 入口提取正常、`family=null` 为当时确无活跃连接——红线下正确
    不显示）；`[Car]🇭🇰 HK 1|2.0x|SZ` 入口 `14.18.189.3:53611` 待有流量时再验证匹配。
- **第十一轮（691 仍卡死：双核心抢跑确诊——UI 备用核心在服务运行期被反复全量加载）**：
  - 现象：691 含第十轮全部缓解后用户复测「691 还是进入节点页触发卡死」。新 zip
    （2026-12-07_03.57.zip）采集过滤器只抓到采集工具自身（com.tortel.syslog），无诊断
    价值；有效证据来自 690 系统 logcat（07_12-02-47-28_747.log）与 691 会话导出日志。
  - 新证据（690 系统 logcat，UI 进程 pid 13039 / 服务进程 pid 13345）：
    ① UI 进程在服务核心运行期间**三次**全量加载备用核心（02:47:36、02:47:49、02:48:06，
    `Loaded mihomo runtime profile source=memory`），`Clash.reset()+load` 在
    AndroidMihomoRuntime 全局 @Synchronized 监视器内 runBlocking，实测一次持锁 1.913s
    （`Long monitor contention ... in rx.b(awaitServiceCall) for 1.913s`——用户点启动
    代理的服务调用被备用加载挡在锁上）；② 每次加载伴随「Closing outdated proxy」全组
    关闭 + 数十个 provider 初始化 + DNS 查询 + `updateHttpProxyProviders` 对订阅源的
    HTTP 刷新（403/503 失败重试，`Failed to refresh Standby provider usage`）；③ 备用
    核心在 UI 进程持续跑健康检查（`GoLog: Health Checked, proxy: [SNTP]...`），与
    :service 核心日志形成双核洪流，经 MihomoCoreLogSubscriber → AndroidAppLogger →
    SharedLogFile 跨进程排他文件锁叠加竞争；④ 691 会话日志同款：VPN 会话 03:40:16
    建立，03:40:23 UI 仍加载 source=memory 备用核心（`exposeBridgePorts()`=proxyRunning
    且非 root ⇒ source=memory 即证明抢跑发生在 `proxyRunning` 尚未置位的窗口）。
  - 根因（双缺口）：会话所有权判定依赖 `VpnSession` 文件锁探测 + 滞后的
    `appState.proxyRunning`：① 启动长尾——`AsteriskVpnService.start` reply 后
    `AndroidProxyEngine` 仍在跑 `refreshProviderUsageAfterActivation`（订阅源 403 重试
    可达数十秒），`proxyRunning` 此后才置 true；期间节点页交互（refreshProxies /
    focusDelayTestGroup / 测速 / 3s 检测循环）把后端判为 Bridge → `prepareRuntime`
    guard 放行 → `ensureLoaded` 全量加载备用核心；② 文件锁探测在真机上于会话存活期
    静默返回 false（无 `Failed to probe` 告警、无 `VPN session owns` 抛出、加载成功
    实证），服务 startVpn 的 stopVpn→open 间隙同样放行。每次 AppState 变化使
    `MihomoPreparedRuntimeSignature` 失配重新评估、config 签名变化即再次全量重载
    （690 冻结窗口前后 3 次、691 同款），叠加即节点页秒冻。
  - 修复（检测红线与检测语义零改动）：
    ① `VpnSession` 增加「本进程已启动会话」记忆（`markExpected`/`clearExpected`）：
    `VpnMihomoEngine.launch` 自启动开始置位（覆盖 profile 编译、startVpn 执行与
    provider 刷新长尾），watch 确认锁释放 / 显式 stop / 启动失败时清除；
    `readRunning` 判定 `ownedHere || expectedHere || 文件锁探测`，堵死探测失效与
    启动窗口；
    ② 所有权判定加 `proxyRunning` 兜底（`mihomoRuntimeBackend` / `prepareRuntime`
    guard / `isInteractiveRuntimePrepared`）：VPN 模式 `proxyRunning || isRunning`
    一律视为服务持有，UI 备用核心永不加载；
    ③ 控制通道同步（`mihomoControlConfig`）：同条件改走会话 unix socket
    （controller.sock），节点列表/测速/出口检测统一与服务核心通信。
  - 效果：代理运行（含启动全窗口）期间 UI 不再加载备用核心——2s 级全局锁、provider
    403 重试、双核健康检查与日志洪流全部消除；代理关闭时本地预览（备用核心）不变。
    顺带修复探测失效时「关代理」漏发 stop 的隐患（`runtimeRunning()` 与探测同源）。
  - 遗留观察：`family=null` 匹配缺口（peers 显示中转对端而非入口 `14.18.189.3:53611`）
    沿第九轮口径待有流量时验证；后续日志导出需包含应用 pid（本次 zip 采集失败同因）。
- **第十二轮（692 复测仍冻结 → 整体回退 689 基线，新做入口 v4/v6 标签）**：
  - 决策（用户）：692 复测「还是不行」→ 放弃 690–692 冻结修复路线，代码整体回退到
    689 基线（`c802930`），在 689 之上重新开展工作。回退为单提交（rev-count 693），
    除 PROGRESS.md 保留调查历史外与 `c802930` 逐字节一致；690–692 新增的
    CoreSockets/VpnCoreSockets 与配套测试随之移除。
  - 新功能 1（代理页入口标签）：**全部叶子节点**卡片显示入口 v4/v6 标签，双栈显示
    `IPv4/IPv6`；Selector/URLTest/Balance 等**组条目不加**（`isMihomoProxyGroupNode`
    过滤）。去掉 689「仅当前选中出口节点显示」的门控。
  - 新功能 2（首页镜像）：首页「当前节点」行延迟 chip 左侧加同款标签，样式与代理页一致
    （labelSmall / Medium / onSurfaceVariant）；结果按 (node, families) 对存储，切换
    节点不把旧节点标签错配给新节点。
  - **标签语义（用户口径定稿）**：`标签族 = 网络出口族 ∩ 节点入口族`。只有出口、入口
    两端均支持 v4+v6 才显示 `IPv4/IPv6`；单入口或单出口有 v6 属不完整，只显示 `IPv4`；
    两端纯 v6 显示 `IPv6`；无交集不显示。
  - 套用现有 v4/v6 网络检查模块（`PublicNetworkProbeClient`）：
    ① **网络出口族** = 直连探测公共端点（geojs/icanhazip × ipv4/ipv6）——VPN 各分支均
    `addDisallowedApplications(selfPackageName)`，自身流量不走 VPN，直连即真实网络出口；
    任一目标 Success 即该族可用，`FamilyUnavailable`（NAT64 答非所求族）/失败 = 不可用，
    HTTP 探测不可省（TCP 连通测试判不出族）；
    ② **节点入口族** = `resolveEntryFamilies`（入口 host 在底层网络的 DNS 解析 A/AAAA
    并集），沿 689 实现。
  - 检测触发（沿 689 语义 + 网络变动）：LaunchedEffect 键 = 节点集 / profileId /
    contentSha256 / runMode / proxyRunning + **新增 networkChangeEpoch**；保留
    `proxyRunning` 门控（连接建立即检测），状态不变保持上次结果。epoch 来自
    `AndroidNetworks` 新增 `changeEpoch`（onAvailable/onLost 自增）→
    `AndroidNetworkMonitor`/`MonitoringRepository` 透出。
  - 实现：per-node `proxyEntryHosts` + `resolveEntryFamilies`，`Semaphore(6)` 并发上限；
    `NetworkModels` 新增纯函数 `entryConnectionFamilies`（交集）与
    `entryConnectionFamilyText`（`IPv4/IPv6` 文本）供两页共用；
    `AndroidNetworkMonitor.probeNetworkEgressFamilies()` 直连探测出口族。
    新增单测 `EntryConnectionFamiliesTest`（交集与显示文本全分支）。
- **第十三轮（标签排版：从底部行移到节点名下方）**：用户反馈标签功能正常但底部行拥挤，
  要求标签移到节点名字下方——名字只占一行时标签独占名字下方一行；名字太长折到第二行
  时标签接在名字尾部（同一行）。实现：标题 Text 用 AnnotatedString 混排，首帧按
  「标签独占行」渲染，`onTextLayout` 检测末行省略号（= 名字折行/超长）后改用不换行空格
  行内拼接（标签始终贴住名字尾部，不会被挤到不可见的第三行）；`ProtocolDelayLine`
  移除标签渲染，底部行只剩 协议 | 供应商 | 延迟。首页「当前节点」标签位置不变。

## 2026-12-02：全局绕过私有网络

- 基线：`origin/main` `533978e`，已确认同步上游最新提交。
- “其他（代理设置）”底部新增“全局绕过私有网络”，默认关闭；图标使用 Material Security 盾牌。
- 设置已接入 SharedPreferences、备份/恢复、VPN Service 启动参数。
- VPN 开启后不再添加默认路由，而是安装私有/本机地址段的补集路由，流量在进入 Mihomo、clash-rs、meow-rs 或 hev-tun 之前绕过核心；ROOT 路径沿用既有私有地址绕过。
- 新增 `PrivateNetworkRoutesTest`，覆盖 IPv4/IPv6 公网路由完整性与私有地址排除。
- CI 增加 `main` push 触发，并在 mihomo/meow 两个矩阵中运行单测和 release 构建。
- 本地 Gradle 下载已停止；构建验证以 GitHub Actions 结果为准。
- pre-release（非严格 x.y.z）跳过正式签名 secrets 校验，改用仓库既有测试证书签名；普通 push 不再自动发送 Telegram，正式版仍要求正式签名 secrets。
- 2026-12-02：Release 构建矩阵恢复为仅 Mihomo；Meow 仅保留 `meow-kernel-test` 测试构建。README 中英文构建说明同步默认核心与 pre-release 签名规则。
- 2026-12-02：Release 明确传 `-Pcore=mihomo`，并通过项目参数 `-Pabi=arm64-v8a` 限定 split；新增 APK 门禁，拒绝非 arm64 原生库和 `meow-parity` 标记；只上传 arm64 产物。不传 `-Pabi` 时源码仍构建全 ABI。
- 2026-12-02：pre 构建也创建 GitHub Pre-release（tag `v<version>-<run number>`），APK 直接出现在 Releases；正式版仍标记 latest。
- 2026-12-02：pre 包隔离为 `org.asterisk.zcc.ameta.pre` + `AsteriskMETA Pre` + 仓库测试证书，CI 用 aapt2 校验 applicationId，无法覆盖正式版；正式包保持原包名与正式签名。
- 2026-12-02：修正功能入口可见性。开关从隐藏的“其他”弹层移到“代理设置”主页面：VPN Service 卡片 TUN 设置之后，以及 ROOT 模式卡片底部。

## 当前状态：fork 已重置为纯上游 + 单条测试构建提交；parity 内核构建中

### 仓库与分支
- 本地：`C:/Users/Roiyaru/WorkBuddy/2026-11-28-00-31-19/asteriskmeta`
- 远端：`git@github.com:Roiyaru/AsteriskMETA.git`（`origin`）
- 上游：`https://github.com/Asterisk4Magisk/AsteriskMETA.git`（`upstream`）
- `main` = `upstream/main`（`66b1ecf`）+ 一条提交，HEAD `632e08d`（旧为 `0f84519`）
- `meow-kernel-test`：与 `main` 同步，专用于触发内核测试构建（工作流只在 push 到该分支或手动时启动）
- `archive/pre-upstream-reset`（`9bdf4a8`）：旧 fork 历史（含 DNS 监视模块 40 提交），仅存档，不参与构建

### fork 相对上游的全部差异（仅 3 项）
1. `settings.gradle.kts`：支持 `-PkernelRepoDir` 覆盖 `com.github.Asterisk4Magisk:libclash-rs` 的 ivy 仓库位置。
2. `.github/workflows/build-meow-kernel-test.yml`：在 CI 内用 AndroidLibClashLite 脚本现场编译 meow 内核 AAR → 本地 ivy → 打 arm64 release APK → 发布 `meow-test-N` 预发布。
3. `signing/`：测试签名材料（勿另存副本、勿外传）。

### 内核基线约束（关键，改动前必读）
- `AndroidLibClashLite` 的 11 个 Android 补丁（tproxy / 系统 DNS / DNS 事件，约 3.4k 行）只适用于 meow **0.30.0**（commit `8e4e9484`）。
- meow main 上的 tproxy IPv6 提交（`8d1c36cf`）使这些补丁失效 → main 基线无法直接产 Android AAR。
- 因此内核代码分两条线：
  - `fix/provider-filter-lookaround`（基于 main，`7bb067c5`）：可直接上游化。
  - `test/provider-parity-0.30`（基于 0.30.0，`3c343c67`）：三个修复 cherry-pick 到 AAR 可用基线，供 APK 构建。

### 本轮修复内容（对应 meow-rs 分支）
| 分支 | 内容 |
| --- | --- |
| `fix/provider-filter-lookaround` | `filter`/`exclude-filter` 改用 fancy-regex，支持 mihomo 的负向前瞻；评估失败记日志按不匹配处理；含两个负向前瞻测试与文档 |
| `feat/provider-share-link-payload` | provider 载荷支持 base64 任意字母表 + 分享链接（ss/vmess/vless/trojan/hysteria2/anytls）转节点 map；YAML 解析失败后回退 |
| `feat/provider-override` | provider `override` 字段集（udp/tfo/mptcp/skip-cert-verify/up/down/name-cert-verify/interface-name/ip-version/routing-mark）+ `additional-prefix`/`additional-suffix`；顺序为过滤 → 字段 → 前后缀 |
| `test/provider-parity-0.30` | 上述三项 cherry-pick 到 `8e4e9484`，供 AAR 构建（`MEOW_REVISION` 指向它） |
| `fix/auth-empty-entry` | `authentication: [""]` 空条目按「无凭据」跳过，不再当 Class A 畸形条目硬失败；非空无冒号条目仍报错 |

### 本次构建
- `MEOW_REVISION` = `cef849e1b4d1bef91b83bcbdb2bf1b60f6f5fdcd`，`KERNEL_VERSION` = `meow-parity-cef849e1`
- run `46065860186` **success**（15 分 25 秒）→ release `meow-test-13`
- 产物：`app-arm64-v8a-release-unsigned-signed.apk`，28,148,709 B；
  versionCode **634**，versionName **`meow-r13-1.3.1`**（首次带上 run 号，可与旧包区分）
- `librsjni.so` sha256 `72f33385…`，与 meow-test-10（`e2b6483a…`）不同

#### 分发链路上的两个坑（重要，勿再踩）
1. **连续两版 versionName/versionCode 完全相同**（都是 `1.3.1-merge` / 628），安装后无法
   分辨装的是哪一版，导致「修好了但看起来没修好」。现在 workflow 用 sed 把
   `ProjectConfig.VERSION_NAME` 改成 `meow-r<run>-1.3.1`。
2. **不能用整文件哈希校验 APK 里的 .so**：AGP 打包 release 会 strip native 调试符号，
   AAR 与 APK 内的同名 .so 必然不同。现在改为比较 `.text` 段（`llvm-objcopy -O binary
   --only-section=.text` 后哈希），不一致就让构建失败——这道闸门能挡住「Gradle 复用了
   旧 AAR」这类事故。AAR 坐标同时改为含源码 SHA（`meow-parity-cef849e1`），从坐标层面
   排除缓存命中。
3. **Android 补丁树不能在 host 上编译**（`meow-dns` 引用只在 `cfg(target_os="android")`
   下存在的 `doh_h2` 字段），因此 `cargo test` 不能作为本工作流的门禁；内核单测只能
   在 Android target 上跑。

### 上一版（meow-test-10 / meow-test-9）
- test-10：`cef849e1`，含 auth 空条目修复；真机仍报 `authentication: malformed entry ""`
  ——包体无法区分，疑为实际安装的是 test-9
- test-9：`37d32c79`，Car 与 Sntp 可加载（分享链接解析生效），但首次导入报 auth 错误

### 已知未修（非阻断）
- provider `override.skip-cert-verify` 会写到每个成员节点上，`ss` 类型不认该键，
  校验层逐节点报 `unknown keys in proxy … skip-cert-verify`。功能不受影响（节点仍加载），
  mihomo 同样写入但静默忽略。彻底消除需要「类型 → 支持键」表，属独立改动。

#### 失败记录（已修，勿重复踩）
1. run `46053584358` / `46054734547` / `46055649424` 连续失败：真实原因是 `provider_payload.rs:395`
   在 ws 分支把 `host` move 进 headers，TLS 块又 `host.clone()` → E0382。
   修复提交 `f9ab085c`（`feat/provider-share-link-payload`）与 `37d32c79`（parity，cherry-pick）。
   同时修正 hysteria2 测试断言（链接给的是 `cfn`，断言写了 `xyz`）。
2. 日志一度完全不可见：`softprops/action-gh-release@v2` 上传固定 tag 的 release 资产，
   且 `build.log` 不存在时报 `size must be >= 1` 直接失败。现已改为
   `actions/upload-artifact@v4` + 失败时把日志尾部镜像到 `ci-logs` 分支（匿名可 fetch）。

### 踩坑备忘
- 本地无 cmake/clang，Gradle 发行版下载被墙 → **只能云端构建**。
- CI 失败日志：工作流的 `Upload build logs on failure` 会写 `$GITHUB_STEP_SUMMARY` 并尝试传 release `ci-logs`（固定 tag，资产不覆盖，可能是旧日志）；优先读 job summary。
- GitHub API 匿名 60 次/小时；轮询间隔 ≥45s。外部请求串行、间隔 2–3s。
- shell 遍历提交列表用 `git rev-list`，不要用 `git log --pretty=format:'%H'`（末行无换行）。
- 工作流触发条件仅 `workflow_dispatch` + push `meow-kernel-test`；改完 `main` 必须再推一次该分支才会构建。

### 待办
1. 等 run `46053584358` 出包 → 校验 arm64、签名、`libclash-rs.aar` 版本。
2. 真机验证：配置加载成功、代理页分组齐全、Car 订阅节点数 > 0、信息类节点被 filter 掉。
3. 分别向 meow-rs 上游提交 PR（`fix/provider-filter-lookaround` 与 `feat/provider-*` 需先 rebase 到最新 main）。
