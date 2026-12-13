"""Replicates TeleportConfirmStarve's state machine to validate the thresholds.

Mirrors src/main/java/ac/grim/grimac/checks/impl/badpackets/TeleportConfirmStarve.java
"""

MAX_PENDING_MS = 2000
MIN_MOVES = 20
MIN_DRIFT = 0.5
JOIN_GRACE_MS = 8000

TARGET = (0.0, 64.0, 0.0)


def dist(p):
    return ((p[0] - TARGET[0]) ** 2 + (p[1] - TARGET[1]) ** 2 + (p[2] - TARGET[2]) ** 2) ** 0.5


class Sim:
    def __init__(self, join_time=0):
        self.join_time = join_time
        self.pending_since = -1
        self.drifting = 0
        self.flags = []

    def reset(self):
        self.pending_since = -1
        self.drifting = 0

    def complete(self):
        self.reset()

    def packet(self, t, has_pos, pos=(0.0, 64.0, 0.0), vehicle=False, spectator=False):
        if vehicle or spectator:
            self.reset()
            return
        if t - self.join_time < JOIN_GRACE_MS:
            self.reset()
            return
        # pending branch (requiredSetBack != null && !complete)
        if self.pending_since == -1:
            self.pending_since = t
        if not has_pos:
            return
        drift = dist(pos)
        if drift >= MIN_DRIFT:
            self.drifting += 1
        pending_ms = t - self.pending_since
        if pending_ms >= MAX_PENDING_MS and self.drifting >= MIN_MOVES:
            self.flags.append((t, pending_ms, self.drifting, round(drift, 2)))
            self.pending_since = t
            self.drifting = 0


def frames(start, count, step=50, pos_fn=None, has_pos=True):
    out = []
    for i in range(count):
        t = start + i * step
        p = pos_fn(i) if pos_fn else (0.0, 64.0, 0.0)
        out.append((t, has_pos, p))
    return out


def scenario_vanilla_fast():
    s = Sim()
    for t, hp, p in frames(10000, 2, 50, lambda i: (0.0, 64.0, 0.0)):
        s.packet(t, hp, p)
    s.complete()
    for t, hp, p in frames(10200, 40, 50, lambda i: (0.0, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_high_latency_complete_late():
    s = Sim()
    for t, hp, p in frames(10000, 30, 50, lambda i: (0.1, 64.0, 0.0)):
        s.packet(t, hp, p)
    s.complete()  # resolves after 1.5s, before the 2s window
    for t, hp, p in frames(11500, 40, 50, lambda i: (0.1, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_desync_moving():
    s = Sim()
    # client keeps walking away from the frozen server position
    for t, hp, p in frames(10000, 80, 50, lambda i: (3.0 + i * 0.1, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_pending_but_stationary():
    s = Sim()
    for t, hp, p in frames(10000, 100, 50, lambda i: (0.0, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_vehicle():
    s = Sim()
    for t, hp, p in frames(10000, 80, 50, lambda i: (5.0, 64.0, 0.0)):
        s.packet(t, hp, p, vehicle=True)
    return s.flags


def scenario_spectator():
    s = Sim()
    for t, hp, p in frames(10000, 80, 50, lambda i: (5.0, 64.0, 0.0)):
        s.packet(t, hp, p, spectator=True)
    return s.flags


def scenario_join_grace():
    s = Sim(join_time=9000)
    for t, hp, p in frames(10000, 40, 50, lambda i: (5.0, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_periodic_confirm():
    s = Sim()
    # abuser withholds, then confirms every 1.9s to dodge a "total silence" check
    t = 10000
    for _ in range(6):
        for tt, hp, p in frames(t, 38, 50, lambda i: (4.0 + i * 0.1, 64.0, 0.0)):
            s.packet(tt, hp, p)
        s.complete()
        t += 1900
    return s.flags


def scenario_small_drift():
    s = Sim()
    for t, hp, p in frames(10000, 80, 50, lambda i: (0.3, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_too_few_moves():
    s = Sim()
    for t, hp, p in frames(10000, 10, 50, lambda i: (5.0, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


def scenario_post_delay_each_tick():
    # Loftily GrimDisabler: every inbound packet is replayed one tick later, so the
    # teleport is confirmed on the next tick and the handshake never stays pending.
    s = Sim()
    for i in range(100):
        t = 10000 + i * 50
        s.packet(t, True, (0.0, 64.0, 0.0))
        s.complete()
    return s.flags


def scenario_s08_frozen_by_scaffold():
    # Same disabler with Scaffold toggled: result becomes false and processPackets() is
    # never scheduled, so PlayerPosLook is withheld indefinitely while the client walks.
    s = Sim()
    for t, hp, p in frames(10000, 80, 50, lambda i: (2.0 + i * 0.05, 64.0, 0.0)):
        s.packet(t, hp, p)
    return s.flags


cases = [
    ("Vanilla resolves in 1 tick", scenario_vanilla_fast, False),
    ("High latency resolves at 1.5s", scenario_high_latency_complete_late, False),
    ("Desync: pending + local movement", scenario_desync_moving, True),
    ("Pending but stationary", scenario_pending_but_stationary, False),
    ("Vehicle", scenario_vehicle, False),
    ("Spectator", scenario_spectator, False),
    ("Join grace period", scenario_join_grace, False),
    ("Periodic confirm every 1.9s", scenario_periodic_confirm, False),
    ("Drift below threshold", scenario_small_drift, False),
    ("Too few drifting packets", scenario_too_few_moves, False),
    ("GrimDisabler post-delay (1 tick)", scenario_post_delay_each_tick, False),
    ("GrimDisabler S08 frozen by Scaffold", scenario_s08_frozen_by_scaffold, True),
]

ok = True
for name, fn, expected in cases:
    flags = fn()
    got = len(flags) > 0
    status = "PASS" if got == expected else "FAIL"
    if got != expected:
        ok = False
    print(f"[{status}] {name}: expected={'flag' if expected else 'clean'} got={len(flags)} flags {flags[:2]}")

print("ALL PASS" if ok else "SOME FAILED")
raise SystemExit(0 if ok else 1)
