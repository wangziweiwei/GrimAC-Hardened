#!/usr/bin/env python3
"""State-machine simulation for the packet-criticals checks added after auditing the
Bilibili client set (NightX b131, Vapa PVP, Melon/LabyMod/Ares/BlazingPack bundles).

Both classes mirror the Java implementation one-to-one.
"""


class GroundRiseCriticals:
    def __init__(self, min_rise=0.003, max_rise=0.12, max_horizontal=0.003,
                 required_micro=3, window_ms=400, cooldown_ms=2000, grace_ms=5000,
                 join_time=0):
        self.min_rise, self.max_rise, self.max_horiz = min_rise, max_rise, max_horizontal
        self.required_micro, self.window_ms = required_micro, window_ms
        self.cooldown_ms, self.grace_ms, self.join_time = cooldown_ms, grace_ms, join_time
        self.prev = None
        self.micro = self.rises = 0
        self.window_start = 0
        self.last_flag = -10**9
        self.flags = []

    def reset(self):
        self.prev = None
        self.micro = self.rises = 0
        self.window_start = 0

    def packet(self, now, x, y, z, on_ground, teleport=False):
        if now - self.join_time < self.grace_ms or teleport:
            self.reset()
            return
        if self.prev is None:
            self.prev = (x, y, z)
            return
        px, py, pz = self.prev
        dx, dy, dz = x - px, y - py, z - pz
        horizontal = (dx * dx + dz * dz) ** 0.5
        if horizontal > self.max_horiz or abs(dy) > self.max_rise:
            self.reset()
            self.prev = (x, y, z)
            return
        if dy != 0.0:
            if self.window_start == 0 or now - self.window_start > self.window_ms:
                self.window_start = now
                self.micro = self.rises = 0
            self.micro += 1
            if on_ground and dy > self.min_rise:
                self.rises += 1
            if (self.micro >= self.required_micro and self.rises >= 1
                    and now - self.last_flag > self.cooldown_ms):
                self.flags.append((now, self.micro, self.rises, round(dy, 4)))
                self.last_flag = now
                self.reset()
                return
        self.prev = (x, y, z)


class CriticalsAttackSync:
    def __init__(self, min_rise=0.003, max_rise=0.12, max_horizontal=0.003,
                 attack_window=500, cooldown=2000, grace=5000, join_time=0):
        self.min_rise, self.max_rise, self.max_horiz = min_rise, max_rise, max_horizontal
        self.attack_window, self.cooldown = attack_window, cooldown
        self.grace, self.join_time = grace, join_time
        self.prev = None
        self.last_rise = -10**9
        self.last_flag = -10**9
        self.flags = []

    def packet(self, now, x, y, z, on_ground, teleport=False):
        if now - self.join_time < self.grace or teleport:
            self.prev = None
            return
        if self.prev is None:
            self.prev = (x, y, z)
            return
        px, py, pz = self.prev
        dy = y - py
        horizontal = ((x - px) ** 2 + (z - pz) ** 2) ** 0.5
        if on_ground and dy > self.min_rise and dy <= self.max_rise and horizontal <= self.max_horiz:
            self.last_rise = now
        self.prev = (x, y, z)

    def attack(self, now):
        if now - self.last_rise > self.attack_window or now - self.last_flag <= self.cooldown:
            return
        self.flags.append((now, now - self.last_rise))
        self.last_flag = now
        self.last_rise = -10**9


