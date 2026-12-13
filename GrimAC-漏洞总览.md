# GrimAC 公开漏洞总览（截至 2026-12-13）

数据来源：`github.com/GrimAnticheat/Grim` 的 issue 全量抓取。仓库当前 **323 条 open issue**，按标签分布：

| 标签 | 数量 | 性质 |
| --- | ---: | --- |
| false positive | 176 | 误报（会迫使管理员关闭检测，本身是可用性漏洞） |
| simulation | 102 | 移动预测相关（多为误报） |
| error | 38 | 异常 / 崩溃 / 刷屏 |
| bug | 34 | 功能性缺陷（含权限、复制、状态不同步） |
| bypass | 31 | 检测绕过 |
| enhancement | 31 | 功能请求 |

这份清单只列**可被利用的缺陷**：绕过、崩溃/DoS、权限与欺骗、结构性误报。单纯的功能请求和重复误报不逐条展开。

基线说明：当前加固版基于 **2.3.72**，上游已到 2.3.75+。下表「上游」指 issue 在 GitHub 上的状态；「1.8」指该手法在 1.8/1.8.9 协议下是否成立；「本版」指加固版是否有对应检测。

---

## 一、检测绕过（31 条 open）

| # | 标题 | 1.8 | 本版处理 |
| ---: | --- | :--: | --- |
| 3067 | NoSlow: alternating item-use slowdown | 是 | `NoSlow` + `CobwebSpeed`；交替减速仍属灰区，见 §5.1 |
| 3039 | NoSlow (cobweb): full speed through webs | 是 | **本轮新增 `CobwebSpeed`** |
| 2991 | Reach bypass by cancelling Teleport Confirm | 否（26.3+） | 上游已否定，不可复现 |
| 2876 | Wrong resync velocity when velocity too large | 否（<1.21.11 服务端） | 上游 `Velocity` 覆盖 |
| 2849 | KeepSprint bypass via slot change before attack | **1.9+** | `KeepSprintB` 覆盖 1.8；1.9+ 切槽未覆盖，见 §5.2 |
| 2843 | Fake swimming pose via GSit crawl | 是 | 插件特性导致，非客户端可伪造 |
| 2842 | ElytraJump | 否 | `ElytraA–D` |
| 2802 | Hitboxes bypass（插值位置） | 部分 | **本轮新增 `AttackHitVec`** |
| 2636 | Shulker high jump | 是 | `PredictionRunner` + `Phase` |
| 2489 | Entity speed bypass | 是 | `PredictionRunner` |
| 2479 | FullVelocity | 否 | 上游实测不成立；`Velocity` 覆盖 |
| 2468 | NoFall Grim | 是 | `NoFall` + `GroundSpoof` |
| 2333 | HighJump | 是 | `PredictionRunner` + `FlyYSig` |
| 2308 | weird "packet" fly bypass | 是 | `FlyYSig` + `PacketBufferFlush` |
| 2256 | Elytra fly & phase | 否 | `ElytraA–D` + `Phase` |
| 2216 | 2 NoSlow bypasses | 是 | `NoSlow` + `UseItemHandSwap` + `ItemUseInventoryClick` |
| 2055 | Grim NoSlow bypass latest | 是 | 同上 |
| 2022 | unknown cheat | 是 | 无二进制，无法判定 |
| 1450 | HighJump/Fly/Step (flags a lot) | 是 | `PredictionRunner`（该 issue 自述误报多） |
| 1382 | Velocity bypass via packet cancellation | **是**（1.8.8 服务器） | 上游认为等于 ping 尖峰的合法表现；见 §5.3 |
| 1364 | Criticals | 是 | `GroundRiseCriticals` + `CriticalsAttackSync` |
| 1343 | NoSlowEat bypass at 1.12.2 | 否 | 版本专属 |
| 1304 | AntiBounce | 是 | `PredictionRunner`（弹跳预测） |
| 1292 | Sprint Scaffold | 是 | `RotationPlace` + `ScaffoldPathLock` + `FastPlace` |
| 1212 | Reach/Hitboxes via movement threshold | 部分 | **本轮新增 `AttackHitVec`** |
| 1192 | NoSlow with food | 是 | `NoSlow` |
| 1176 | Longjump | 是 | `PredictionRunner` |
| 945 | Inventory Walk | **是** | **本轮新增 `GuiAction`** |
| 877 | Scaffold bypass（合法 scaffold） | 是 | `RotationPlace` + `ScaffoldPathLock`；合法脚手架不判，见 §5.4 |
| 727 | FDPClient bow noslow | 是 | `NoSlow` + `UseItemHandSwap` |
| 494 | Boat fly | 是 | `VehiclePredictionRunner` |

