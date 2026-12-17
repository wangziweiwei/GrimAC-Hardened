#!/usr/bin/env python3
"""State-machine simulation for round 26 (Lysim / Remix / OptimizeSouthNextGen).

New checks:
  HeldSlotIntermediateChain <- Lyasim Disabler "ACA Fast Switch" (intermediate C09 walk)
  NoFallDescentSpoof        <- Lyasim NoFall "GrimAC1.9+" (velocity reset per tick,
                               constant -0.1764 descent while airborne)

Coverage confirmation (existing checks):
  ZeroDistancePositionSync  <- Remix Regen (5 identical full move packets/tick) and
                               OptimizeSouthNextGen TimerBypass (20 identical position
                               packets per transaction cycle)

Mirrors the Java logic field-by-field.
"""

FAIL = []


def check(name, got, want):
    ok = got == want
    print(("  PASS  " if ok else "  FAIL  ") + f"{name}: got={got} want={want}")
    if not ok:
        FAIL.append(name)


class HeldSlotIntermediateChain:
    def __init__(self):
        self.window_ms = 20
        self.min_changes = 3
        self.min_chains = 2
        self.reset_ms = 5000
        self.last_change = 0
        self.last_slot = -1
        self.chain_length = 0
        self.chain_counted = False
        self.chains = 0
        self.last_chain = 0
        self.flags = 0

    def held_slot(self, now, slot):
        if slot < 0 or slot > 8:
            return
        if (self.last_slot >= 0 and now - self.last_change <= self.window_ms
                and abs(slot - self.last_slot) == 1):
            if not self.chain_counted:
                self.chain_length += 1
                if self.chain_length >= self.min_changes:
                    self.chain_counted = True
                    if now - self.last_chain > self.reset_ms:
                        self.chains = 0
                    self.chains += 1
                    self.last_chain = now
                    if self.chains >= self.min_chains:
                        self.chains = 0
                        self.flags += 1
        else:
            self.chain_length = 1
            self.chain_counted = False
        self.last_slot = slot
        self.last_change = now


class NoFallDescentSpoof:
    def __init__(self):
        self.min_speed = 0.05
        self.max_speed = 0.75
        self.dy_tolerance = 0.01
        self.min_ticks = 5
        self.min_drop = 0.4
        self.max_move_age_ms = 250
        self.flag_cooldown_ms = 3000
        self.join_grace_ms = 5000

        self.has_prev = False
        self.prev_y = 0.0
        self.prev_on_ground = False
        self.prev_time = 0
        self.run_ticks = 0
        self.run_dy = 0.0
        self.run_start_y = 0.0
        self.last_flag_ms = 0
        self.flags = 0
        self.last_verbose = ""

        self.join_time = 0
        self.teleport = False
        self.dup117 = False
        self.in_vehicle = False
        self.gliding = False
        self.was_gliding = False
        self.flying = False
        self.was_flying = False
        self.climbing = False
        self.touching_water = False
        self.touching_lava = False
        self.riptide = False
        self.slow_falling = False
        self.levitation = False
        self.unloaded = False

    def reset_run(self):
        self.run_ticks = 0
        self.run_dy = 0.0
        self.run_start_y = 0.0

    def start_run(self, dy, start_y):
        self.run_ticks = 1
        self.run_dy = dy
        self.run_start_y = start_y

    def flying_packet(self, now, y, on_ground, has_pos=True, horizontal_collision=False):
        if not has_pos:
            if on_ground:
                self.reset_run()
            self.prev_on_ground = on_ground
            return

        exempt = (self.teleport or self.dup117 or self.in_vehicle
                  or self.gliding or self.was_gliding
                  or self.flying or self.was_flying
                  or self.climbing or self.touching_water or self.touching_lava
                  or self.riptide or self.slow_falling or self.levitation
                  or self.unloaded
                  or now - self.join_time < self.join_grace_ms)

        if not self.has_prev:
            self.has_prev = True
            self.prev_y = y
            self.prev_on_ground = on_ground
            self.prev_time = now
            return

        dy = y - self.prev_y
        both_air = (not on_ground) and (not self.prev_on_ground)
        aged = now - self.prev_time > self.max_move_age_ms

        if exempt or not both_air or aged or horizontal_collision:
            self.reset_run()
        elif -self.max_speed <= dy <= -self.min_speed:
            if self.run_ticks == 0:
                self.start_run(dy, self.prev_y)
            elif abs(dy - self.run_dy) <= self.dy_tolerance:
                self.run_ticks += 1
                if self.run_ticks >= self.min_ticks:
                    drop = self.run_start_y - y
                    if drop >= self.min_drop and now - self.last_flag_ms >= self.flag_cooldown_ms:
                        self.last_flag_ms = now
                        self.flags += 1
                        self.last_verbose = f"dy={dy:.4f} ticks={self.run_ticks} drop={drop:.3f}"
                    self.reset_run()
            else:
                self.start_run(dy, self.prev_y)
        else:
            self.reset_run()

        self.prev_y = y
        self.prev_on_ground = on_ground
        self.prev_time = now


