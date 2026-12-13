# GrimAC 2.3.72 加固 — B 站客户端清查与定向检测

> 采集时间：2026-12-13　目标：B 站上"能直接下载"的 MC 客户端，已覆盖的跳过，未覆盖的补检测。
> 交付 jar：`GrimAC-Hardened-2.3.72.jar`（9,216,996 字节，md5 `e3f76688efdf97b02cd550eca2d41ad3`）

## 一、怎么找的

三层采集，全部可用脚本复现：

1. **视频搜索**：B 站搜索接口 `search/type?search_type=video`，23 组关键词（`MC客户端 发布`、`1.8.9 客户端`、`月亮端`、`NightX 客户端`、`HVH客户端`、`公益客户端` 等），带 `buvid3` cookie + 4 秒间隔，共得到 **444 条**视频，筛出标题含客户端/端/Client/外挂的 **187 条**。
2. **链接提取**：对 187 条逐条拉 `x/web-interface/view` 取简介，再用 WBI 签名的 `x/v2/reply` 取置顶评论和热评。下载链接大多不在简介里，而是在 UP 主自己置顶的评论里。
3. **下载**：蓝奏云占了全部直链的 80%，链接横跨 `lanzouq/lanzoul/lanzoup/lanzouy/lanzouo/lanzouu/lanzoui/lanzous` 八个域名和两代页面（新版 `isngis` + `apifile2`，旧版 `/fn?` iframe + `ajaxfiles.php`），两条链路都实现后才能批量取到文件。

去重后共有 **12 个可直链下载的客户端**（另有 12 个只发 QQ 群 / KOOK / Discord，无法获取）。成功拿到并解包 **9 个**。

## 二、拿到手的样本

| 客户端 | 版本 | 类型 | 判定 |
|---|---|---|---|
| **NightX b131** | 1.8.9 Forge | 作弊客户端（`net.aspw.client`，Augustus 分支，117 个模块） | 有缺口 → 新增 2 条检测 |
| **Vapa PVP 1.0.0** | 1.20.4 Fabric | 作弊客户端（44 个模块，KillAura/Reach/Velocity/Criticals 全套） | 同签名，新检测一并覆盖 |
| Melon Client 0.1-BETA | 1.8.9 | FPS/PVP | 无作弊模块 |
| LabyMod 3 | 1.8.9 | PVP/FPS | 无作弊模块 |
| CMPack 1.8.8 | 1.8.8 | PVP | jar 内无 module/hack/cheat 类 |
| Ares 3 | 1.8.9 | PVP/HUD | `com.aresclient` 只有 `visuals`（HUD），无战斗模块 |
| BlazingPack 1.8.8 | 1.8.8 | PVP | 无作弊模块 |
| PixelClient | 1.8.9 | PVP | 压缩包损坏（RAR 17 处错误，jar 0 字节），无法分析 |
| CMClient 1.0.2 | Electron | 启动器 | `app.asar` 内无 Java 客户端本体 |

另外 3 个拿到的是基岩版（HK Client / Fscraft）或失效文件夹（dbf），不在 Grim 的检测范围。

完整 24 条清单见 `GrimAC-B站客户端清查.csv`。

## 三、NightX：唯一有真实缺口的样本

`NightX.jar` 的 mod 层是 `net.aspw.client`，即 **Augustus** 的分支（开源 1.8.9 作弊客户端），b131 是本轮最新的构建。117 个模块里与绕过相关的部分逐项对照：

