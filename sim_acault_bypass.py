#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
acault / BMWClient 针对性检测的纯逻辑仿真。

复刻 ItemUseAbortCycle 与 SprintWhileUsing 两个检测的判定流程，
用包序列验证：作弊序列必定触发、合法序列必定不触发。
"""

# ---------------- ItemUseAbortCycle ----------------
ABORT_WINDOW = 250
RESTART_WINDOW = 900
MIN_CYCLES = 4
RESET_MS = 10000


class AbortCycle:
    def __init__(self):
        self.last_use = 0
        self.last_abort = 0
        self.cycles = 0
        self.cycle_start = 0
        self.flags = 0
        self.events = []

    def use(self, now):
        if self.cycle_start and now - self.cycle_start > RESET_MS:
            self.cycles = 0
            self.cycle_start = 0
        if self.last_abort and now - self.last_abort <= RESTART_WINDOW:
            if self.cycle_start == 0 or now - self.cycle_start > RESET_MS:
                self.cycle_start = now
                self.cycles = 0
            self.cycles += 1
            self.events.append(("cycle", self.cycles, now))
            if self.cycles >= MIN_CYCLES:
                self.cycles = 0
                self.cycle_start = now
                self.flags += 1
                self.events.append(("FLAG", self.flags, now))
        self.last_use = now

    def abort(self, now, swap=False, sprinting=False):
        if self.last_use == 0:
            return
        since = now - self.last_use
        self.last_use = 0
        if since > ABORT_WINDOW:
            return
        if swap and sprinting:
            if self.cycle_start == 0 or now - self.cycle_start > RESET_MS:
                self.cycle_start = now
                self.cycles = 0
            self.cycles += 1
            self.events.append(("swap-cycle", self.cycles, now))
            if self.cycles >= MIN_CYCLES:
                self.cycles = 0
                self.cycle_start = now
                self.flags += 1
                self.events.append(("FLAG", self.flags, now))
                return
        self.last_abort = now


# ---------------- SprintWhileUsing ----------------
MIN_SPEED = 0.15
MIN_TICKS = 3
DAMAGE_GRACE = 1200


class SprintUse:
    def __init__(self):
        self.ticks = 0
        self.flags = 0

    def tick(self, now, slowed, sprinting, speed, last_damage, gliding=False, creative=False):
        if (not slowed or not sprinting or gliding or creative
                or now - last_damage <= DAMAGE_GRACE):
            self.ticks = 0
            return
        if speed <= MIN_SPEED:
            self.ticks = 0
            return
        self.ticks += 1
        if self.ticks >= MIN_TICKS:
            self.ticks = 0
            self.flags += 1


def run():
    ok = 0
    total = 0

    def check(name, cond, extra=""):
        nonlocal ok, total
        total += 1
        if cond:
            ok += 1
            print(f"  [PASS] {name} {extra}")
        else:
            print(f"  [FAIL] {name} {extra}")

    print("== ItemUseAbortCycle ==")

    # 1. NoC0F：use -> 1tick 后 swap(疾跑) -> use，重复 4 次
    c = AbortCycle()
    t = 1000
    for _ in range(4):
        c.use(t)
        t += 50
        c.abort(t, swap=True, sprinting=True)
        t += 50
    check("NoC0F 切手循环触发", c.flags >= 1, f"flags={c.flags}")

    # 2. Drop：use -> 3tick 后 release -> 5tick 后 use，循环 4 次
    c = AbortCycle()
    t = 1000
    for _ in range(5):
        c.use(t)
        t += 150
        c.abort(t)
        t += 250
    check("Drop 释放循环触发", c.flags >= 1, f"flags={c.flags}")

    # 3. 合法：吃金苹果 32 tick 后自然结束，再吃下一个（间隔 2s）
    c = AbortCycle()
    t = 1000
    for _ in range(3):
        c.use(t)
        t += 1600
        c.abort(t)          # 自然结束，since=1600 > 250ms，不计数
        t += 400
    check("合法连续进食不误报", c.flags == 0, f"flags={c.flags}")

    # 4. 合法：单次切手（副手图腾）
    c = AbortCycle()
    c.use(1000)
    c.abort(1100, swap=True, sprinting=True)
    c.use(3000)
    check("单次切手不误报", c.flags == 0, f"flags={c.flags}")

    # 5. 合法：吃东西时松开（一次 abort），不重启
    c = AbortCycle()
    c.use(1000)
    c.abort(1200)
    check("单次中断不误报", c.flags == 0, f"flags={c.flags}")

    # 6. 重置窗口：循环 3 次后停 11 秒，计数清零
    c = AbortCycle()
    t = 1000
    for _ in range(3):
        c.use(t)
        t += 100
        c.abort(t)
        t += 300
    t += 11000
    c.use(t)
    t += 100
    c.abort(t)
    check("超时重置", c.flags == 0 and c.cycles <= 1, f"flags={c.flags} cycles={c.cycles}")

    print("== SprintWhileUsing ==")

    # 7. GrimSpeed：假拉弓 + 疾跑 0.28 持续 3 tick
    s = SprintUse()
    for i in range(3):
        s.tick(10000 + i * 50, True, True, 0.28, 0)
    check("假使用物品全速疾跑触发", s.flags == 1, f"flags={s.flags}")

    # 8. 合法：真吃东西，速度 0.05
    s = SprintUse()
    for i in range(40):
        s.tick(10000 + i * 50, True, True, 0.05, 0)
    check("正常减速进食不误报", s.flags == 0, f"flags={s.flags}")

    # 9. 受伤击退期间 0.28 不检查
    s = SprintUse()
    for i in range(10):
        s.tick(10000 + i * 50, True, True, 0.28, 9500)
    check("受伤宽限期不误报", s.flags == 0, f"flags={s.flags}")

    # 10. 创造模式跳过
    s = SprintUse()
    for i in range(10):
        s.tick(10000 + i * 50, True, True, 0.28, 0, creative=True)
    check("创造模式跳过", s.flags == 0, f"flags={s.flags}")

    # 11. 未在使用物品（正常疾跑）
    s = SprintUse()
    for i in range(10):
        s.tick(10000 + i * 50, False, True, 0.28, 0)
    check("正常疾跑不误报", s.flags == 0, f"flags={s.flags}")

    # 12. 边界：速度恰好 0.15 不触发（<=）
    s = SprintUse()
    for i in range(10):
        s.tick(10000 + i * 50, True, True, 0.15, 0)
    check("边界速度不触发", s.flags == 0, f"flags={s.flags}")

    print(f"\n结果：{ok}/{total} 通过")
    return 0 if ok == total else 1


if __name__ == "__main__":
    raise SystemExit(run())