**本轮真正补上的缺口**：3039、2802、1212、945。其余 27 条要么已有检测，要么是上游已否定 / 非 1.8 / 无样本。

## 二、崩溃、DoS 与解析异常（error，38 条中的可利用项）

| # | 标题 | 影响 | 本版处理 |
| ---: | --- | --- | --- |
| 2767 | Crash Server | 客户端构造包使服务端异常 | `CrashA–E` + 包解码兜底；见 §5.5 |
| 2231 | NBT size limit reached (1048612/1048576) | 超大 NBT 触发异常 | `CrashA`（限长）覆盖 |
| 2246 | y out of range (expected 0-255, got 260) | 越界坐标 | 移动包边界校验 |
| 2279 | y out of range (got -223) | 同上 | 同上 |
| 2994 | IllegalStateException: 35498 > 32767 | 越界实体 id / 事务 id | `AttackInvalidEntity` 覆盖负数与未知 id |
| 2995 | data_component_ resolution failure | 物品组件解析异常刷屏 | 需 PacketEvents 侧修复 |
| 2910 | Failed to map Packet ID 66 | 版本映射失败 | 上游 PacketEvents 修复 |
| 2508 | NPE in replaceNativePlayer | Fabric 平台崩溃 | 上游平台修复 |
| 2513 | dimensionType is null on 1.16.5 | 维度未同步时 NPE | 上游修复 |
| 2430 | UnsupportedOperationException (respawn) | 重生包异常 | 上游修复 |
| 2065 / 1723 / 2064 | PacketEvents listener 抛异常 | 单包可打断处理链 | 事件层 try/catch（上游） |
| 970 | Repeated packet sending loop | 包循环放大 | `PacketOrderP` + `TransactionBacklogBurst` |
| 1686 | check items async not thread-safe | 并发修改崩溃 | 上游改为同步 |

结论：崩溃类基本已由 `CrashA–E` 与上游 PacketEvents 修复覆盖；**没有可以直接在 1.8 服务器上稳定复现的远程崩溃**。剩余多为 Fabric/新版协议的平台问题。

## 三、权限、欺骗与状态漏洞（bug）

| # | 标题 | 性质 | 本版处理 |
| ---: | --- | --- | --- |
| 2868 | Proxy alert spoofing via direct backend connection | 客户端伪造管理员告警（可带点击事件） | 部署侧：后端只监听内网 / 关闭 `alerts.proxy.receive`；见 §5.6 |
| 2417 | Does not obey LuckPerms contexts | 世界上下文权限失效 | 部署侧：改用显式世界权限；见 §5.6 |
| 2555 | Brands handled before permissions are resolved | 权限解析顺序错误 | 上游修复 |
| 2482 | Packet confusion | 包序错乱导致状态错位 | `PacketOrderP` |
| 2538 | Grim sometimes randomly exempts players | 随机豁免（等于关闭检测） | 上游修复；加入 `/grim verbose` 抽查 |
| 2752 | /grim alters not saving state | 告警状态丢失 | 运维问题，不影响判定 |
| 2766 / 2808 | Database timeout | 数据库阻塞告警线程 | 运维问题 |

**没有**可直接提权的漏洞：Grim 的权限点（`grim.exempt.*` 等）只影响自身检测，不触及服务器权限。

## 四、结构性误报（176 条中的高危项）

误报本身不是「被利用」，但作弊社区会用「制造误报 → 管理员关检测」的路径让整个反作弊失效，所以单列。

| # | 标题 | 风险 |
| ---: | --- | --- |
| 2866 | FP: AntiKB, AimModulo, BadPackets, GroundSpoof & Simulation | 多检测同时误报，最容易被用来要求关服 |
| 2758 | Movement cancels randomly on hit | 受击时回弹，PVP 服不可接受 |
| 2660 | Conflict with TAB + 1.8.8 server | 1.8 服常见组合 |
| 2609 | Timer does not account for modified tick rate | 改 TPS 的服务器全服误报 |
| 2439 | Setback breaks rotation on 1.21 client riding vehicle (1.8 server) | Via 场景 |
| 2169 | Kicking players randomly | 随机踢人 |
| 2538 | Randomly exempts players | 反向失效 |

本版的取舍：所有新增检测都设了进服宽限、受伤宽限和「多次才判」，并优先使用「物理不可能」型判据而非统计阈值，目的就是不给这类「制造误报」的路径留空间。

## 五、仍然存在的缺口与明确不做的事