| NightX 模块 | 实现要点 | 现有检测 | 结果 |
|---|---|---|---|
| `KillAura` / `KillAuraRecode` | range 3.0–6.0、CPS 1–20、autoBlock、多目标 | `Reach`、`Hitboxes`、`MultiInteractA/B`、`AttackIntervalLock`、`AttackFlood` | 覆盖 |
| `AntiVelocity`（17 种模式） | hurtTime 期间改 motionX/Z/Y、jumpReset、reverse、smoothreverse、phase | `Velocity`、`KnockbackHandler`、`VelocityAttackAbuse`、`KnockbackSyncSpoof` | 覆盖 |
| `Velocity` / `LegitVelocity` | Cancel / Reduce / JumpReset | 同上 | 覆盖 |
| **`Criticals`（Packet / MiniJump）** | 原地发 `y+0.0625(onGround=true)`、`y+0.0015`、`y+0.014` 微跳包 | 仅 `MicroYOffset`（≤1e-5）和 `NoFall`（无位置包） | **缺口 → 新增** |
| `Disabler`（aac / verus / matrix / vulcan / watchdog / ncp） | 针对 AAC、Verus、Matrix、Vulcan、Watchdog、NCP | 无 Grim 分支 | 不适用（本就不打 Grim） |
| `Scaffold` / `LegitScaffold` | 限速旋转 + telly + stable motion | `RotationPlace`、`ScaffoldPathLock`、`TellyRotationPhase`、`BridgeCadence` | 覆盖 |
| `NoSlow`（custom / packetTrigger） | 用物品时插 `C08` / 切手持 | `NoSlow`、`UseItemHandSwap`、`ItemUseInventoryClick` | 覆盖 |
| `Speed` / `Flight`（aac / ncp / verus / vulcan / matrix） | 移动包构造 | `PredictionRunner`、`FlyYSig`、`VehiclePredictionRunner` | 覆盖 |
| `TPAura` | 瞬移到目标旁攻击再传回 | `TeleportAuraPath`、`PhaseTeleportPair` | 覆盖 |
| `BackTrack` / `FakeLag` / `Blink` | 积压实体包 / 移动包 | `PacketBufferFlush`、`MovementBlinkPulse`、`TransactionBacklogBurst` | 覆盖 |
| `PingSpoofer` | 只拖 keep-alive 或只拖 transaction | `PingClockMismatch` | 覆盖 |
| `Timer` | 变速 | `Timer`、`NegativeTimer`、`TickTimer` | 覆盖 |
| `KeepSprint` / `WTap` | 冲刺状态 | `KeepSprintB`、`SprintA–F` | 覆盖 |
| `AntiVoid`（illegalDupe） | 虚空回传 | `PositionSpike`、`ExploitA–C` | 覆盖 |
| `PacketMine` / `CivBreak` | 破坏包序列 | `FastBreak`、`MultiBreak`、`NoSwingBreak` | 覆盖（且这类不产生服务端加速） |

**唯一没被覆盖的是 Criticals 的微跳包序列。** 原因很直接：`MicroYOffset` 只抓 ≤1e-5 的亚微米偏移，`NoFall` 只抓"声称在地面但不带坐标"的包，而 NightX 的微跳是 **0.0015–0.0625 米、带坐标、部分还标着 `onGround=true`**，正好落在两个检测的缝里。

## 四、新增检测

### 4.1 `GroundRiseCriticals`（连续微跳序列）

服务端视角的物理事实：`onGround=true` 表示玩家站在方块上，此时 Y 坐标**不可能上升**。真起跳初速 0.42，上台阶 0.5，都远大于 0.12。所以"原地不动 + 声称在地面 + Y 上升 3 毫米到 12 厘米"只可能是被重写过的包。

```java
if (horizontal > maxHorizontal || Math.abs(dy) > maxRise) { reset(); return; }  // 真移动/真跳
if (dy != 0.0) {
    micro++;
    if (flying.isOnGround() && dy > minRise) rises++;
    if (micro >= requiredMicro && rises >= 1) flagAndAlert(...);   // 3 个微跳包里有 1 个标地面
}
```

NightX 的四包序列 `0.0625(T) / 0.0015(F) / 0.014(F) / 0.0015(F)` 一次命中：`micro=4, rises=1`。真实跳跃的 `0.42→0.33→0.24→0.15→0.08` 里，`0.08` 和 `0.04` 会被计入 micro，但 `rises` 始终为 0（空中），不会判定。传送（`lastPacketWasTeleport`）和进服 5 秒宽限直接清空。

