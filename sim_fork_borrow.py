#!/usr/bin/env python3
"""Pure-state-machine simulation of the two checks borrowed from GrimAC forks.

FrozenAttack   <- GroundedGrim FreezeDetector / FreezeAttack
FlyingToggleFlood <- Rise SpeedBhop double-C03 signature

The Python models mirror the Java field-by-field so that a changed threshold
shows up here first.
"""

FAIL = []


def check(name, got, want):
    ok = got == want
    print(("  PASS  " if ok else "  FAIL  ") + f"{name}: got={got} want={want}")
    if not ok:
        FAIL.append(name)


class FrozenAttack:
    def __init__(self, silence=1400, min_att=3, gap=150, need_tx=True):
        self.silence, self.min_att, self.gap, self.need_tx = silence, min_att, gap, need_tx
        self.last_flying = 0
        self.frozen = False
        self.attacks = 0
        self.last_attack = 0
        self.tx_at_freeze = 0
        self.flags = 0

    def reset(self):
        self.frozen = False
        self.attacks = 0
        self.last_attack = 0

    def flying(self, now):
        self.last_flying = now
        self.reset()

    def attack(self, now, tx, exempt=False):
        if exempt:
            self.reset()
            return False
        if self.last_flying == 0:
            self.last_flying = now
            return False
        silence = now - self.last_flying
        if silence < self.silence:
            self.reset()
            return False
        if not self.frozen:
            self.frozen = True
            self.attacks = 0
            self.last_attack = 0
            self.tx_at_freeze = tx
        if self.last_attack and now - self.last_attack < self.gap:
            return False
        self.last_attack = now
        self.attacks += 1
        if self.attacks < self.min_att:
            return False
        if self.need_tx and tx <= self.tx_at_freeze:
            return False
        self.flags += 1
        self.reset()
        return True


class FlyingToggleFlood:
    def __init__(self, max_run=3, req=3, win=120):
        self.max_run, self.req, self.win = max_run, req, win
        self.run = 0
        self.last_ground = False
        self.last_at = 0
        self.pairs = 0
        self.flags = 0

    def bare(self, now, ground, teleport=False):
        if teleport:
            self.run = 0
            return False
        adjacent = self.run > 0 and now - self.last_at <= self.win
        if not adjacent:
            self.run = 0
        elif ground != self.last_ground:
            self.run = 0
            self.pairs += 1
            self.last_ground = ground
            self.last_at = now
            if self.pairs >= self.req:
                self.pairs = 0
                self.flags += 1
                return True
            return False
        self.run += 1
        flagged = False
        if self.run >= self.max_run:
            self.run = 0
            self.pairs += 1
            if self.pairs >= self.req:
                self.pairs = 0
                self.flags += 1
                flagged = True
        self.last_ground = ground
        self.last_at = now
        return flagged

    def other_flying(self):
        self.run = 0

    def action(self):
        self.run = 0


print("== FrozenAttack ==")

# 1. 静默 1.5s，之后 3 次攻击间隔 300ms，事务有回执
f = FrozenAttack()
f.flying(1000)
tx = 0
for i in range(3):
    tx += 1
    f.attack(2500 + i * 300, tx)
check("silent 1.5s + 3 spaced attacks with tx", f.flags, 1)

# 2. 正常战斗，每 50ms 一个 flying
f = FrozenAttack()
tx = 0
for i in range(60):
    f.flying(1000 + i * 50)
    tx += 1
    f.attack(1010 + i * 50, tx)
check("normal combat every tick", f.flags, 0)

# 3. 静默但事务没有回执（真卡顿）
f = FrozenAttack()
f.flying(1000)
for i in range(3):
    f.attack(2500 + i * 300, 7)
check("silent, no transaction reply", f.flags, 0)

# 4. 队列爆发：3 个攻击 20ms 内到达
f = FrozenAttack()
f.flying(1000)
tx = 9
for i in range(3):
    tx += 1
    f.attack(2500 + i * 20, tx)
check("queued burst 20ms apart", f.flags, 0)

# 5. 静默只有 1.0s
f = FrozenAttack()
f.flying(1000)
for i in range(3):
    f.attack(2000 + i * 300, 10 + i)
check("silence 1.0s below threshold", f.flags, 0)

# 6. 只打了 2 次
f = FrozenAttack()
f.flying(1000)
for i in range(2):
    f.attack(2500 + i * 300, 10 + i)
check("two attacks only", f.flags, 0)

# 7. 创造模式 / 载具（exempt）
f = FrozenAttack()
f.flying(1000)
for i in range(5):
    f.attack(2500 + i * 300, 10 + i, exempt=True)
check("creative exempt", f.flags, 0)

# 8. 静默中途来一个 flying 包，窗口重开
f = FrozenAttack()
f.flying(1000)
f.attack(1600, 5)
f.flying(1800)
for i in range(3):
    f.attack(2000 + i * 100, 10 + i)
check("flying reopens window mid-silence", f.flags, 0)

# 9. 4 次攻击，第 4 次才凑够事务回执
f = FrozenAttack()
f.flying(1000)
f.attack(2500, 5)          # tx 未变，冻结开始
f.attack(2800, 6)          # tx 增长
f.attack(3100, 7)          # 第 3 次，flag
check("tx grows during freeze", f.flags, 1)

print("== FlyingToggleFlood ==")

# 1. SpeedBhop：每 2 tick C03(true) 然后 C03(false)
g = FlyingToggleFlood()
t = 1000
for _ in range(4):
    g.bare(t, True)
    g.bare(t + 50, False)
    t += 100
check("speedbhop true/false pairs", g.flags >= 1, True)

# 2. 正常站立：每 1000ms 一个裸 C03
g = FlyingToggleFlood()
for i in range(30):
    g.bare(1000 + i * 1000, True)
check("normal idle heartbeat 1s", g.flags, 0)

# 3. 连续裸包不翻转（高延迟模式）
g = FlyingToggleFlood()
t = 1000
for _ in range(3):
    for _ in range(3):
        g.bare(t, False)
        t += 50
    t += 500
check("bare run of three, no toggle", g.flags >= 1, True)

# 4. 裸包中间夹动作包
g = FlyingToggleFlood()
t = 1000
for _ in range(6):
    g.bare(t, True)
    g.action()
    g.bare(t + 50, False)
    g.action()
    t += 100
check("actions break the run", g.flags, 0)

# 5. 传送重置
g = FlyingToggleFlood()
t = 1000
for _ in range(6):
    g.bare(t, True, teleport=True)
    g.bare(t + 50, False)
    t += 100
check("teleport resets run", g.flags, 0)

# 6. 每 tick 带位置的移动包不算裸包
g = FlyingToggleFlood()
t = 1000
for _ in range(40):
    g.other_flying()
    t += 50
check("position packets are ignored", g.flags, 0)

print()
if FAIL:
    print(f"FAILED {len(FAIL)}: {FAIL}")
    raise SystemExit(1)
print("ALL PASS")
