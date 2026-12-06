### 本次工作内容

- 代理页「选择最终出口节点」处，仅在**当前选中的出口节点**卡片上显示当前服务器连接走 IPv4 还是 IPv6，只显示一个。
- Selector / URLTest / Balance 等组条目不显示；未选中的节点不显示；组卡片不显示。
- 判定顺序：节点配置显式 `ip-version`（ipv4 / ipv6）→ 入口服务器只解析出单一地址族 → 双栈时对入口服务器端口做连接测速，取先连通（更快）的地址族；无法判定时不显示。
- 测试包应用名改为 `AsteriskMETA Dev`（包名仍为 `org.asterisk.zcc.ameta.pre`，不覆盖正式版）。
- 基线：已先合并上游 `Asterisk4Magisk/AsteriskMETA` 最新 `main`（`c625ecc`），并按上游实现收敛 fork 中重复的「绕过私有网络」代码，源码与上游新基线一致。
