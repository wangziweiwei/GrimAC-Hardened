#!/usr/bin/env python3
"""Simulate AttackIntervalLock decision logic against Vape and human click patterns."""

REQUIRED_RUN = 6
MIN_CPS, MAX_CPS = 4, 20
TOL = 1


def clean_divisor(gap):
    return any(abs(gap - 1000 // n) <= TOL for n in range(MIN_CPS, MAX_CPS + 1))


def detect(gaps):
    """Return (flagged, run) after feeding a list of inter-swing gaps."""
    last = -1
    locked = -1
    run = 0
    for gap in gaps:
        cps = round(1000 / gap) if gap > 0 else 0
        if cps < MIN_CPS or cps > MAX_CPS:
            run, locked = 0, -1
            continue
        if not clean_divisor(gap):
            run, locked = 0, -1
            continue
        if abs(gap - locked) <= TOL:
            run += 1
            if run >= REQUIRED_RUN:
                return True, run
        else:
            locked, run = gap, 1
    return False, run


def main():
    tests = []

    # Vape RandomClickDelayValue burst: 1000/13 = 76ms, locked, zero jitter.
    tests.append(("Vape burst 13cps (76ms locked x8)", [76] * 8, True))
    # Vape burst 10cps = 100ms
    tests.append(("Vape burst 10cps (100ms locked x10)", [100] * 10, True))
    # Vape burst 20cps = 50ms
    tests.append(("Vape burst 20cps (50ms locked x7)", [50] * 7, True))
    # Vape SilentAura default 12cps ~ 83ms (1000/12=83)
    tests.append(("Vape 12cps (83ms locked x9)", [83] * 9, True))

    # Human steady ~10cps with +/-20ms motor noise -> not a clean divisor / not equal.
    human = [100, 118, 92, 105, 87, 111, 96, 103]
    tests.append(("Human ~10cps with jitter", human, False))
    # Human very steady but with 3ms variance -> gaps differ by >1ms, no long run.
    human2 = [100, 102, 99, 101, 100, 103, 98, 100]
    tests.append(("Human steady 3ms variance", human2, False))
    # Legit gap outside CPS window (slow clicking) -> ignore.
    tests.append(("Slow clicking 300ms gaps", [300] * 10, False))
    # 77ms is within tolerance of 1000/13=76ms (network jitter on a real 13cps burst) -> flag.
    tests.append(("Repeated 77ms near 1000/13 divisor", [77] * 10, True))
    # 78ms matches no clean 1000/n divisor (76,83 are the neighbours) -> ignore.
    tests.append(("Repeated non-divisor 78ms", [78] * 10, False))
    # Only 5 identical gaps -> below required run.
    tests.append(("Only 5 locked gaps", [76] * 5, False))
    # Mixed: a locked run broken by a jitter gap -> no flag.
    tests.append(("Locked run broken by jitter", [76] * 4 + [90] + [76] * 4, False))

    ok = True
    for name, gaps, expected in tests:
        flagged, run = detect(gaps)
        status = "PASS" if flagged == expected else "FAIL"
        if flagged != expected:
            ok = False
        print(f"[{status}] {name}: flagged={flagged} run={run} (expected {expected})")

    print("\nALL PASS" if ok else "\nSOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
