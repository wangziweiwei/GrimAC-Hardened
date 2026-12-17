#!/usr/bin/env python3
"""State-machine simulation for the sixth-round PojavBounceNew analysis.

BlockHitAttackCycle  <- gp.pro.ModuleBlockHit / KillAuraAutoBlock BlockHit mode
FakeCritPacket       <- gp.pro.ModuleArmorBreak MultiHit / LB Criticals packet modes
AttackPacketUtil     <- 26.x dedicated ATTACK packet coverage across hardened checks

Mirrors the Java logic field-by-field.
"""

import pathlib
import re

FAIL = []


def check(name, got, want):
    ok = got == want
    print(("  PASS  " if ok else "  FAIL  ") + f"{name}: got={got} want={want}")
    if not ok:
        FAIL.append(name)


class BlockHitAttackCycle:
    def __init__(self):
        self.release_before = 120
        self.reuse_after = 500
        self.min_cycles = 4
        self.reset_ms = 10000
        self.cooldown = 2000
        self.grace = 5000
        self.using = False
        self.last_use = 0
        self.released_at = 0
        self.armed_at = 0
        self.cycles = 0
        self.cycle_start = 0
        self.last_flag = 0
        self.now = 0
        self.flags = 0

    def _stale(self):
        if self.cycles > 0 and self.now - self.cycle_start > self.reset_ms:
            self.cycles = 0
            self.cycle_start = 0
        if self.released_at and self.now - self.released_at > self.release_before:
            self.released_at = 0
        if self.armed_at and self.now - self.armed_at > self.reuse_after:
            self.armed_at = 0

    def use(self, now):
        self.now = now
        self._stale()
        if self.armed_at and now - self.armed_at <= self.reuse_after:
            if self.cycle_start == 0 or now - self.cycle_start > self.reset_ms:
                self.cycle_start = now
                self.cycles = 0
            self.cycles += 1
            self.armed_at = 0
            if self.cycles >= self.min_cycles and now - self.last_flag >= self.cooldown:
                self.cycles = 0
                self.cycle_start = now
                self.last_flag = now
                self.flags += 1
                self.using = True
                self.last_use = now
                return True
        self.using = True
        self.last_use = now
        return False

    def release(self, now):
        self.now = now
        self._stale()
        if self.using and now - self.last_use >= 0:
            self.released_at = now
        self.using = False
        self.last_use = 0

    def attack(self, now, version=(1, 21), gamemode="survival", joined=0):
        self.now = now
        self._stale()
        if gamemode in ("spectator", "creative"):
            return False
        if version < (1, 9):
            return False
        if now - joined < self.grace:
            return False
        if self.released_at and now - self.released_at <= self.release_before:
            self.armed_at = now
            self.released_at = 0
        return False


def test_blockhit():
    print("\n=== BlockHitAttackCycle ===")

    # 1. Shield held for a long time, then release -> attack -> re-use, repeated.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(4):
        c.use(t)
        t += 2000  # long hold (old ItemUseAbortCycle misses this)
        c.release(t)
        t += 30
        c.attack(t)
        t += 80
        c.use(t)
        t += 500
    check("long-hold blockhit x4 flags", c.flags >= 1, True)

    # 2. Predict mode: immediate re-block after attack (0ms release gap).
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(4):
        c.use(t)
        t += 200
        c.release(t)
        c.attack(t)
        t += 50
        c.use(t)
        t += 250
    check("0ms release->attack flags", c.flags >= 1, True)

    # 3. Legit shield player: hold, lower shield without attacking.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(6):
        c.use(t)
        t += 1000
        c.release(t)
        t += 800
    check("shield lower without attack no flag", c.flags, 0)

    # 4. Legit player holds shield and attacks without releasing.
    c = BlockHitAttackCycle()
    c.use(10000)
    for i in range(10):
        c.attack(10100 + i * 100)
    check("attack while holding shield no flag", c.flags, 0)

    # 5. 1.8 sword block hitting must not flag.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(6):
        c.use(t)
        t += 150
        c.release(t)
        t += 30
        c.attack(t, version=(1, 8))
        t += 60
        c.use(t)
        t += 200
    check("1.8 blockhit excluded", c.flags, 0)

    # 6. Attack too late after release.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(6):
        c.use(t)
        t += 1000
        c.release(t)
        t += 200  # > 120ms
        c.attack(t)
        t += 100
        c.use(t)
        t += 300
    check("late attack after release no flag", c.flags, 0)

    # 7. Release -> attack but never re-uses the item.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(6):
        c.use(t)
        t += 500
        c.release(t)
        t += 30
        c.attack(t)
        t += 700  # never re-uses
    check("no re-use no flag", c.flags, 0)

    # 8. Cycles spread wider than reset window.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(4):
        c.use(t)
        t += 500
        c.release(t)
        t += 30
        c.attack(t)
        t += 40
        c.use(t)
        t += 5000
    check("cycles spread over 20s no flag", c.flags, 0)

    # 9. Creative mode excluded.
    c = BlockHitAttackCycle()
    t = 10000
    for _ in range(6):
        c.use(t)
        t += 100
        c.release(t)
        t += 20
        c.attack(t, gamemode="creative")
        t += 40
        c.use(t)
        t += 100
    check("creative excluded", c.flags, 0)


