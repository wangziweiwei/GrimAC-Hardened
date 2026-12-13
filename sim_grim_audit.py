#!/usr/bin/env python3
"""Mirror-logic simulation for the three checks added from the Grim issue audit.

Each simulator is a line-by-line port of the Java state machine. The cases cover the
attack from the report, the vanilla behaviour that must never flag, and the guards
(join grace, damage grace, tolerance, window reset).
"""

PASS = FAIL = 0
def check(name, ok):
    global PASS, FAIL
    if ok: PASS += 1
    else:  FAIL += 1
    print(("PASS " if ok else "FAIL ") + name)


class AttackHitVec:
    """combat/AttackHitVec.java"""
    def __init__(self, tol=0.25, min_hits=3, window=10000, join_grace=5000):
        self.tol, self.min_hits, self.window, self.join_grace = tol, min_hits, window, join_grace
        self.hits = 0; self.window_start = 0; self.last_flag = -10**9

    def attack(self, now, hit, box, client="1.8", spectator=False, vehicle=False,
               living=True, dead=False, riding=False, join=0):
        if client != "1.8": return False
        if spectator or vehicle: return False
        if hit == (0.0, 0.0, 0.0): return False
        if not living or dead or riding: return False
        if now - join < self.join_grace:
            self.hits = 0; return False
        mnx, mxx, mny, mxy, mnz, mxz = box
        outside = (hit[0] < mnx - self.tol or hit[0] > mxx + self.tol or
                   hit[1] < mny - self.tol or hit[1] > mxy + self.tol or
                   hit[2] < mnz - self.tol or hit[2] > mxz + self.tol)
        if not outside: return False
        if now - self.window_start >= self.window:
            self.window_start = now; self.hits = 0
        self.hits += 1
        if self.hits >= self.min_hits and now - self.last_flag >= 1000:
            self.hits = 0; self.window_start = now; self.last_flag = now
            return True
        return False


class CobwebSpeed:
    """movement/CobwebSpeed.java"""
    def __init__(self, max_speed=0.15, required=4, join_grace=5000, damage_grace=1500):
        self.max_speed, self.required = max_speed, required
        self.join_grace, self.damage_grace = join_grace, damage_grace
        self.has_last = False; self.last = (0, 0, 0)
        self.fast = 0; self.last_flag = -10**9

    def move(self, now, pos, in_web, teleport=False, spectator=False, creative=False,
             vehicle=False, gliding=False, climbing=False, flying=False,
             join=0, last_damage=-10**9):
        if teleport:
            self.has_last = False; self.fast = 0; return False
        if not self.has_last:
            self.has_last = True; self.last = pos; return False
        dx, dz = pos[0] - self.last[0], pos[2] - self.last[2]
        self.last = pos
        if spectator or creative or vehicle or gliding or climbing or flying:
            self.fast = 0; return False
        if now - join < self.join_grace or now - last_damage <= self.damage_grace:
            self.fast = 0; return False
        if not in_web:
            self.fast = 0; return False
        horizontal = (dx * dx + dz * dz) ** 0.5
        if horizontal > self.max_speed:
            self.fast += 1
        else:
            self.fast = 0; return False
        if self.fast >= self.required and now - self.last_flag >= 1000:
            self.fast = 0; self.last_flag = now
            return True
        return False


class GuiAction:
    """misc/GuiAction.java"""
    def __init__(self, open_grace=500, min_actions=3, window=10000, join_grace=5000):
        self.open_grace, self.min_actions = open_grace, min_actions
        self.window, self.join_grace = window, join_grace
        self.open = False; self.opened_at = 0
        self.actions = 0; self.window_start = 0; self.last_flag = -10**9

    def open_window(self, now):
        self.open = True; self.opened_at = now; self.actions = 0; self.window_start = 0

    def close_window(self):
        self.open = False; self.actions = 0

    def action(self, now, spectator=False, dead=False, join=0):
        if not self.open: return False
        if spectator or dead: return False
        if now - join < self.join_grace or now - self.opened_at < self.open_grace:
            return False
        if now - self.window_start >= self.window:
            self.window_start = now; self.actions = 0
        self.actions += 1
        if self.actions >= self.min_actions and now - self.last_flag >= 1000:
            self.actions = 0; self.window_start = now; self.last_flag = now
            return True
        return False


BOX = (-0.3, 0.3, 0.0, 1.8, -0.3, 0.3)   # player at origin, standing

print("== AttackHitVec ==")
c = AttackHitVec()
check("hit inside box never flags", not c.attack(10000, (0.0, 1.0, 0.0), BOX))
c = AttackHitVec()
fired = [c.attack(10000 + i * 100, (0.0, 3.6, 0.0), BOX) for i in range(3)]
check("3 hits 1.8 blocks above the head flag on the 3rd", fired == [False, False, True])
c = AttackHitVec()
fired = [c.attack(10000 + i * 100, (0.0, -2.5, 0.0), BOX) for i in range(3)]
check("3 hits 2.5 blocks below the feet flag", fired == [False, False, True])
c = AttackHitVec()
check("(0,0,0) target is treated as 'no position'", not any(
    c.attack(10000 + i * 100, (0.0, 0.0, 0.0), BOX) for i in range(6)))
c = AttackHitVec()
check("1.9+ clients are ignored (relative offset)", not any(
    c.attack(10000 + i * 100, (0.0, 3.6, 0.0), BOX, client="1.9") for i in range(6)))
