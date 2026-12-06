### 本次工作内容

- 代理页「选择最终出口节点」处，仅在**当前选中的出口节点**卡片上显示当前服务器连接走 IPv4 还是 IPv6（双栈时显示 `IPv4/IPv6`）。
- Selector / URLTest / Balance 等组条目不显示；未选中的节点不显示；组卡片不显示。
- 判定方式：读取所选节点在配置中的入口服务器地址，字面 IP 直接判定；域名在底层（非 VPN）网络上解析后按可用地址族归类，解析不到则不显示。
- 基线：已先合并上游 `Asterisk4Magisk/AsteriskMETA` 最新 `main`（`c625ecc`），并按上游实现收敛 fork 中重复的「绕过私有网络」代码，源码与上游新基线一致。
- 附带：`AndroidNetworkMonitor` 抽出入口地址解析，新增 `resolveEntryFamilies` 与纯函数 `entryAddressFamilies`（含单测）。
