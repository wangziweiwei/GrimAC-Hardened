#!/usr/bin/env python3
"""Simulate AttackFlood: count ATTACK packets inside one client tick.

Mirrors AttackFlood.onPacketReceive: a tick packet resets the counter, an ATTACK
on a non-spectator player increments it, and exceeding max-per-tick raises one
alert per cooldown window.
"""

MAX_PER_TICK = 2
COOLDOWN_MS = 400


def detect(frame):
    """frame: list of ticks, each a list of events ('tick' | 'attack:<id>' | 'use')."""
    attacks = 0
    last_entity = -1
    last_flag = -10_000
    flags = []
    now = 0

    for tick in frame:
        now += 50
        for ev in tick:
            if ev == "tick":
                attacks = 0
            elif ev.startswith("attack:"):
                last_entity = int(ev.split(":")[1])
                attacks += 1
                if attacks > MAX_PER_TICK and now - last_flag >= COOLDOWN_MS:
                    flags.append((now, attacks, last_entity))
                    last_flag = now
    return flags


def tick(*events):
    return ["tick", *events]


def main():
    tests = []

    # 1.8 vanilla: at most one attack per tick.
    tests.append(("Vanilla 1 attack/tick x10", [tick("attack:7") for _ in range(10)], 0))
    # Two attacks in one tick can happen when client/server ticks are offset.
    tests.append(("Boundary 2 attacks in one tick", [tick("attack:7", "attack:7")], 0))
    # FluxRecode AntiVelocity: 8 attacks + 8 swings on the same target in one tick.
    burst = ["attack:7"] * 8
    anims = ["use"] * 8
    tests.append(("Flux AntiVelocity 8x burst", [tick(*burst, *anims)], 1))
    # Southside SuperKnockBack style: 6 attacks in a tick, repeated next tick.
    tests.append(("Southside 6x burst, 2 ticks", [tick(*["attack:12"] * 6), tick(*["attack:12"] * 6)], 1))
    # Normal aura: one attack per tick, switching targets.
    tests.append(("Aura 1/tick switching targets", [tick("attack:1"), tick("attack:2"), tick("attack:3")], 0))
    # Block breaking / item use never counted.
    tests.append(("Mining + eating", [tick("use", "use", "use"), tick("use", "use")], 0))
    # Burst split across a tick boundary is two ticks, each under the limit.
    tests.append(("2+2 across tick boundary", [tick(*["attack:5"] * 2), tick(*["attack:5"] * 2)], 0))
    # 9 attacks in one tick: only one alert due to cooldown, not nine.
    tests.append(("9x burst, cooldown", [tick(*["attack:9"] * 9)], 1))

    ok = True
    for name, frame, expected in tests:
        flags = detect(frame)
        status = "PASS" if len(flags) == expected else "FAIL"
        if len(flags) != expected:
            ok = False
        detail = f"flags={len(flags)}" + (f" first={flags[0]}" if flags else "")
        print(f"[{status}] {name}: {detail} (expected {expected})")

    print("\nALL PASS" if ok else "\nSOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