class FakeCritPacket:
    def __init__(self):
        self.min_offset = 0.02
        self.max_offset = 0.6
        self.restore_tol = 0.02
        self.h_tol = 0.02
        self.max_window = 35
        self.max_baseline_age = 250
        self.min_hits = 2
        self.reset_ms = 5000
        self.cooldown = 1500
        self.grace = 5000
        self.has_last = False
        self.has_prev = False
        self.prev = (0, 0, 0, 0)
        self.last = (0, 0, 0, 0)
        self.last_attack = -1
        self.hits = 0
        self.hits_start = 0
        self.last_flag = 0
        self.flags = 0

    def attack(self, now):
        self.last_attack = now

    def pos(self, now, x, y, z, join=0, teleport=False, gm="survival"):
        if now - join < self.grace or gm == "spectator" or gm == "creative" or teleport:
            self.has_last = False
            self.has_prev = False
            self.hits = 0
            return False
        if self.has_last and self.has_prev:
            lx, ly, lz, lt = self.last
            px, py, pz, pt = self.prev
            if (now - pt <= self.max_baseline_age and now - lt <= self.max_window
                    and lt <= self.last_attack <= now):
                exc = ly - py
                hstill = (abs(x - px) <= self.h_tol and abs(z - pz) <= self.h_tol
                          and abs(lx - px) <= self.h_tol and abs(lz - pz) <= self.h_tol)
                restored = abs(y - py) <= self.restore_tol
                in_range = self.min_offset <= abs(exc) <= self.max_offset
                if hstill and restored and in_range:
                    if self.hits_start == 0 or now - self.hits_start > self.reset_ms:
                        self.hits_start = now
                        self.hits = 0
                    self.hits += 1
                    if self.hits >= self.min_hits and now - self.last_flag >= self.cooldown:
                        self.hits = 0
                        self.hits_start = now
                        self.last_flag = now
                        self.flags += 1
                        flagged = True
                        self.prev = (lx, ly, lz, lt)
                        self.has_prev = True
                        self.last = (x, y, z, now)
                        self.has_last = True
                        return flagged
        self.prev = self.last
        self.has_prev = self.has_last
        self.last = (x, y, z, now)
        self.has_last = True
        return False