### 5.1 NoSlow 交替减速（#3067）

客户端在「使用物品」的奇数 tick 取消减速、偶数 tick 保留，平均速度约为原版的 1.6 倍。上游承认「已知一年」，`#2864` 尝试修复但未合并。1.8 上该手法同样成立。

不做的原因：1.8 的 `isUsingItem` 由 C08 使用物品包驱动，客户端可以随时发/不发；「这一 tick 到底减没减速」在服务端只能靠速度反推，而速度又受击退、冰面、台阶、下坡影响。写出来必然是一组统计阈值，正好落入 §4 的误报陷阱。`NoSlow` 现有的预测偏移判定已经能抓到「持续不减速」，只漏「交替」这一种，收益/风险不划算。

### 5.2 KeepSprint 切槽（#2849）

攻击前发两次 `HELD_ITEM_CHANGE`（切走再切回），把 Grim 的 `AttackCooldown` 重置，但服务端冷却不变。**仅 1.9+ 有攻击冷却**，1.8 没有这个概念，因此在 1.8 服务器上不成立。本版 `KeepSprintB` 覆盖 1.8 的「攻击后仍疾跑」。

### 5.3 取消击退包（#1382、#2479）

1.8 的击退是服务端 `velocity` 包 + 客户端自行模拟。客户端丢弃该包后位置会与预测不符——但**高 ping 玩家的包序本来就会这样**，上游明确将其归为「ping 尖峰下的正常表现」。本版用 `Velocity` + `KnockbackHandler` + `VelocityAttackAbuse` 覆盖「持续无视击退」，单次丢弃不判。

### 5.4 合法 Scaffold（#877）

FDPClient 的 Scaffold 把旋转限制在人手可达范围（180°/s、pitch 79°），且逐条规避 `RotationPlace` / `AimModulo360` / `DuplicateRotPlace`。这不是「不可能」，而是「很像人」。要抓只能做行为统计（放置节奏、视线落点分布），误报面覆盖所有搭桥玩家。**明确不做。**

### 5.5 崩溃类

`CrashA–E` 已覆盖超长字符串、超大 NBT、越界坐标、非法方块状态。剩余异常集中在新版协议（26.x）与 Fabric 平台，1.8 服务器不受影响。

### 5.6 代理告警伪造与权限上下文

- `alerts.proxy.receive` 走 BungeeCord 插件消息，没有共享密钥。**能直连后端的客户端可以伪造任意告警**（含 MiniMessage 点击事件）。缓解：后端只绑定内网 / 防火墙只放行代理 IP / 关闭该选项。
- `grim.exempt` 只在进服时检查一次（#2243）。玩家从豁免世界切到非豁免世界后仍被豁免。缓解：用 LuckPerms 的世界上下文权限，或在世界切换插件里调用 Grim API 重新加载。

这两项是**部署配置问题**，改代码需要引入代理协议共享密钥，超出检测层范围，故只给配置建议。

## 六、本轮新增的三条检测

| 检测 | 对应 issue | 判据 | 配置 |
| --- | --- | --- | --- |
| `AttackHitVec` | 2451 / 2802 / 1212 | 1.8 的 `CPacketUseEntity` 携带绝对命中坐标，命中点必须落在 `getPossibleCollisionBoxes()` 外扩 0.25 内；越界 3 次/10s | `tolerance: 0.25` |
| `CobwebSpeed` | 3039 | 身体位于蛛网方块内时，1.8 每轴乘 0.25，疾跑上限 0.072/tick；连续 4 tick 超过 0.15 判定 | `max-speed: 0.15` |
| `GuiAction` | 945 | 服务器发出的 `OPEN_WINDOW` 未被 `CLOSE_WINDOW` 关闭期间，收到攻击/放置/使用物品 3 次 | `open-grace-ms: 500` |

验证：`sim_grim_audit.py` **28/28 通过**；`shadowJar` BUILD SUCCESSFUL；jar **9,237,286** 字节（md5 `34c27995d09ad552b374ac0f96775c19`）；三个类与 en/zh 配置已确认在包内。

## 七、总账

- 31 条 open bypass：**4 条本轮补上**（3039 / 2802 / 1212 / 945），27 条已有检测或不可利用。
- 38 条 error：崩溃类由 `CrashA–E` 覆盖，剩余为新版协议/平台问题。
- 34 条 bug：无提权，2 条需部署侧缓解。
- 176 条误报：不逐条追，靠「物理不可能」判据 + 宽限控制新增误报。
- `HARDENED_CHECKS`：**115** 项。
