#!/usr/bin/env python3
"""Simulate AttackInvalidEntity (round 21).

Tier 1 - negative entity id: impossible on the wire, one packet flags.
Tier 2 - positive id the server never spawned: three hits in ten seconds,
         ignoring ids that were destroyed less than two seconds ago.
"""

MIN_UNKNOWN_HITS = 3
WINDOW_MS = 10_000
DESTROY_GRACE_MS = 2000
JOIN_GRACE_MS = 5000
FLAG_COOLDOWN_MS = 1000


class World:
    """Tracked entity ids plus destroy timestamps, mirroring Grim's entity map."""

    def __init__(self):
        self.alive = set()
        self.destroyed_at = {}

    def spawn(self, eid):
        self.alive.add(eid)
        self.destroyed_at.pop(eid, None)

    def destroy(self, eid, now):
        self.alive.discard(eid)
        self.destroyed_at[eid] = now

    def exists(self, eid):
        return eid in self.alive


class Attack:
    def __init__(self):
        self.unknown_hits = 0
        self.window_start = 0
        self.last_flag = -10**9
        self.google = 0  # number of flags

    def on_attack(self, eid, now, world, join_at=0):
        if now - join_at < JOIN_GRACE_MS:
            self.unknown_hits = 0
            return
        if eid < 0:
            if now - self.last_flag >= FLAG_COOLDOWN_MS:
                self.google += 1
                self.last_flag = now
            return
        if world.exists(eid):
            self.unknown_hits = 0
            return
        removed = world.destroyed_at.get(eid)
        if removed is not None:
            if now - removed <= DESTROY_GRACE_MS:
                return
            world.destroyed_at.pop(eid, None)
        if now - self.window_start >= WINDOW_MS:
            self.window_start = now
            self.unknown_hits = 0
        self.unknown_hits += 1
        if self.unknown_hits >= MIN_UNKNOWN_HITS and now - self.last_flag >= FLAG_COOLDOWN_MS:
            self.google += 1
            self.unknown_hits = 0
            self.window_start = now
            self.last_flag = now


def check(name, got, want):
    status = "OK " if got == want else "FAIL"
    print(f"  [{status}] {name}: flags={got} expect={want}")
    return got == want


def main():
    ok = True
    print("Tier 1: negative id (Southside attackNull)")

    a = Attack()
    a.on_attack(-123123, 10_000, World())
    ok &= check("single -123123", a.google, 1)

    a = Attack()
    for t in range(10):
        a.on_attack(-1, 10_000 + t * 50, World())
    ok &= check("ten -1 attacks in 500ms", a.google, 1)

    print("\nTier 2: unknown positive id")

    w = World()
    w.spawn(42)
    a = Attack()
    for i in range(5):
        a.on_attack(42, 10_000 + i * 100, w)
    ok &= check("five attacks on tracked entity", a.google, 0)

    a = Attack()
    for i in range(2):
        a.on_attack(777, 10_000 + i * 100, w)
    ok &= check("two hits on unknown id", a.google, 0)

    a = Attack()
    for i in range(3):
        a.on_attack(777, 10_000 + i * 100, w)
    ok &= check("three hits on unknown id", a.google, 1)

    a = Attack()
    for i in range(9):
        a.on_attack(777, 10_000 + i * 100, w)
    ok &= check("nine hits, 1s cooldown", a.google, 1)

    # Hits spread over 30 s: window resets, never reaches three.
    a = Attack()
    for i in range(5):
        a.on_attack(777, 10_000 + i * 7000, w)
    ok &= check("spread over 35s", a.google, 0)

    print("\nGrace periods")

    # Entity dies, client's queued clicks land 300 ms later: legitimate race.
    w = World()
    w.spawn(99)
    a = Attack()
    w.destroy(99, 10_000)
    for i in range(4):
        a.on_attack(99, 10_000 + 100 + i * 100, w)
    ok &= check("click in flight after destroy", a.google, 0)

    # Entity died long ago; attacking it is impossible now.
    w = World()
    w.spawn(99)
    a = Attack()
    w.destroy(99, 10_000)
    for i in range(3):
        a.on_attack(99, 15_000 + i * 100, w)
    ok &= check("attack 5s after destroy", a.google, 1)

    # Join grace: entity tracking is not warm yet.
    a = Attack()
    for i in range(5):
        a.on_attack(777, 2000 + i * 100, World())
    ok &= check("hits inside join grace", a.google, 0)

    a = Attack()
    for i in range(3):
        a.on_attack(777, 9000 + i * 100, World())
    ok &= check("hits after join grace", a.google, 1)

    print("\nALL PASS" if ok else "\nSOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