c = AttackHitVec()
check("within tolerance does not flag", not any(
    c.attack(10000 + i * 100, (0.0, 2.0, 0.0), BOX) for i in range(6)))
c = AttackHitVec()
fired = [c.attack(10000 + i * 100, (0.0, 3.6, 0.0), BOX) for i in range(2)]
check("two hits are not enough", fired == [False, False])
c = AttackHitVec()
check("join grace suppresses", not any(
    c.attack(1000 + i * 100, (0.0, 3.6, 0.0), BOX, join=0) for i in range(6)))
c = AttackHitVec()
check("spectator/vehicle/living guards", not any([
    c.attack(10000, (0.0, 3.6, 0.0), BOX, spectator=True),
    c.attack(10000, (0.0, 3.6, 0.0), BOX, vehicle=True),
    c.attack(10000, (0.0, 3.6, 0.0), BOX, dead=True),
    c.attack(10000, (0.0, 3.6, 0.0), BOX, riding=True),
    c.attack(10000, (0.0, 3.6, 0.0), BOX, living=False)]))
c = AttackHitVec()
fired = [c.attack(10000 + i * 100, (0.0, 3.6, 0.0), BOX) for i in range(6)]
check("cooldown throttles a burst to one flag", sum(fired) == 1)
c = AttackHitVec()
fired = [c.attack(20000 + i * 100, (0.0, 3.6, 0.0), BOX) for i in range(2)]
fired += [c.attack(40000 + i * 100, (0.0, 3.6, 0.0), BOX) for i in range(1)]
check("hits outside the window do not accumulate", sum(fired) == 0)

print("== CobwebSpeed ==")
c = CobwebSpeed()
fired = []
for i in range(5):
    fired.append(c.move(10000 + i * 50, (i * 0.28, 64, 0), True))
check("sprint speed inside a web flags after 4 fast ticks", fired == [False, False, False, False, True])
c = CobwebSpeed()
fired = [c.move(10000 + i * 50, (i * 0.07, 64, 0), True) for i in range(6)]
check("normal 0.07/tick in a web never flags", not any(fired))
c = CobwebSpeed()
fired = [c.move(10000 + i * 50, (i * 0.28, 64, 0), False) for i in range(6)]
check("sprinting outside a web never flags", not any(fired))
c = CobwebSpeed()
fired = [c.move(10000 + i * 50, (i * 0.28, 64, 0), True) for i in range(3)]
check("three fast ticks are not enough", not any(fired))
c = CobwebSpeed()
fired = [c.move(3000 + i * 50, (i * 0.28, 64, 0), True, join=0) for i in range(6)]
check("join grace suppresses", not any(fired))
c = CobwebSpeed()
fired = [c.move(1800 + i * 50, (i * 0.28, 64, 0), True, last_damage=1000) for i in range(6)]
check("damage/knockback grace suppresses", not any(fired))
c = CobwebSpeed()
fired = []
for i in range(6):
    if i == 3: c.move(10000 + i * 50, (0, 64, 0), True, teleport=True)
    fired.append(c.move(10000 + i * 50, (i * 0.28, 64, 0), True))
check("teleport resets the run", not any(fired))
c = CobwebSpeed()
fired = [c.move(10000 + i * 50, (i * 0.28, 64, 0), True, creative=True) for i in range(6)]
check("creative is skipped", not any(fired))
c = CobwebSpeed()
fired = []
fired.append(c.move(10000, (0, 64, 0), True))
fired.append(c.move(10050, (0.28, 64, 0), True))
fired.append(c.move(10100, (0.30, 64, 0), True))
fired.append(c.move(10150, (0.31, 64, 0), True))
fired += [c.move(10200 + i * 50, (0.31, 64, 0), True) for i in range(3)]
check("a single slow tick resets the counter", not any(fired))

print("== GuiAction ==")
g = GuiAction()
g.open_window(10000)
fired = [g.action(10600 + i * 100) for i in range(3)]
check("3 attacks 600 ms after the window opens flag on the 3rd", fired == [False, False, True])
g = GuiAction()
g.open_window(10000)
fired = [g.action(10100 + i * 100) for i in range(4)]
check("actions inside the open grace are ignored", not any(fired))
g = GuiAction()
g.open_window(10000)
g.close_window()
fired = [g.action(11000 + i * 100) for i in range(4)]
check("actions after CLOSE_WINDOW never flag", not any(fired))
g = GuiAction()
g.open_window(10000)
fired = [g.action(10600 + i * 100) for i in range(2)]
check("two actions are not enough", not any(fired))
g = GuiAction()
fired = [g.action(10600 + i * 100) for i in range(4)]
check("no window open means no check", not any(fired))
g = GuiAction()
g.open_window(10000)
fired = [g.action(10600 + i * 100, spectator=True) for i in range(4)]
check("spectator is skipped", not any(fired))
g = GuiAction()
g.open_window(1000)
fired = [g.action(1000 + i * 100) for i in range(4)]
check("join grace suppresses", not any(fired))
g = GuiAction()
g.open_window(10000)
fired = [g.action(10600 + i * 100) for i in range(6)]
check("cooldown throttles a burst to one flag", sum(fired) == 1)

print(f"\n{PASS} passed, {FAIL} failed")
raise SystemExit(0 if FAIL == 0 else 1)
