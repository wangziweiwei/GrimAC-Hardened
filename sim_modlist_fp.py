#!/usr/bin/env python3
"""Simulate ModListAudit brand/modlist matching after the forge false-positive fix."""

# Mirrors DEFAULT_MODS / DEFAULT_BRANDS post-fix (config lists mirror these).
BANNED_MODS = [
    "wurst", "meteor", "liquidbounce", "future", "impact", "rusherhack",
    "huzuni", "aristois", "skyrim", "alien", "astra", "b5client", "telly",
    "kevinclient", "sigma", "novoline", "vape", "tenacity", "exhibition",
    "drip", "entropy", "moonclient", "myau", "yuri", "ordinary", "open-nilore",
    "openzio", "nucleus", "wurstb", "baritone", "freecam", "xray", "worlddownloader",
    "opai", "opalclient", "opal-client", "wtf.opal", "loftily",
]
BANNED_BRANDS = [
    "wurst", "meteor", "liquidbounce", "skyrim", "alien", "astra",
    "vape", "sigma", "novoline", "tenacity", "kevin", "b5", "yuri", "myau",
    "xray", "ghost", "cheat", "hacked", "kkb", "safedog-bypass", "opai", "opal", "loftily",
]


def match(s):
    low = s.lower()
    for b in BANNED_MODS:
        if b in low:
            return "mod:" + b
    for b in BANNED_BRANDS:
        if b in low:
            return "brand:" + b
    return None


def main():
    tests = [
        # (input payload substring, expect_hit)
        ("fml,forge", False),      # normal Forge brand MUST NOT flag (the fix)
        ("vanilla", False),
        ("fabric", False),
        ("lunarclient", False),    # normal Lunar brand
        ("optifine", False),
        ("Opai", True),            # the client in question
        ("opai", True),
        ("wtf.opal", True),
        ("opalclient", True),
        ("wurst", True),
        ("meteor-client", True),
        ("skyrim 1.8", True),
        ("vape v4", True),
        ("loftily", True),         # Loftily client (GrimDisabler.java)
        ("loftily-client", True),
    ]
    ok = True
    for s, expect in tests:
        hit = match(s)
        got = hit is not None
        status = "PASS" if got == expect else "FAIL"
        if got != expect:
            ok = False
        print(f"[{status}] '{s}' -> {hit} (expect hit={expect})")
    print("\nALL PASS" if ok else "\nSOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
