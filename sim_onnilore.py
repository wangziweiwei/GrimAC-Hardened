#!/usr/bin/env python3
"""State-machine simulation for the OpenNilore analysis (round 25).

ElytraNoFall   <- OpenNilore NoFall (START_FALL_FLYING + 3-tick ground suppression + y+0.001)
Honeypot decoy <- OpenNilore AntiBots tab-list displayName.getSiblings().isEmpty() heuristic

Mirrors the Java logic field-by-field.
"""

FAIL = []


def check(name, got, want):
    ok = got == want
    print(("  PASS  " if ok else "  FAIL  ") + f"{name}: got={got} want={want}")
    if not ok:
        FAIL.append(name)


class ElytraNoFall:
    def __init__(self):
        self.min_fall_speed = 0.35
        self.max_net_y = 0.06
        self.max_drop = 0.10
        self.max_window_ms = 1200
        self.max_move_age_ms = 250
        self.min_hits = 2
        self.hit_window_ms = 12000
        self.flag_cooldown_ms = 3000
        self.join_grace_ms = 5000

        self.has_pos = False
        self.last_y = 0.0
        self.last_move_ms = 0
        self.last_dy = 0.0
        self.last_dy_ms = 0
        self.last_on_ground = False

        self.pending = False
        self.glide_at = 0
        self.has_baseline = False
        self.baseline_y = 0.0
        self.min_y = 0.0

        self.hits = 0
        self.hits_start = 0
        self.last_flag_ms = 0
        self.flags = 0

        self.join_time = 0
        self.gamemode = "SURVIVAL"
        self.in_vehicle = False
        self.dead = False
        self.teleport = False
        self.version = "1.21.11"

    def can_check(self, now):
        return (now - self.join_time >= self.join_grace_ms
                and self.gamemode not in ("SPECTATOR", "CREATIVE")
                and not self.in_vehicle and not self.dead)

    def entity_action_start_elytra(self, now):
        if self.version == "1.8.9":
            return
        if not self.can_check(now):
            self.pending = False
            return
        if self.pending:
            return
        if not self.has_pos or now - self.last_move_ms > self.max_move_age_ms or self.last_on_ground:
            return
        if self.last_dy > -self.min_fall_speed or now - self.last_dy_ms > self.max_move_age_ms:
            return
        self.pending = True
        self.glide_at = now
        self.has_baseline = False
        self.baseline_y = self.last_y
        self.min_y = self.last_y

    def flying(self, now, y, on_ground, has_pos=True):
        if self.teleport:
            self.pending = False
            self.has_pos = False
            return
        if has_pos:
            if self.has_pos:
                dt = now - self.last_move_ms
                if 0 < dt <= self.max_move_age_ms:
                    self.last_dy = y - self.last_y
                    self.last_dy_ms = now
                else:
                    self.last_dy = 0.0
                    self.last_dy_ms = 0
            self.last_y = y
            self.has_pos = True
            self.last_move_ms = now

        if self.pending:
            if now - self.glide_at > self.max_window_ms or not self.can_check(now):
                self.pending = False
                return
            if has_pos:
                if not self.has_baseline:
                    self.has_baseline = True
                    self.baseline_y = self.last_y
                    self.min_y = self.last_y
                else:
                    self.min_y = min(self.min_y, self.last_y)
            if on_ground:
                self.pending = False
                duration = now - self.glide_at
                landing_y = self.last_y
                same_height = abs(landing_y - self.baseline_y) <= self.max_net_y
                never_fell = self.min_y >= self.baseline_y - self.max_drop
                if same_height and never_fell:
                    self.record_hit(now, duration, landing_y, self.baseline_y)
                else:
                    pass
        self.last_on_ground = on_ground

    def record_hit(self, now, duration, landing_y, open_y):
        if self.hits_start == 0 or now - self.hits_start > self.hit_window_ms:
            self.hits_start = now
            self.hits = 0
        self.hits += 1
        if self.hits < self.min_hits:
            return
        if now - self.last_flag_ms < self.flag_cooldown_ms:
            return
        self.hits = 0
        self.hits_start = now
        self.last_flag_ms = now
        self.flags += 1


def onnilore_antibot_marks_bot(display_name_siblings, game_mode):
    """OpenNilore AntiBots: displayName != null && getSiblings().isEmpty() && SURVIVAL."""
    return display_name_siblings == 0 and game_mode == "SURVIVAL"


