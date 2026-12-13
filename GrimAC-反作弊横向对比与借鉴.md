# 反作弊横向对比：从 NoCheatPlus 与 Intave 借来的三条检测

本轮的目标不是再堆阈值，而是把别家反作弊已经验证过的**判定范式**搬过来，补上 Grim 在"几何复核"上的空洞。

## 一、调研范围

| 项目 | 状态 | 能读到什么 |
| --- | --- | --- |
| **NoCheatPlus**（Updated fork，GPLv3） | 完整源码，已克隆 | `checks/fight`、`checks/combined`、`checks/net`、`checks/inventory`、`checks/blockplace`、`checks/moving` |
| **Intave**（Source-available） | 官方文档 + 公开源码镜像 | 11 个 check 的职责与判定口径（AttackRaytrace / InteractionRaytrace / ClickPatterns / Heuristics / Physics …） |
| **GrimAC**（本工程基线） | 完整源码 | prediction engine、transaction、168 个检测类 |
| **Matrix / Vulcan / Polar** | 闭源 | 仅能从官方特性表与配置文档反推检测项名称 |
| **Frequency / Themis** | 仓库已不可访问（401） | 只能引用二手描述，不作结论 |

闭源产品的"优点"无法验证到代码级，所以下面的结论只建立在**能读到实现**的两家上，其余仅作为检查项覆盖面的对照。

## 二、三家引擎的根本差异

| | NoCheatPlus | Intave | GrimAC |
| --- | --- | --- | --- |
| 核心方法 | 事件驱动 + 逐项约束（包络、频率、几何） | 重放客户端模拟 + 复核射线 | 逐 tick 物理预测 + 事务补偿 |
| 强项 | 覆盖面广，边界条件写得极细（液体、冰块、蛛网、梯子） | raytrace 系列把"服务端从不校验的东西"全部重算一遍 | 移动/速度的精度业界最高 |
| 弱项 | 每项独立阈值，组合攻击容易漏 | 部分 check 依赖长周期采样，误封成本高 | 战斗侧只有距离，没有方向与遮挡 |
| 对延迟的处理 | `TickTask.getLag()` 把阈值按服务器 lag 放大 | 用**客户端观测到的实体位置**重放射线 | transaction + 补偿实体位置 |

Grim 的移动侧已经强于两家，真正的空白在**战斗与交互的几何校验**：`Reach` 只量距离，`Hitboxes` 是一个空类，`MultiPlace` 只管同一 tick。

## 三、可迁移的优点清单

| # | 出处 | 做法 | 本轮处置 |
| --- | --- | --- | --- |
| 1 | NCP `fight.direction`、Intave `AttackRaytrace` | 服务端不校验攻击时的视线方向，必须自己算 | **落地 `AttackDirection`** |
| 2 | NCP `fight.visible` | 只用世界几何判断目标是否可见，**完全不读 yaw/pitch**，因此免疫假旋转 | **落地 `AttackThroughWall`** |
| 3 | NCP `blockplace.fastPlace` | 客户端 4 tick 的 `rightClickDelayTimer` 是硬下限，跨 tick 的频率也要管 | **落地 `FastPlace`** |
| 4 | Intave `InteractionRaytrace` | 放置/破坏/交互都应复核射线 | 放置已有 `RotationPlace`/`FarPlace`；破坏侧列为后续 |
| 5 | NCP `executeActions` 分档 | 按 VL 分档执行 log / cancel / cmd / kick | 已有 punishment groups，不改 |
| 6 | NCP `TickTask.getLag()` | 阈值随服务器 lag 归一化 | Grim 用 transaction ping 做同类事，不改 |
| 7 | Intave `Heuristics`（30–60 s 统计） | 长周期判定"整体概率极低" | **拒绝**，理由见第五节 |
| 8 | Intave `ClickPatterns` / NXAC `click-entropy` | 点击间隔的熵与方差 | **拒绝**，理由见第五节 |
| 9 | Intave `Physics` / Grim `PredictionRunner` | 模拟而非阈值 | 已是 Grim 核心，不动 |
| 10 | NCP `fight.selfHit` | 攻击自己的实体 id | 价值低（作弊端也不会这么做），不加 |

## 四、三条新检测的设计

### 4.1 AttackDirection

物理事实：原版客户端的 `getMouseOver` 只返回视线前方的实体，服务端的 `USE_ENTITY` 却不看朝向。所以"目标命中盒中心在背后仍能打中"在原版不可能出现。

```
look = (-sin(yaw)·cos(pitch), -sin(pitch), cos(yaw)·cos(pitch))
dir  = normalize(hitboxCentre - eye)
dot  = look · dir
角度 = acos(dot)
```

- 阈值 **100°**：不是 90°。多出来的 10° 用来吸收高延迟下"服务端实体位置 vs 客户端看到的实体位置"的偏差（200 ms、0.3 格/tick 时约 1.2 格，3 格距离下约 24°，但 100° 留了足够余量）。
- 只判 `dist ≤ 4.5`：再远的话角度误差随延迟线性放大，没有意义。
- 排除：旁观、载具、坐骑、死亡实体、非生物实体、进服 5 s。
- **单次不判**，5 s 内累计 2 次才 flag：一次不同步（受害者传送、区块重载）不会造成误封。