def run():
    results = []

    def check(name, cond):
        results.append((name, cond))

    # ---------------- GroundRiseCriticals ----------------
    c = GroundRiseCriticals()
    t = 6000
    c.packet(t, 0.0, 64.0, 0.0, True)
    c.packet(t + 1, 0.0, 64.0625, 0.0, True)
    c.packet(t + 2, 0.0, 64.0640, 0.0, False)
    c.packet(t + 3, 0.0, 64.0780, 0.0, False)
    c.packet(t + 4, 0.0, 64.0795, 0.0, False)
    check("criticals packet burst flags", len(c.flags) == 1)

    c = GroundRiseCriticals()
    ys = [64.0, 64.42, 64.75, 64.98, 65.11, 65.13]
    for i, (yy, gg) in enumerate(zip(ys, [True, False, False, False, False, False])):
        c.packet(6000 + i, 0.0, yy, 0.0, gg)
    check("vanilla jump no flag", len(c.flags) == 0)

    c = GroundRiseCriticals()
    for i in range(5):
        c.packet(6000 + i, 0.0, 64.0, 0.0, True)
    check("standing still no flag", len(c.flags) == 0)

    c = GroundRiseCriticals()
    for i in range(10):
        c.packet(6000 + i, i * 0.2, 64.0, 0.0, True)
    check("walking no flag", len(c.flags) == 0)

    c = GroundRiseCriticals()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.5, 0.0, True)
    c.packet(6002, 0.0, 64.5, 0.0, True)
    check("slab step no flag", len(c.flags) == 0)

    c = GroundRiseCriticals()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.0625, 0.0, True, teleport=True)
    c.packet(6002, 0.0, 64.0640, 0.0, False, teleport=True)
    c.packet(6003, 0.0, 64.0780, 0.0, False, teleport=True)
    check("teleport excluded", len(c.flags) == 0)

    c = GroundRiseCriticals(join_time=0)
    c.packet(1000, 0.0, 64.0625, 0.0, True)
    c.packet(1001, 0.0, 64.0640, 0.0, False)
    c.packet(1002, 0.0, 64.0780, 0.0, False)
    check("join grace suppresses", len(c.flags) == 0)

    c = GroundRiseCriticals()
    for i in range(4):
        c.packet(6000 + i * 500, 0.0, 64.0 + i * 0.03, 0.0, False)
    check("slow micro jumps no flag", len(c.flags) == 0)

    c = GroundRiseCriticals()
    for i in range(5):
        c.packet(6000 + i, 0.0, 64.0 + i * 0.02, 0.0, False)
    check("airborne micro stack no flag", len(c.flags) == 0)

    c = GroundRiseCriticals()
    t0 = 6000
    for burst in range(2):
        base = t0 + burst * 300
        c.packet(base, 0.0, 64.0, 0.0, True)
        c.packet(base + 1, 0.0, 64.0625, 0.0, True)
        c.packet(base + 2, 0.0, 64.0640, 0.0, False)
        c.packet(base + 3, 0.0, 64.0780, 0.0, False)
    check("cooldown throttles second burst", len(c.flags) == 1)

    # ---------------- CriticalsAttackSync ----------------
    c = CriticalsAttackSync()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.0625, 0.0, True)
    c.attack(6250)
    check("single rise + attack flags", len(c.flags) == 1)

    c = CriticalsAttackSync()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.0625, 0.0, True)
    c.attack(7000)
    check("attack outside window no flag", len(c.flags) == 0)

    c = CriticalsAttackSync()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.42, 0.0, False)
    c.attack(6200)
    check("real jump + attack no flag", len(c.flags) == 0)

    c = CriticalsAttackSync()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.3, 64.0625, 0.0, True)
    c.attack(6200)
    check("rise with movement no flag", len(c.flags) == 0)

    c = CriticalsAttackSync()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.0625, 0.0, True, teleport=True)
    c.attack(6200)
    check("teleport rise no flag", len(c.flags) == 0)

    c = CriticalsAttackSync()
    c.packet(6000, 0.0, 64.0, 0.0, True)
    c.packet(6001, 0.0, 64.0625, 0.0, True)
    c.attack(6200)
    c.attack(6300)
    check("second attack throttled", len(c.flags) == 1)

    c = CriticalsAttackSync(join_time=0)
    c.packet(1000, 0.0, 64.0, 0.0, True)
    c.packet(1001, 0.0, 64.0625, 0.0, True)
    c.attack(1200)
    check("join grace suppresses attack sync", len(c.flags) == 0)

    passed = sum(1 for _, ok in results if ok)
    for name, ok in results:
        print(("PASS " if ok else "FAIL ") + name)
    print(f"\n{passed}/{len(results)} passed")
    return passed == len(results)


if __name__ == "__main__":
    raise SystemExit(0 if run() else 1)
