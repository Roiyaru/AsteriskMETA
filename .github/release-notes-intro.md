### 本次工作内容

- 代理页「选择最终出口节点」处，仅在**当前选中的出口节点**卡片上显示当前服务器连接走 IPv4 还是 IPv6，只显示一个。
- **只认真实实时连接**：读取核心进程自己的套接字表（已建立的 TCP 连接），匹配所选节点入口服务器的端口/地址后，取该连接远端地址的地址族；核心当前没有到该入口服务器的连接、或匹配到的连接地址族不一致时**不显示**。不再使用本地 DNS 解析、本机连接测速或配置里的 `ip-version`。
  - VPN 模式：由 `:service` 进程自采样 `/proc/self/net/tcp{,6}` + `/proc/self/fd` 后回传（应用进程读不到它的 `/proc`），不触碰 ROOT。
  - ROOT 模式：经 asteriskd 状态取核心 pid，用 root 读 `/proc/<pid>/net/tcp{,6}` 与 `/proc/<pid>/fd`。
- Selector / URLTest / Balance 等组条目不显示；未选中的节点不显示；组卡片不显示。
- 测试包应用名 `AsteriskMETA Dev`（包名仍为 `org.asterisk.zcc.ameta.pre`，不覆盖正式版）。
- 基线：已先合并上游 `Asterisk4Magisk/AsteriskMETA` 最新 `main`（`c625ecc`），并按上游实现收敛 fork 中重复的「绕过私有网络」代码，源码与上游新基线一致。