### 4.2 AttackThroughWall

这是 NCP `fight.visible` 的简化版。它最值得学的一点是**把 yaw/pitch 完全排除在判定之外**——只问"眼睛到目标是否被挡"，于是假旋转、rotation 不同步、静默瞄准都影响不到它。

实现：

1. 先测"眼睛 → 命中盒中心"；
2. 中心被挡时，再测命中盒八个角（内缩 0.08）；
3. **任意一条通畅即通过**（处理目标站在墙角的情况）；
4. 九条全被挡 → 计一次，10 s 内 3 次才 flag。

遮挡物判定刻意收窄，因为误报全在这里：

- 只有 `CollisionBox.isFullBlock()` 的方块算遮挡——半砖、楼梯、栅栏、门、箱子、蛛网、雪层由**几何**排除，不依赖名字表；
- 视觉透明的整格方块（玻璃、树叶、冰、信标、粘液块）按名字排除；
- 射线跳过起点 0.6 格、终点 0.3 格，避免把"自己身体所在方块"和"目标脚下方块"算成遮挡；
- 采样步长 0.2 格，斜穿整格至少经过 5 个采样点，不会漏；
- 只判 `dist ≤ 4.5`，进服 5 s 宽限；
- 3 次/10 s 的要求同时过滤了"别人刚放的方块服务端有、客户端还没收到"的那 100–300 ms 窗口。

### 4.3 FastPlace

1.8 客户端每次成功点击后把 `rightClickDelayTimer` 置为 4，也就是 **200 ms 的硬下限**。`MultiPlace` 只抓同一 tick 内的多次放置，Scaffold / FastPlace 每 tick 放一块（50 ms）正好从缝里过去。

- 间隔 `< 120 ms` 记为一次快速放置，连续 **4 个间隔**才 flag；
- `< 10 ms` 的视为同 tick 突发，交给 `MultiPlace`，不重复计；
- 间隔 `> 1.5 s` 断开连击，普通建造、塔接、战斗中断都不会累积；
- 阈值 120 ms 远低于 200 ms，留出客户端 tick 漂移与网络抖动的余量。

## 五、明确拒绝的三件事

**Intave 的长周期 Heuristics（30–60 秒采样）**。它需要大量样本才能得到有意义的置信度，本地实现要么阈值松到没效果，要么在低样本时误封。更关键的是，本轮三条检测都是**几何不可能**型判据，不依赖统计，已经覆盖了同一批作弊；再加一层统计只会增加误封面。

**点击熵 / 间隔方差**。1.8 客户端每 tick 最多一次攻击，butterfly clicking 到 20 CPS 时，间隔稳定在 50 ms 是完全合法的。用"方差低"判定自动点击器，会把所有高 CPS 玩家一起封掉。现有 `AttackIntervalLock` 只抓"所有间隔是同一个整数毫秒"，这个边界是安全的，不再往前推。

**NCP 的 SurvivalFly 包络模型**。它是 2018 年在没有 prediction 的情况下能做到的最好方案，但 Grim 的逐 tick 模拟在精度上严格更强。把包络搬过来只会引入第二套互相矛盾的判定。

## 六、验证

- `sim_anticheat_borrow.py`：**30/30 通过**。
  - AttackDirection：正面攻击、90° 侧击（阈值内）、180° 背击（第 2 次 flag）、超距、进服宽限、冷却节流。
  - AttackThroughWall：实心墙（第 3 次 flag）、玻璃缺口、半砖、墙角一条通畅、超距、宽限、冷却、窗口过期。
  - FastPlace：50 ms 连发（第 5 次放置 flag）、200 ms 正常节奏、中断重置、同 tick 跳过、宽限、冷却只 flag 一次。
- `./gradlew shadowJar --offline` → **BUILD SUCCESSFUL**，jar **9,227,820** 字节，md5 `333abb02bc7e3baa8a11718f914cd993`。
- 四个 YAML 通过 `yaml.safe_load`；三个类与 en/zh 配置确认在 jar 内。
- `HARDENED_CHECKS` 追加 3 项，合计 **112** 项。

## 七、结论

能读到源码的两家里，NoCheatPlus 的价值不在它的阈值，而在它**把"服务端不校验什么"列成了一张清单**：视线方向、目标可见性、跨 tick 放置频率。Intave 把这套思路推到极致——所有交互都重放一遍客户端射线。

Grim 的移动侧已经不需要向这两家学习，但战斗侧的"几何复核"是真空。本轮补的三条都属于同一类判据：**原版客户端在物理上做不到，所以不需要统计，也不需要长周期采样**。这类检测的误封风险最低，也最难被针对性绕过——绕过它不是改参数，而是要让客户端真的看向目标、真的站在看得见的位置。
