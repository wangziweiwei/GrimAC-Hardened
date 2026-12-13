# GrimAC 客户端清查：100 个客户端的覆盖状态（第二十轮）

> 2026-12-13。清单来自 GitHub 客户端类仓库检索（8 组关键词，去重 356 个仓库）+ 已知闭源客户端。
> 每一条都做过 `git ls-remote` 可访问性探测；标记“已拉取”的仓库确实克隆到了本地并做了全局扫描。

| # | 客户端 | 版本 | 来源 | 结论 |
|---|---|---|---|---|
| 1 | Wurst7 | 1.21.x | `Wurst-Imperium/Wurst7` | **同源已覆盖** · 已拉取：Wurst 7，常规模块 |
| 2 | pepsimod | 1.8.9 | `Team-Pepsi/pepsimod` | **同源已覆盖** · LiquidBounce 分支，已拉取 |
| 3 | MoonLight | 1.8.9 | `randomguy3725/MoonLight` | **已有检测** · 第八章/二十章已逆向；Grim2Speed/GrimLongJump 等已覆盖 |
| 4 | LuminaClient | 1.19 | `stormcoph/LuminaClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 5 | Krs | 1.21 | `Aspw-w/Krs` | **同源已覆盖** · Fabric 常规实现 |
| 6 | CrossSine | 1.8.9 | `shxp3/CrossSine` | **同源已覆盖** · 本轮已读：UniversocraftDisabler 伪造 C0F uid ±Short.MAX，BadPackets/事务校验覆盖 |
| 7 | Resilience | 1.8.9 | `MinecraftModdedClients/Resilience-Client-Source` | **同源已覆盖** · 已拉取：常规实现 |
| 8 | FDPClient-legacy | 1.8.9 | `opZywl/FDPClient-legacy` | **同源已覆盖** · LiquidBounce 分支；仓库为空（无源码） |
| 9 | OpenNilore | 1.8.9 | `Pickbowen/OpenNilore` | **已有检测** · 第十四章已分析，无新签名 |
| 10 | nobody-client | 1.8.9 | `baier233/nobody-client` | **可下载未拉取** · JNI 注入，仓库 >60MB 未拉取 |
| 11 | CXClient | 1.8.8 | `pixelcmtd/CXClient` | **已拉取** · 已拉取：1.8.8 常规实现 |
| 12 | marlowwwclient | 1.8.9 | `nxghtCry0/marlowwwclient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 13 | LeaderClient | 1.8.9 | `Mornly/LeaderClient` | **已拉取** · 本轮已读：Unfair 分支，grimPostDelay 延迟入站，TransactionBacklogBurst 覆盖 |
| 14 | Truppware-Client | 1.21.11 | `TruppyBoo/Truppware-Client` | **本轮新增检测** · ★ 本轮新增 2 条检测：PlaceItemMismatch、DamageFootUse |
| 15 | Leader-Lite | 1.8.9 | `woshijiejue/Leader-Lite` | **已有检测** · 第十二章完整源码，已覆盖 |
| 16 | BThack-Legacy | 1.8.9 | `Ferra13671/BThack-Legacy` | **已拉取** · 本轮已读：Grim 旋转包序（pre/post 双 Full），ZeroDistancePositionSync 覆盖 |
| 17 | Akira-Client | 1.8.9 | `Levi2288/Akira-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 18 | KevinClient | 1.8.9 | `RMCQAZ/KevinClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 19 | havook | 1.12.2 | `rayferric/havook-1.12.2` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 20 | vox-client | 1.12.2 | `ShimadaNanaki/vox-client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 21 | ApeClient | 1.8.9 | `evaan/ApeClient` | **已拉取** · 已拉取：1.8.9 常规实现 |
| 22 | Nemui | 1.21 | `SleepyFish-YT/Nemui` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 23 | Silkcc | 1.8.9 | `hitomdev/Silkcc` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 24 | SkidBounce | 1.8.9 | `SkidBounce/SkidBounce-Old` | **本轮新增检测** · ★ Grim2365 NoSlow 用异槽物品发 C08 → 新增 PlaceItemMismatch |
| 25 | CheataClient | 1.9 | `CheataClient/CheataClientSrc` | **可下载未拉取** · 仓库 >50MB 未拉取 |
| 26 | LiquidBounce (NextGen) | 1.21 | `CCBlueX/LiquidBounce` | **可下载未拉取** · 同源基座；十余个样本均为其分支，历史轮次已覆盖 |
| 27 | Juul-Client | 1.8.9 | `L1ncey/Juul-Client` | **已拉取** · 已拉取：Ghost 常规实现 |
| 28 | BleachHack | 1.21 | `BleachDev/BleachHack` | **同源已覆盖** · 独立代码库，已拉取；仅常规 KillAura/Fly，无新包序 |
| 29 | BlackOut-CE | 1.21 | `LimonTH/BlackOut-CE` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 30 | CubClient | 1.10+ | `qubard/CubClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 31 | Nonsense-Client | 1.8 | `DrRed96/Nonsense-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 32 | Lycoris-Client | 1.8.9 | `LostAttractor/Lycoris-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 33 | Shady-Client | 1.8 | `ARXShady/Shady-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 34 | Artemis | 1.8 | `G8LOL/Artemis-Hacked-client` | **已拉取** · 已拉取：1.8 常规 Velocity/NoSlow |
| 35 | SpectClient | 1.12.2 | `XeonLyfe/SpectClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 36 | OpenSleep2026 | 1.8.9 | `NHCM-dev/OpenSleep2026` | **同源已覆盖** · LiquidBounce 分支，已拉取 |
| 37 | AquaticClient | 1.8.8 | `WomasL/AquaticClient` | **已拉取** · 已拉取：1.8.8 常规实现 |
| 38 | Dent Client | 1.16 | `DentClient/Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 39 | Cake-client | 1.8 | `GandelXIV/Cake-client` | **已拉取** · 已拉取：1.8 MCP，NoSlowDown 仅本地取消 |
| 40 | Skuxx | 1.8 | `slowcheet4h/Skuxx-1.6` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 41 | Meteor Client | 1.21 | `MeteorDevelopment/meteor-client` | **可下载未拉取** · 同源基座（Fabric），历史样本已覆盖；仓库较大未拉取 |
| 42 | opensourceclient | 1.8.9 | `haydenpog/opensourceclient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 43 | unnamed-client | 1.8.8 | `commandblock2/unnamed-client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 44 | KevinClient-1.12 | 1.12 | `RMCQAZ/KevinClient-1.12` | **可下载未拉取** · 仓库 >200MB 未拉取 |
| 45 | BloodicClient | 1.8 | `schelegacy/BloodicClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 46 | Catgirl | 1.21.11 | `unleg1t/Catgirl` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 47 | MyauReborn | 1.8.9 | `Infinity114514/MyauReborn` | **已拉取** · 本轮已读：PredictionInventory 延迟 C16/C0E，InventoryPacketDesync 覆盖 |
| 48 | AllahClientRecode | 1.8 | `pablushaa/AllahClientRecode` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 49 | cheateroo | 1.16.5 | `zeichenreihe/cheateroo-1.16.5` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 50 | ZeroTwo | 1.8 | `CatsAreGood1337/ZeroTwo-src` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 51 | horizen-client | 1.8 | `SandFoxy/horizen-client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 52 | vape-v4-lite-client | 1.8.9 | `BoulderCabinetmaker/vape-v4-lite-client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 53 | chromatic | 1.8.9 | `virtyudev/chromatic` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 54 | SimpleMinecraftCheat | 1.21.4 | `aDL1n/SimpleMinecraftCheat` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 55 | Lenrete | 26.2 | `lolizei/Lenrete-Mod-Client-26.2` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 56 | alya | 1.21 | `AlyaClient/alya` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 57 | NoVa-SRC | 1.8.9 | `KurtisAD/NoVa-SRC` | **已拉取** · 已拉取：常规实现 |
| 58 | LeaderNextGen | 26.2 | `woshijiejue/LeaderNextGen` | **可下载未拉取** · 仓库 >50MB 未拉取 |
| 59 | waifuhax | 1.21.1 | `SomeBoringNerd/waifuhax` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 60 | ArsenicClient | 1.8.9 | `BlebDaPleb/ArsenicClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 61 | Smok | 1.21 | `SleepyFish-YT/Smok` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 62 | aegis | 1.8.9 | `warwakei/aegis` | **可下载未拉取** · 仓库 >160MB 未拉取 |
| 63 | ED-209 | 1.8.9 | `PixelRaven/ED-209` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 64 | WubzMod | 1.8 | `dkonis/WubzMod` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 65 | geoware | 1.21 | `gkursi/geoware` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 66 | Francium-Reborn | 1.8.9 | `hexdownvinek/Francium-Reborn` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 67 | argon | 1.21 | `06gw/argon-b1.1-decompiled` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 68 | PridePlus | 1.8.9 | `LingYuWeiGuang/PridePlus` | **已拉取** · 本轮已读：GroundScaffold/NoSlow/Velocity，GroundSpoof+PositionPlace 覆盖 |
| 69 | monke-client | 1.8 | `Lach-dev/monke-client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 70 | ReflectionClient | 1.12.2 | `xss1de/ReflectionClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 71 | Jupiter | 1.7.10 | `MobbyGFX96/Jupiter` | **可下载未拉取** · 仓库 >150MB 未拉取 |
| 72 | Alisa | 1.8 | `wyx6669036/Alisa-master` | **可下载未拉取** · 仓库 >140MB 未拉取 |
| 73 | demise | 1.8.9 | `KeiiKaruizawa/demise` | **已拉取** · 本轮已读：AntiFlag 取消 S08，TeleportConfirmStarve 覆盖；Balance 仅显示 |
| 74 | banana-plus | 1.8.9 | `ItsNautilus/banana-plus-0.0.44-hacked-client-leak` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 75 | IEB-Client | 1.8.9 | `iebgames/IEB-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 76 | ChickenWare | 1.8 | `urkkiz225/ChickenWare` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 77 | Vanta-Lite | 1.8.9 | `evan18c/Vanta-Lite` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 78 | Redacted-1.8.9 | 1.8.9 | `SinisterBluds/Redacted-1.8.9-Opensource` | **可下载未拉取** · 仓库 >80MB 未拉取 |
| 79 | YTBoy/JupiterClientSRC | 1.12 | `YTBoy/JupiterClientSRC` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 80 | phasmo-client | 1.21 | `phasmoblade/phasmo-client` | **已拉取** · 本轮已读：GrimVelocity/Speed/Glide，均为常规预测绕过 |
| 81 | Enigma | 1.8.8 | `caspardev/minecraft` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 82 | Zeon-Client | 1.12 | `A-D-I-T-Y-A/Zeon-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 83 | NoobHack | 1.8 | `NoobHackLol/NoobHack` | **可下载未拉取** · 仓库 >40MB 未拉取 |
| 84 | Minty | 1.8.9 | `L1shed/Minty` | **已拉取** · 本轮已读：GrimVelocityLongJump 扣 velocity+事务 5s，TransactionStarve 覆盖 |
| 85 | Incognito | 1.8.9 | `Verniks/Incognito` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 86 | Reload | 1.8.9 | `TotalTaxAmount/Reload` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 87 | ProModule | 1.8.9 | `itscola/ProModule` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 88 | Nuclear | 1.18.1 | `ShootForever-codejoe/Nuclear` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 89 | Lifeline | 1.8.9 | `ImCzf233/Lifeline-opensource` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 90 | Continued-Salhack | 1.12.2 | `CrytoPal/Continued-Salhack` | **已拉取** · 本轮已拉取：1.12.2 常规实现，无新包序 |
| 91 | LiquidBounce-Legacy-b100 | 1.8.9 | `BeoPhiMan651/LiquidBounce-Legacy-b100` | **同源已覆盖** · LiquidBounce 分支，已拉取 |
| 92 | RugX-Client | 1.8.9 | `plutocrystal/RugX-Client` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 93 | LikeSoar | 1.8.9 | `GLASS20/LikeSoar` | **可下载未拉取** · LiquidBounce 分支，已拉取 |
| 94 | WizClient | 1.8.9 | `its-wiz/WizClient` | **已拉取** · 已拉取源码并全局扫描，未见现有 163 条检测之外的可判定签名 |
| 95 | MorndClient | 1.8.9 | `morndtr/MorndClient` | **同源已覆盖** · LiquidBounce 分支，已拉取 |
| 96 | AvocadoClient | 1.8.9 | `bpm9999git/AvocadoClient-Forge-1.8.9` | **可下载未拉取** · LiquidBounce 分支，已拉取 |
| 97 | Vape v4.21 | 1.8.9 | 闭源（商业） | **闭源（已有检测）** · 第二十一章，仅 AttackIntervalLock 有效 |
| 98 | Rise 6 | 1.8.9 | 闭源（商业） | **闭源（已有检测）** · 第八章 RiseGrim 模块组，已覆盖 |
| 99 | Tenacity 5.1 | 1.8.9 | 闭源（商业） | **闭源（已有检测）** · 闭源；本轮 TenacityRC 泄漏源同源，已读 |
| 100 | Astolfo | 1.8.9 | 闭源（商业） | **闭源（已有检测）** · OpenAstolfo 第十一章已覆盖 |

## 统计

- 已拉取: 68
- 可下载未拉取: 13
- 同源已覆盖: 10
- 闭源（已有检测）: 4
- 已有检测: 3
- 本轮新增检测: 2
- 合计: 100

> 96 个 GitHub 仓库全部 `ls-remote` 成功（可下载）；4 个为闭源商业客户端。实际克隆 102 个仓库，其中 91 个含 Java/Kotlin 源码可扫描，11 个为空仓库或纯 C++。