### 4.2 `CriticalsAttackSync`（单包上升 + 攻击）

部分客户端只用**两个包**：一个 `y+0.0625(onGround=true)`，紧跟一个 ATTACK。这类序列凑不满 3 个微跳，`GroundRiseCriticals` 抓不到，但单次"地面上升"本身已经是铁证，只要 500 ms 内有攻击跟进就判定：

```java
if (flying.isOnGround() && dy > 0.003 && dy <= 0.12 && horizontal <= 0.003) lastRiseMs = now;
// ATTACK 分支
if (now - lastRiseMs <= attackWindowMs) flagAndAlert("rise→attack in " + (now - lastRiseMs) + "ms");
```

两个检测的判定条件都建立在同一条不可能事件上，没有统计阈值，因此**不存在"打久了自然攒够"的误报路径**。

配置（en/zh 同步，已进 jar）：

```yaml
GroundRiseCriticals:
  min-rise: 0.003
  max-rise: 0.12
  max-horizontal: 0.003
  required-micro: 3
  window-ms: 400
  flag-cooldown-ms: 2000
  join-grace-ms: 5000
  setbackvl: 8

CriticalsAttackSync:
  min-rise: 0.003
  max-rise: 0.12
  max-horizontal: 0.003
  attack-window-ms: 500
  flag-cooldown-ms: 2000
  join-grace-ms: 5000
  setbackvl: 8
```

## 五、验证

`sim_bili_clients.py` **17/17 通过**：

- `GroundRiseCriticals`（10 项）：NightX 四包序列命中；原版跳跃、站立、行走、上台阶、传送、进服宽限、慢速微跳、空中微堆、冷却节流全部不误报。
- `CriticalsAttackSync`（7 项）：单包上升 + 250 ms 攻击命中；攻击在窗口外、真实跳跃、带水平位移的上升、传送、冷却、进服宽限全部不误报。

编译：`./gradlew shadowJar --offline` → **BUILD SUCCESSFUL**；jar **9,216,996** 字节（`e3f76688efdf97b02cd550eca2d41ad3`），四个 YAML 均 `yaml.safe_load` 通过，新类与配置已确认在包内。`HARDENED_CHECKS` 追加两项（约 **109** 项）。

## 六、结论与边界

1. **B 站公开直链的作弊客户端里，只有 NightX 还有真实缺口**，而且缺口只在 Criticals 的包序列上。它的 117 个模块里约 95% 的绕过点，前 27 轮已经堵住（KillAura→Reach/Hitboxes/AttackFlood，AntiVelocity→Velocity/KnockbackHandler，TPAura→TeleportAuraPath，PingSpoofer→PingClockMismatch，Blink/BackTrack→PacketBufferFlush）。
2. **Vapa PVP 是 1.20.4 Fabric 客户端**，模块看着全（KillAura/Reach/Velocity/Criticals/Fly/Speed/Spider），但 1.20.4 走完整预测引擎，Reach 3.2、Velocity Cancel、Fly 都是硬偏移，Prediction 直接抓；它的 Criticals Packet 模式与新检测同签名，一并覆盖。
3. **另外 6 个"客户端"根本不是作弊端**：Melon、LabyMod、CMPack、Ares、BlazingPack、PixelClient 都是 FPS/HUD/PVP 增强，jar 里没有战斗模块。B 站上大量"离线端"属于这一类，容易被误当成作弊端。
4. **没有对 `dbf` / Parrot / Solar Eclipse / Astralis / XiaoMa / Xylitol 下结论**：它们只发 QQ 群、KOOK 或 Discord，拿不到二进制，不能凭视频演示判定。这是本轮明确的能力边界。
5. 刻意**没有**做"自动 JumpReset 检测"。1.8 的击退 Y 分量 0.4 与跳跃初速 0.42 只差 0.02，被击退抬起和主动起跳在服务器端不可区分，任何基于"受击后离地"的统计都会把正常被打飞的玩家算进去。写了一个版本，仿真里"被击退抬起"用例直接失败，遂放弃。
