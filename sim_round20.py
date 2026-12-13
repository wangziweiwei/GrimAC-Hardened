#!/usr/bin/env python3
"""Simulate PlaceItemMismatch and DamageFootUse (round 20).

PlaceItemMismatch: 1.8 use/place packets carry the ItemStack; four mismatches
against the packet-tracked held item inside ten seconds flag.

DamageFootUse: a click on the block directly under the feet, UP face, on ground,
within 1.5 s of a hurt status, with |pitch| >= 89 (now or in the following
rotation packet), three times per minute.
"""

# ---------------------------------------------------------------- PlaceItemMismatch

MIN_MISMATCHES = 4
MISMATCH_WINDOW = 10_000
FLAG_COOLDOWN = 2_000


def sim_mismatch(events):
    """events: ('held', item) on C09, ('place', item) on C08."""
    held = None
    mism = 0
    start = None
    flags = 0
    last_flag = -10**9
    now = 0
    for kind, item in events:
        now += 10
        if kind == "held":
            held = item
            continue
        if item is None or held is None or item == held:
            mism = 0
            start = None
            continue
        if start is None or now - start > MISMATCH_WINDOW:
            start = now
            mism = 0
        mism += 1
        if mism >= MIN_MISMATCHES and now - last_flag >= FLAG_COOLDOWN:
            flags += 1
            mism = 0
            start = now
            last_flag = now
    return flags


# ---------------------------------------------------------------- DamageFootUse

DAMAGE_WINDOW = 1_500
ROT_WINDOW = 300
MIN_PITCH = 89.0
MIN_HITS = 3
HIT_WINDOW = 60_000


class FootUse:
    def __init__(self):
        self.last_damage = -10**9
        self.armed = None
        self.hits = 0
        self.start = None
        self.flags = 0

    def damage(self, now):
        self.last_damage = now

    def place(self, now, pos, face, on_ground, pitch, feet=(0, 63, 0)):
        if now - self.last_damage > DAMAGE_WINDOW:
            return
        if not on_ground or face != "up" or pos != feet:
            return
        if abs(pitch) >= MIN_PITCH:
            self._hit(now)
        else:
            self.armed = now

    def rot(self, now, pitch):
        if self.armed is None or now - self.armed > ROT_WINDOW:
            self.armed = None
            return
        if abs(pitch) >= MIN_PITCH:
            self.armed = None
            self._hit(now)

    def _hit(self, now):
        if self.start is None or now - self.start > HIT_WINDOW:
            self.start = now
            self.hits = 0
        self.hits += 1
        if self.hits >= MIN_HITS:
            self.flags += 1
            self.hits = 0
            self.start = now


def main():
    ok = True

    def check(name, got, exp):
        nonlocal ok
        good = got == exp
        ok = ok and good
        print(f"[{'PASS' if good else 'FAIL'}] {name}: flags={got} (expected {exp})")

    # ---- PlaceItemMismatch
    check("vanilla: held block, place block",
          sim_mismatch([("held", "block")] + [("place", "block")] * 10), 0)
    check("vanilla: held sword, right-click air (empty use)",
          sim_mismatch([("held", "sword")] + [("place", None)] * 10), 0)
    check("legit slot swap: C09 then C08 with the new item",
          sim_mismatch([("held", "sword"), ("held", "block"), ("place", "block"),
                        ("held", "sword"), ("place", None)]), 0)
    check("Grim2365: block item every tick while sword held",
          sim_mismatch([("held", "sword")] + [("place", "block")] * 10), 1)
    check("three mismatches stay under the buffer",
          sim_mismatch([("held", "sword")] + [("place", "block")] * 3), 0)
    check("mismatches spread over the window reset",
          sim_mismatch([("held", "sword")] + sum(
              [[("place", "block")] * 2 + [("place", "sword")] * 1 for _ in range(5)], [])), 0)

    # ---- DamageFootUse
    # VG2371: damage -> foot click (rotation follows) x3
    c = FootUse()
    for i in range(3):
        t = 1000 + i * 3000
        c.damage(t)
        c.place(t + 50, (0, 63, 0), "up", True, 40.0)
        c.rot(t + 100, 90.0)
    check("Truppware VG2371: 3x damage -> foot click -> pitch 90", c.flags, 1)

    # One occurrence only
    c = FootUse()
    c.damage(1000)
    c.place(1050, (0, 63, 0), "up", True, 40.0)
    c.rot(1100, 90.0)
    check("single damage -> foot click", c.flags, 0)

    # Vanilla tower: clicks the block below, but while jumping and at varying pitch
    c = FootUse()
    for i in range(4):
        t = 1000 + i * 500
        c.damage(t)  # even if hit, the click is not the same block / not on ground
        c.place(t + 50, (0, 63, 0), "up", False, 90.0)
    check("tower while airborne", c.flags, 0)

    # Looking down but clicking a side face
    c = FootUse()
    for i in range(4):
        t = 1000 + i * 800
        c.damage(t)
        c.place(t + 50, (0, 64, 0), "north", True, 90.0)
    check("side-face placement at pitch 90", c.flags, 0)

    # Foot click long after damage
    c = FootUse()
    for i in range(4):
        t = 1000 + i * 3000
        c.damage(t)
        c.place(t + 2000, (0, 63, 0), "up", True, 90.0)
    check("foot click 2s after damage", c.flags, 0)

    # Pitch 60 (not looking straight down)
    c = FootUse()
    for i in range(4):
        t = 1000 + i * 3000
        c.damage(t)
        c.place(t + 50, (0, 63, 0), "up", True, 60.0)
        c.rot(t + 100, 75.0)
    check("pitch 60-75 only", c.flags, 0)

    # Hits spaced beyond the one-minute window reset
    c = FootUse()
    for i in range(5):
        t = 1000 + i * 40_000
        c.damage(t)
        c.place(t + 50, (0, 63, 0), "up", True, 40.0)
        c.rot(t + 100, 90.0)
    check("one hit per 40s", c.flags, 0)

    print("\nALL PASS" if ok else "\nSOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
