#!/usr/bin/env python3
"""Isomorphic simulation of SuspicionTierManager (Java) tier/countdown/punish logic.

Mirrors:
  - peak VL is used for tier selection (decay cannot drop a tier)
  - same-tier flags only refresh the tag, never reset the countdown
  - a higher tier escalates immediately and restarts the countdown
  - display-seconds == 0 -> punish on the spot
  - test-mode / bypass permission suppress the actual command
"""

import sys

CFG = {
    "enabled": True,
    "tiers": [
        {"id": "moderate", "vl": 40, "label": "疑似外挂", "duration": "1h", "display": 15, "enabled": True},
        {"id": "heavy", "vl": 90, "label": "外挂", "duration": "1d", "display": 10, "enabled": True},
        {"id": "extreme", "vl": 200, "label": "超级暴力", "duration": "30d", "display": 0, "enabled": True},
    ],
}


class Tier:
    def __init__(self, d, index):
        self.id = d["id"]
        self.vl = d["vl"]
        self.label = d["label"]
        self.duration = d["duration"]
        self.display = d["display"]
        self.index = index


class Sim:
    def __init__(self, cfg=None, test_mode=False, bypass=False):
        cfg = cfg or CFG
        self.enabled = cfg["enabled"]
        self.tiers = [Tier(t, i) for i, t in enumerate(sorted([t for t in cfg["tiers"] if t["enabled"]], key=lambda t: t["vl"]))]
        self.test_mode = test_mode
        self.bypass = bypass
        self.peak = 0
        self.tier_index = -1
        self.remaining = 0
        self.tag = None
        self.next_tick = None
        self.punished = False
        self.commands = []
        self.events = []

    def tier_for(self, vl):
        best = None
        for t in self.tiers:
            if vl >= t.vl:
                best = t
        return best

    def on_flag(self, total, t):
        if self.punished or self.bypass or not self.enabled or not self.tiers:
            return
        self.peak = max(self.peak, total)
        tier = self.tier_for(self.peak)
        if tier is None or tier.index < self.tier_index:
            return
        if tier.index == self.tier_index:
            if self.tag is not None:
                self.tag = f"{tier.label} VL {self.peak} | {self.remaining}s"
            return

        self.tier_index = tier.index
        self.remaining = max(0, tier.display)
        self.events.append((t, "tier", tier.id, self.peak))

        if self.remaining == 0:
            self.punish(tier, t)
            return

        self.tag = f"{tier.label} VL {self.peak} | {self.remaining}s"
        self.next_tick = t + 1000

    def tick(self, t):
        if self.punished or self.tier_index < 0:
            return
        tier = self.tiers[self.tier_index]
        self.remaining -= 1
        if self.remaining <= 0:
            self.punish(tier, t)
            return
        self.tag = f"{tier.label} VL {self.peak} | {self.remaining}s"
        self.next_tick = t + 1000

    def punish(self, tier, t):
        self.punished = True
        self.tag = None
        self.tier_index = -1
        cmd = f"tempban %player% {tier.duration} [GrimAC] {tier.label} VL={self.peak}"
        self.events.append((t, "punish", tier.id, self.peak))
        if self.test_mode:
            self.commands.append(("[test-mode] " + cmd, False))
        else:
            self.commands.append((cmd, True))

    def run(self, timeline, end_ms=400_000):
        """timeline: list of (t_ms, total_vl) flags; ticks are simulated every second."""
        flags = sorted(timeline)
        fi = 0
        for t in range(0, end_ms + 1, 1000):
            while fi < len(flags) and flags[fi][0] == t:
                self.on_flag(flags[fi][1], t)
                fi += 1
            if self.next_tick is not None and t >= self.next_tick:
                self.tick(t)


def check(name, cond, detail=""):
    print(("PASS  " if cond else "FAIL  ") + name + (("  <- " + detail) if detail and not cond else ""))
    return cond


def main():
    ok = True

    # A. legit, VL never reaches moderate
    s = Sim()
    s.run([(0, 12), (30_000, 25), (60_000, 38)])
    ok &= check("A 低于中度阈值：无标签、无封禁", s.tag is None and not s.commands, str(s.events))

    # B. moderate 40 -> tag for 15s -> ban 1h
    s = Sim()
    s.run([(0, 40)])
    tags = [e for e in s.events if e[1] == "tier"]
    ok &= check("B 中度触发标签", len(tags) == 1 and tags[0][2] == "moderate", str(s.events))
    ok &= check("B 15s 后封禁 1h", s.punished and s.commands and "1h" in s.commands[0][0], str(s.commands))
    ok &= check("B 封禁时刻 15s", s.events[-1][0] == 15_000, str(s.events))

    # C. 40 -> escalate to 120 at 5s -> heavy countdown restarts -> ban 1d at 15s
    s = Sim()
    s.run([(0, 40), (5_000, 120)])
    ok &= check("C 5s 时升级重度", any(e[1] == "tier" and e[2] == "heavy" and e[0] == 5_000 for e in s.events), str(s.events))
    ok &= check("C 重度 10s 后封禁 1d", s.events[-1][0] == 15_000 and "1d" in s.commands[0][0], str(s.events) + str(s.commands))

    # D. extreme -> instant 30d
    s = Sim()
    s.run([(0, 210)])
    ok &= check("D 超级暴力：0s 立即封禁 30d", s.events[-1][0] == 0 and "30d" in s.commands[0][0], str(s.events))
    ok &= check("D 超级暴力不出标签", s.tag is None, str(s.events))

    # E. peak semantics: hit 40, VL decays to 5, still banned
    s = Sim()
    s.run([(0, 40), (2_000, 5), (4_000, 8)])
    ok &= check("E VL 回落仍按峰值封禁", s.punished and "1h" in s.commands[0][0], str(s.events))

    # F. repeated same-tier flags must not reset the countdown
    s = Sim()
    s.run([(0, 40)] + [(i * 1000, 45 + i) for i in range(1, 14)])
    ok &= check("F 持续同档举报不重置倒计时（15s 封禁）", s.events[-1][0] == 15_000, str(s.events))

    # G. bypass permission
    s = Sim(bypass=True)
    s.run([(0, 500)])
    ok &= check("G grim.suspicion.bypass 免疫", not s.commands and s.tag is None)

    # H. test-mode: no command dispatched
    s = Sim(test_mode=True)
    s.run([(0, 40)])
    ok &= check("H test-mode 只记录不执行", s.commands and s.commands[0][1] is False, str(s.commands))

    # I. disabled
    s = Sim(cfg={"enabled": False, "tiers": CFG["tiers"]})
    s.run([(0, 900)])
    ok &= check("I 总开关关闭", not s.commands)

    # J. aggregated VL dedupe (mirror of PunishmentManager.getTotalViolations)
    groups = [["a"] * 5 + ["b"] * 3, ["a"] * 5, ["c"] * 2]
    counts = {}
    for g in groups:
        per = {}
        for k in g:
            per[k] = per.get(k, 0) + 1
        for k, v in per.items():
            counts[k] = max(counts.get(k, 0), v)
    ok &= check("J 跨组去重后总分 = 5+3+2", sum(counts.values()) == 10, str(counts))

    print()
    print("RESULT:", "ALL PASS" if ok else "SOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