class ZeroDistancePositionSync:
    def __init__(self):
        self.zero_dist_sq = 0.0001
        self.window_ms = 1000
        self.min_syncs = 4
        self.syncs = 0
        self.window_start = 0
        self.flags = 0
        self.last_x = self.last_y = self.last_z = None

    def position_packet(self, now, x, y, z, teleport=False, dup117=False, vehicle=False):
        if teleport or dup117 or vehicle:
            return
        if self.last_x is None:
            self.last_x, self.last_y, self.last_z = x, y, z
            return
        dx = x - self.last_x
        dy = y - self.last_y
        dz = z - self.last_z
        dist_sq = dx * dx + dy * dy + dz * dz
        if self.window_start == 0 or now - self.window_start >= self.window_ms:
            self.window_start = now
            self.syncs = 0
        if dist_sq <= self.zero_dist_sq:
            self.syncs += 1
            if self.syncs >= self.min_syncs:
                self.flags += 1
                self.syncs = 0
                self.window_start = now
        self.last_x, self.last_y, self.last_z = x, y, z


def main():
    print("== HeldSlotIntermediateChain ==")

    # 1. Lyasim ACA Fast Switch: 0 -> 5 emits C09(1,2,3,4,5) in one tick, twice
    c = HeldSlotIntermediateChain(); t = 10000
    for _ in range(2):
        for slot in [1, 2, 3, 4, 5]:
            t += 1
            c.held_slot(t, slot)
        t += 500
        c.held_slot(t, 0)   # single jump back to origin, not adjacent
        t += 500
    check("Lysim fast-switch chain x2 flags", c.flags, 1)

    # 2. A single chain is not enough
    c = HeldSlotIntermediateChain(); t = 10000
    for slot in [2, 3, 4]:
        t += 1
        c.held_slot(t, slot)
    check("single chain no flag", c.flags, 0)

    # 3. Vanilla single packet per switch (0 -> 5 repeated)
    c = HeldSlotIntermediateChain(); t = 10000
    for _ in range(5):
        t += 50
        c.held_slot(t, 5)
        t += 50
        c.held_slot(t, 0)
    check("vanilla direct switches no flag", c.flags, 0)

    # 4. Human wheel scroll 0 -> 1 -> 2 -> 3 at tick spacing
    c = HeldSlotIntermediateChain(); t = 10000
    for slot in [1, 2, 3, 4]:
        t += 100
        c.held_slot(t, slot)
    check("slow adjacent scroll no flag", c.flags, 0)

    # 5. Quick non-adjacent jumps are not a walk
    c = HeldSlotIntermediateChain(); t = 10000
    for _ in range(3):
        for slot in [3, 6, 0]:
            t += 1
            c.held_slot(t, slot)
        t += 200
    check("non-adjacent jumps no flag", c.flags, 0)

    # 6. Gap larger than window splits the chain
    c = HeldSlotIntermediateChain(); t = 10000
    for slot in [1, 2]:
        t += 1
        c.held_slot(t, slot)
    t += 100
    for slot in [3, 4]:
        t += 1
        c.held_slot(t, slot)
    t += 100
    for slot in [5, 6]:
        t += 1
        c.held_slot(t, slot)
    check("split chains below min-changes no flag", c.flags, 0)

    # 7. Two chains split by more than reset-ms do not combine
    c = HeldSlotIntermediateChain(); t = 10000
    for base in [0, 6]:
        for slot in [base + 1, base + 2, base + 3]:
            t += 1
            c.held_slot(t, slot)
        t += 6000
    check("chains outside reset window no flag", c.flags, 0)

    print()
    print("== NoFallDescentSpoof ==")

    # 1. Lyasim GrimAC1.9+: constant -0.1764 per tick while airborne
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(7):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("Lysim -0.1764 constant descent flags", c.flags, 1)
    check("verbose reports 5 ticks", "ticks=5" in c.last_verbose, True)

    # 2. 0.098 variant
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(7):
        t += 50
        y -= 0.098
        c.flying_packet(t, y, False)
    check("0.098 constant descent flags", c.flags, 1)

    # 3. Vanilla gravity acceleration
    c = NoFallDescentSpoof(); t = 6000; y = 90.0
    vy = 0.0
    c.flying_packet(t, y, False)
    for _ in range(15):
        t += 50
        vy = (vy - 0.08) * 0.98
        y += vy
        c.flying_packet(t, y, False)
    check("vanilla accelerating fall no flag", c.flags, 0)

    # 4. Near terminal velocity (out of max-speed band)
    c = NoFallDescentSpoof(); t = 6000; y = 400.0
    c.flying_packet(t, y, False)
    for _ in range(12):
        t += 50
        y -= 3.9
        c.flying_packet(t, y, False)
    check("terminal-velocity descent no flag", c.flags, 0)

    # 5. Slow falling potion exemption
    c = NoFallDescentSpoof(); c.slow_falling = True; t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(8):
        t += 50
        y -= 0.2
        c.flying_packet(t, y, False)
    check("slow falling exempt", c.flags, 0)

    # 6. Landing before reaching min-ticks resets the run
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(4):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    t += 50
    c.flying_packet(t, y, True)
    check("landing after 4 deltas no flag", c.flags, 0)

    # 7. Water / gliding / climbing / vehicle / riptide exemptions
    for attr in ["touching_water", "touching_lava", "gliding", "was_gliding",
                 "climbing", "in_vehicle", "riptide", "levitation", "flying", "was_flying"]:
        c = NoFallDescentSpoof(); setattr(c, attr, True); t = 6000; y = 80.0
        c.flying_packet(t, y, False)
        for _ in range(7):
            t += 50
            y -= 0.1764
            c.flying_packet(t, y, False)
        check(f"{attr} exempt", c.flags, 0)

    # 8. Honey slide: horizontal collision resets
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(7):
        t += 50
        y -= 0.4
        c.flying_packet(t, y, False, horizontal_collision=True)
    check("horizontal collision no flag", c.flags, 0)

    # 9. Teleport resets the run
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(3):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    c.teleport = True
    t += 50
    c.flying_packet(t, y - 0.1764, False)
    c.teleport = False
    y -= 0.1764
    for _ in range(4):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("teleport resets run (4 after reset) no flag", c.flags, 0)

    # 10. 1.17 duplicate resets the run
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(3):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    c.dup117 = True
    t += 50
    c.flying_packet(t, y - 0.1764, False)
    c.dup117 = False
    y -= 0.1764
    for _ in range(4):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("1.17 duplicate resets run no flag", c.flags, 0)

    # 11. Join grace ignored
    c = NoFallDescentSpoof(); c.join_time = 6000; t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(7):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("join grace no flag", c.flags, 0)

    # 12. Cobweb slow descent below min-speed
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(8):
        t += 50
        y -= 0.03
        c.flying_packet(t, y, False)
    check("slow cobweb-like descent no flag", c.flags, 0)

    # 13. Irregular jitter breaks the run
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for i, dy in enumerate([-0.17, -0.19, -0.16, -0.20, -0.175, -0.165, -0.18]):
        t += 50
        y += dy
        c.flying_packet(t, y, False)
    check("irregular deltas no flag", c.flags, 0)

    # 14. Packet gap > 250ms breaks the run
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(3):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    t += 300
    y -= 0.1764
    c.flying_packet(t, y, False)
    for _ in range(4):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("stale gap resets run no flag", c.flags, 0)

    # 15. Cooldown: second run within 3s does not double flag, later one does
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(6):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("first run flags", c.flags, 1)
    for _ in range(6):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("cooldown blocks immediate reflag", c.flags, 1)
    t += 3500
    for _ in range(7):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("later run flags again", c.flags, 2)

    # 16. Look-only onGround packet resets run
    c = NoFallDescentSpoof(); t = 6000; y = 80.0
    c.flying_packet(t, y, False)
    for _ in range(3):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    t += 50
    c.flying_packet(t, y, True, has_pos=False)
    for _ in range(4):
        t += 50
        y -= 0.1764
        c.flying_packet(t, y, False)
    check("ground-only packet resets run no flag", c.flags, 0)

    print()
    print("== ZeroDistancePositionSync (existing coverage) ==")

    # Remix Regen: 5 identical full packets per tick while low health, over 2 ticks
    c = ZeroDistancePositionSync(); t = 10000
    c.position_packet(t, 10.0, 64.0, 20.0)   # baseline packet before module
    t += 50
    for tick in range(2):
        for _ in range(5):
            c.position_packet(t, 10.0, 64.0, 20.0)
        t += 50
    check("Remix Regen identical burst flags", c.flags, 2)  # 10 packets / 4-per-flag

    # OptimizeSouthNextGen TimerBypass: 20 identical position packets per 50ms cycle
    c = ZeroDistancePositionSync(); t = 10000
    c.position_packet(t, 10.0, 64.0, 20.0)
    t += 10
    for _ in range(20):
        c.position_packet(t, 10.0, 64.0, 20.0)
    check("OptimizeSouth timer burst flags", c.flags, 5)  # 20 packets / 4-per-flag

    # Vanilla moving player: every position packet has a new coordinate
    c = ZeroDistancePositionSync(); t = 10000
    x = 0.0
    for _ in range(10):
        c.position_packet(t, x, 64.0, 0.0)
        x += 0.2873
        t += 50
    check("vanilla movement no flag", c.flags, 0)

    # Vanilla stationary player sends no position packets at all -> no flag
    c = ZeroDistancePositionSync(); t = 10000
    for _ in range(20):
        t += 50
    check("vanilla stationary (no position packets) no flag", c.flags, 0)

    print()
    if FAIL:
        print(f"FAILED {len(FAIL)}: {FAIL}")
        raise SystemExit(1)
    print("ALL PASS")


if __name__ == "__main__":
    main()