def test_fakecrit():
    print("\n=== FakeCritPacket ===")

    # 1. ArmorBreak MultiHit: every tick Pos(y-0.1) -> Attack -> PosRot(y).
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for tick in range(4):
        y = 64.0
        c.pos(t, 0.0, y - 0.1, 0.0)
        c.attack(t + 0.5)
        if c.pos(t + 1, 0.0, y, 0.0):
            flags += 1
        t += 50
    check("ArmorBreak MultiHit flags", flags >= 1, True)

    # 2. LB Criticals NCP (up 0.11 then restore).
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for tick in range(3):
        c.pos(t, 0.0, 64.0 + 0.11, 0.0)
        c.attack(t + 0.5)
        if c.pos(t + 1, 0.0, 64.0, 0.0):
            flags += 1
        t += 50
    check("upward packet crits flags", flags >= 1, True)

    # 3. Criticals GRIM -1e-6 is below min-offset (handled by MicroYOffset).
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for tick in range(5):
        c.pos(t, 0.0, 64.0 - 1e-6, 0.0)
        c.attack(t + 0.5)
        if c.pos(t + 1, 0.0, 64.0, 0.0):
            flags += 1
        t += 50
    check("1e-6 crit not flagged here", flags, 0)

    # 4. Normal jump trajectory with attacks, no restore.
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for y in (64.0, 64.42, 64.75, 64.99):
        if c.pos(t, 0.0, y, 0.0):
            flags += 1
        c.attack(t + 0.5)
        t += 50
    check("normal jump no flag", flags, 0)

    # 5. Normal walking attacks (x moves).
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for i in range(5):
        if c.pos(t, i * 0.2, 64.0, 0.0):
            flags += 1
        c.attack(t + 0.5)
        t += 50
    check("walking attacks no flag", flags, 0)

    # 6. Different ticks (60ms apart) beyond window.
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for tick in range(4):
        if c.pos(t, 0.0, 63.9, 0.0):
            flags += 1
        c.attack(t + 1)
        if c.pos(t + 60, 0.0, 64.0, 0.0):
            flags += 1
        t += 120
    check("60ms apart no flag", flags, 0)

    # 7. Teleport resets history.
    c = FakeCritPacket()
    t = 10000
    c.pos(t, 0.0, 64.0, 0.0)
    t += 50
    c.pos(t, 0.0, 63.9, 0.0)
    c.attack(t + 0.5)
    t += 1
    c.pos(t, 0.0, 64.0, 0.0, teleport=True)
    check("teleport resets no flag", c.flags, 0)

    # 8. Falling continuously, no return.
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for y in (64.0, 63.8, 63.3, 62.6):
        if c.pos(t, 0.0, y, 0.0):
            flags += 1
        c.attack(t + 0.5)
        t += 50
    check("continuous fall no flag", flags, 0)

    # 9. Attack after restore packet (not between).
    c = FakeCritPacket()
    t = 10000
    flags = 0
    for tick in range(4):
        if c.pos(t, 0.0, 63.9, 0.0):
            flags += 1
        if c.pos(t + 1, 0.0, 64.0, 0.0):
            flags += 1
        c.attack(t + 2)
        t += 50
    check("attack after restore no flag", flags, 0)


def test_attack_packet_coverage():
    print("\n=== 26.x ATTACK packet coverage ===")
    root = pathlib.Path(__file__).parent / "common/src/main/java/ac/grim/grimac/checks/impl"

    # Every hardened check that examines InteractAction.ATTACK must either use
    # AttackPacketUtil or explicitly handle PacketType.Play.Client.ATTACK.
    missing = []
    for p in sorted(root.rglob("*.java")):
        txt = p.read_text(encoding="utf-8", errors="ignore")
        if "InteractAction.ATTACK" not in txt:
            continue
        if "AttackPacketUtil" in txt or "Play.Client.ATTACK" in txt:
            continue
        if p.name in ("AttackHitVec.java", "PacketOrderD.java", "PacketOrderM.java"):
            continue  # legacy-only / attack action only used as a skip filter
        missing.append(p.name)
    check("all attack checks cover 26.x ATTACK", missing, [])

    # Sanity: helper recognises both wire formats.
    def is_attack(pkt_type, action=None):
        if pkt_type == "ATTACK":
            return True
        if pkt_type == "INTERACT_ENTITY":
            return action == "ATTACK"
        return False

    check("ATTACK packet recognised", is_attack("ATTACK"), True)
    check("legacy INTERACT ATTACK recognised", is_attack("INTERACT_ENTITY", "ATTACK"), True)
    check("INTERACT_AT not treated as attack", is_attack("INTERACT_ENTITY", "INTERACT_AT"), False)


if __name__ == "__main__":
    test_blockhit()
    test_fakecrit()
    test_attack_packet_coverage()
    print("\n" + ("ALL PASS" if not FAIL else f"FAILED: {FAIL}"))
    raise SystemExit(1 if FAIL else 0)