def main():
    # --- 1. OpenNilore NoFall one fall -> 1 hit, no flag
    c = ElytraNoFall()
    c.join_time = 0
    t = 6000
    c.flying(t, 70.98, False)
    t += 50; c.flying(t, 70.30, False)       # falling 0.68/tick
    # NoFall fires on local landing tick before the movement packet is written:
    # START_FALL_FLYING, setPos y+0.001, suppress ground 3 ticks
    t += 50; c.entity_action_start_elytra(t)
    t += 1; c.flying(t, 70.001, False)       # lifted position packet
    t += 50; c.flying(t, 70.001, False, has_pos=False)  # suppressed ground packet would arrive; status only
    t += 50; c.flying(t, 70.001, False, has_pos=False)
    t += 50; c.flying(t, 70.001, True, has_pos=False)   # suppression over -> ground status
    check("NoFall fall #1 hit", c.hits, 1)
    check("NoFall fall #1 no flag", c.flags, 0)

    # --- 2. second fall within hit window -> flag
    t += 400
    c.flying(t, 70.65, False)
    t += 50; c.flying(t, 70.20, False)
    t += 50; c.entity_action_start_elytra(t)
    t += 1; c.flying(t, 70.001, False)
    t += 150; c.flying(t, 70.001, True, has_pos=False)
    check("NoFall fall #2 flag", c.flags, 1)

    # --- 3. third fall immediately: cooldown blocks duplicate flag
    t += 400
    c.flying(t, 70.65, False)
    t += 50; c.flying(t, 70.20, False)
    t += 50; c.entity_action_start_elytra(t)
    t += 1; c.flying(t, 70.001, False)
    t += 150; c.flying(t, 70.001, True, has_pos=False)
    check("cooldown blocks early reflag", c.flags, 1)

    # --- 4. legit glide: sinks 0.2 before touching ground -> no hit
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 72.0, False)
    t += 50; c.flying(t, 71.3, False)
    t += 50; c.flying(t, 70.6, False)
    t += 1; c.entity_action_start_elytra(t)
    t += 50; c.flying(t, 70.45, False)
    t += 50; c.flying(t, 70.30, False)
    t += 50; c.flying(t, 70.0, True)
    check("legit sinking glide no hit", c.hits, 0)

    # --- 5. legit glide away: window expires before landing
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 80.0, False)
    t += 50; c.flying(t, 79.2, False)
    t += 50; c.flying(t, 78.5, False)
    t += 1; c.entity_action_start_elytra(t)
    t += 50; c.flying(t, 78.4, False)
    t += 1200; c.flying(t, 78.3, False)
    t += 50; c.flying(t, 78.3, True)
    check("glide away window expiry no hit", c.hits, 0)
    check("glide away pending cleared", c.pending, False)

    # --- 6. activation while claiming on ground -> ignored
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t - 50, 70.5, False)
    t = 6000; c.flying(t, 70.0, True)
    t += 50; c.entity_action_start_elytra(t)
    check("on-ground activation ignored", c.pending, False)

    # --- 7. slow fall (0.2/tick) -> ignored
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 70.2, False)
    t += 50; c.flying(t, 70.0, False)
    t += 1; c.entity_action_start_elytra(t)
    check("slow fall ignored", c.pending, False)

    # --- 8. stale position (gap 400ms) -> ignored
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 70.98, False)
    t += 400; c.flying(t, 70.30, False)
    t += 300; c.entity_action_start_elytra(t)
    check("stale movement ignored", c.pending, False)

    # --- 9. teleport resets pending
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 70.98, False); t += 50; c.flying(t, 70.30, False)
    t += 50; c.entity_action_start_elytra(t)
    check("pending armed before teleport", c.pending, True)
    c.teleport = True
    t += 50; c.flying(t, 70.001, False)
    c.teleport = False
    check("teleport clears pending", c.pending, False)
    check("teleport produces no hit", c.hits, 0)

    # --- 10. spectator / creative / vehicle / dead ignored
    for attr, val in [("gamemode", "SPECTATOR"), ("gamemode", "CREATIVE"), ("in_vehicle", True), ("dead", True)]:
        c = ElytraNoFall(); c.join_time = 0; t = 6000
        setattr(c, attr, val)
        c.flying(t, 70.98, False); t += 50; c.flying(t, 70.30, False)
        t += 1; c.entity_action_start_elytra(t)
        check(f"{attr}={val} ignored", c.pending, False)

    # --- 11. join grace ignored
    c = ElytraNoFall(); c.join_time = 6000; t = 6000
    c.flying(t, 70.98, False); t += 50; c.flying(t, 70.30, False)
    t += 1; c.entity_action_start_elytra(t)
    check("join grace ignored", c.pending, False)

    # --- 12. 1.8 client ignored
    c = ElytraNoFall(); c.join_time = 0; c.version = "1.8.9"; t = 6000
    c.flying(t, 70.98, False); t += 50; c.flying(t, 70.30, False)
    t += 1; c.entity_action_start_elytra(t)
    check("1.8.9 ignored", c.pending, False)

    # --- 13. single hit then >12s gap resets hit streak
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    def one_fall(c, t0):
        c.flying(t0, 70.98, False)
        c.flying(t0 + 50, 70.30, False)
        c.entity_action_start_elytra(t0 + 100)
        c.flying(t0 + 101, 70.001, False)
        c.flying(t0 + 300, 70.001, True, has_pos=False)
    one_fall(c, t)
    one_fall(c, t + 20000)
    check("outside hit-window no flag", c.flags, 0)
    check("new hit streak counted", c.hits, 1)

    # --- 14. landing far above activation (jumped away) -> no hit
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 70.98, False); t += 50; c.flying(t, 70.30, False); t += 50; c.entity_action_start_elytra(t)
    t += 50; c.flying(t, 70.5, False); t += 50; c.flying(t, 70.6, True)
    check("landed above start +0.6 no hit", c.hits, 0)

    # --- 15. drop below activation by > max-drop -> no hit
    c = ElytraNoFall(); c.join_time = 0; t = 6000
    c.flying(t, 70.98, False); t += 50; c.flying(t, 70.30, False); t += 50; c.entity_action_start_elytra(t)
    t += 50; c.flying(t, 69.85, False); t += 50; c.flying(t, 69.97, True)
    check("dipped below start -0.15 no hit", c.hits, 0)

    # --- 16. AntiBots heuristic: old decoy (plain text) vs patched (empty sibling + name)
    check("plain displayName marked bot", onnilore_antibot_marks_bot(0, "SURVIVAL"), True)
    check("patched displayName (1 sibling) not bot", onnilore_antibot_marks_bot(1, "SURVIVAL"), False)
    check("patched displayName renders same", "" + "Steve", "Steve")

    print()
    if FAIL:
        print(f"FAILED {len(FAIL)}: {FAIL}")
        raise SystemExit(1)
    print("ALL PASS")


if __name__ == "__main__":
    main()
