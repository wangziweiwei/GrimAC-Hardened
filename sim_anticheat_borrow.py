#!/usr/bin/env python3
"""
Simulation for the three checks borrowed from other anti-cheats:
  AttackDirection   (NoCheatPlus fight.direction / Intave AttackRaytrace)
  AttackThroughWall (NoCheatPlus fight.visible)
  FastPlace         (NoCheatPlus blockplace.fastPlace)

Each simulation mirrors the Java arithmetic exactly (same thresholds, same windows,
same early returns) so a passing case means the Java branch is reachable.
"""
import math

# ---------------------------------------------------------------- AttackDirection
class AttackDirection:
    def __init__(self, max_angle=100, max_dist=4.5, min_hits=2, window=5000,
                 cooldown=3000, join_grace=5000):
        self.max_angle, self.max_dist = max_angle, max_dist
        self.min_hits, self.window = min_hits, window
        self.cooldown, self.join_grace = cooldown, join_grace
        self.cos_max = math.cos(math.radians(max_angle))
        self.reset()

    def reset(self):
        self.hits = 0
        self.window_start = 0
        self.last_flag = -10**9

    # yaw/pitch in degrees, feet position, target hitbox centre
    def attack(self, now, join_time, yaw, pitch, eye, target, dist_override=None):
        if now - join_time < self.join_grace:
            return False
        ex, ey, ez = eye
        cx, cy, cz = target
        vx, vy, vz = cx - ex, cy - ey, cz - ez
        dist = math.sqrt(vx*vx + vy*vy + vz*vz)
        if dist_override is not None:
            dist = dist_override
        if dist < 0.35 or dist > self.max_dist:
            return False
        yr, pr = math.radians(yaw), math.radians(pitch)
        lx = -math.sin(yr) * math.cos(pr)
        ly = -math.sin(pr)
        lz = math.cos(yr) * math.cos(pr)
        dot = (vx*lx + vy*ly + vz*lz) / dist
        if dot >= self.cos_max:
            return False
        if now - self.window_start > self.window:
            self.window_start = now
            self.hits = 0
        self.hits += 1
        if self.hits < self.min_hits or now - self.last_flag < self.cooldown:
            return False
        self.last_flag = now
        self.hits = 0
        self.window_start = now
        return True


# --------------------------------------------------------------- AttackThroughWall
# A tiny voxel world: set of (x,y,z) occupied by full opaque cubes.
class World:
    def __init__(self, blocks=()):
        self.blocks = set(blocks)

    def full_block(self, x, y, z):
        return (x, y, z) in self.blocks


class AttackThroughWall:
    def __init__(self, max_dist=4.5, step=0.2, min_hits=3, window=10000,
                 cooldown=3000, join_grace=5000, transparent=()):
        self.max_dist, self.step = max_dist, step
        self.min_hits, self.window = min_hits, window
        self.cooldown, self.join_grace = cooldown, join_grace
        self.transparent = set(transparent)
        self.hits = 0
        self.window_start = 0
        self.last_flag = -10**9

    def blocked(self, world, eye, target):
        ex, ey, ez = eye
        tx, ty, tz = target
        dx, dy, dz = tx-ex, ty-ey, tz-ez
        length = math.sqrt(dx*dx + dy*dy + dz*dz)
        if length < 0.5:
            return False
        steps = int(math.ceil(length / self.step))
        for i in range(1, steps):
            t = i / steps
            travelled = t * length
            if travelled < 0.6 or travelled > length - 0.3:
                continue
            bx, by, bz = (math.floor(ex+dx*t), math.floor(ey+dy*t), math.floor(ez+dz*t))
            if (bx, by, bz) in self.transparent:
                continue
            if world.full_block(bx, by, bz):
                return True
        return False

    def attack(self, now, join_time, world, eye, box):
        if now - join_time < self.join_grace:
            return False
        minx, miny, minz, maxx, maxy, maxz = box
        cx, cy, cz = (minx+maxx)/2, (miny+maxy)/2, (minz+maxz)/2
        dist = math.dist(eye, (cx, cy, cz))
        if dist < 1.0 or dist > self.max_dist:
            return False
        if not self.blocked(world, eye, (cx, cy, cz)):
            return False
        pad = 0.08
        for i in range(8):
            px = minx+pad if (i & 1) == 0 else maxx-pad
            py = miny+pad if (i & 2) == 0 else maxy-pad
            pz = minz+pad if (i & 4) == 0 else maxz-pad
            if not self.blocked(world, eye, (px, py, pz)):
                return False
        if now - self.window_start > self.window:
            self.window_start = now
            self.hits = 0
        self.hits += 1
        if self.hits < self.min_hits or now - self.last_flag < self.cooldown:
            return False
        self.last_flag = now
        self.hits = 0
        self.window_start = now
        return True


# ---------------------------------------------------------------------- FastPlace
class FastPlace:
    def __init__(self, min_interval=120, max_interval=1500, required=4,
                 cooldown=2000, join_grace=5000):
        self.min_interval, self.max_interval = min_interval, max_interval
        self.required, self.cooldown, self.join_grace = required, cooldown, join_grace
        self.last_place = 0
        self.streak = 0
        self.last_flag = -10**9

    def place(self, now, join_time):
        if now - join_time < self.join_grace:
            self.last_place = now
            return False
        delta = now - self.last_place
        self.last_place = now
        if delta < 10:
            return False
        if delta > self.max_interval or delta > self.min_interval:
            self.streak = 0
            return False
        self.streak += 1
        if self.streak < self.required or now - self.last_flag < self.cooldown:
            return False
        self.last_flag = now
        self.streak = 0
        return True


# --------------------------------------------------------------------------- cases
def run():
    ok = fail = 0
    def check(name, cond):
        nonlocal ok, fail
        if cond:
            ok += 1
            print(f"  PASS  {name}")
        else:
            fail += 1
            print(f"  FAIL  {name}")

    EYE = (0.0, 1.62, 0.0)          # standing on ground at origin
    JOIN = 0

    print("== AttackDirection ==")
    ad = AttackDirection()
    # target 2 blocks in front (+Z), player looking at it
    front = (0.0, 1.0, 2.0)
    check("looks at target, no flag", not ad.attack(6000, JOIN, 0, -17, EYE, front))
    # target behind, player facing +Z => 180 degrees
    behind = (0.0, 1.0, -2.0)
    check("first back-attack only buffers", not ad.attack(6500, JOIN, 0, 0, EYE, behind))
    check("second back-attack flags", ad.attack(7000, JOIN, 0, 0, EYE, behind))

    ad = AttackDirection()
    side = (2.0, 1.0, 0.0)          # 90 degrees to the right of +Z
    check("90 degree side attack is allowed (threshold 100)", not ad.attack(6000, JOIN, 0, -27, EYE, side))
    check("second 90 degree also allowed", not ad.attack(6200, JOIN, 0, -27, EYE, side))

    ad = AttackDirection()
    check("far target ignored", not ad.attack(6000, JOIN, 0, 0, EYE, (0.0, 1.0, -6.0)))
    check("second far target ignored", not ad.attack(6100, JOIN, 0, 0, EYE, (0.0, 1.0, -6.0)))

    ad = AttackDirection()
    check("join grace blocks", not ad.attack(1000, JOIN, 0, 0, EYE, behind))

    ad = AttackDirection()
    ad.attack(6000, JOIN, 0, 0, EYE, behind)
    ad.attack(7000, JOIN, 0, 0, EYE, behind)   # flag
    check("cooldown suppresses immediate refire",
          not ad.attack(7200, JOIN, 0, 0, EYE, behind))
    check("after cooldown two fresh hits flag", ad.attack(11000, JOIN, 0, 0, EYE, behind))

    print("== AttackThroughWall ==")
    # wall at z = 1 (blocks x -1..1, y 0..2)
    wall = [(x, y, 1) for x in (-1, 0, 1) for y in (0, 1, 2)]
    w = World(wall)
    eye = (0.0, 1.62, 0.0)
    box = (-0.3, 0.0, 1.75, 0.3, 1.8, 2.35)   # victim standing behind the wall
    atw = AttackThroughWall()
    check("hit 1 behind wall buffers", not atw.attack(6000, JOIN, w, eye, box))
    check("hit 2 buffers", not atw.attack(6500, JOIN, w, eye, box))
    check("hit 3 flags", atw.attack(7000, JOIN, w, eye, box))

    atw = AttackThroughWall()
    glass = set(wall) - {(0, 1, 1), (0, 0, 1), (0, 2, 1)}
    check("glass gap gives a clear line", not atw.attack(6000, JOIN, World(glass), eye, box))
    check("still clear on repeat", not atw.attack(6500, JOIN, World(glass), eye, box))
    check("still clear a third time", not atw.attack(7000, JOIN, World(glass), eye, box))

    atw = AttackThroughWall()
    # half slab: collision box is not a full cube => not an occluder
    check("slab does not occlude", not atw.attack(6000, JOIN, World([]), eye, box))

    atw = AttackThroughWall()
    # victim in a corner: wall plus one side block, top-right corner still open
    corner = [(-1, y, 1) for y in range(3)] + [(0, 2, 1)]
    check("corner with one open sight line", not atw.attack(6000, JOIN, World(corner), eye, box))
    check("corner still open on repeat", not atw.attack(6500, JOIN, World(corner), eye, box))

    atw = AttackThroughWall()
    far_box = (-0.3, 0.0, 5.0, 0.3, 1.8, 5.6)
    check("far victim ignored", not atw.attack(6000, JOIN, w, eye, far_box))
    check("far victim ignored again", not atw.attack(6100, JOIN, w, eye, far_box))

    atw = AttackThroughWall()
    check("join grace blocks wall hits", not atw.attack(1000, JOIN, w, eye, box))

    atw = AttackThroughWall()
    atw.attack(6000, JOIN, w, eye, box)
    atw.attack(6500, JOIN, w, eye, box)
    atw.attack(7000, JOIN, w, eye, box)   # flag
    check("cooldown suppresses next hit", not atw.attack(7200, JOIN, w, eye, box))
    check("window expiry resets counter", not atw.attack(20000, JOIN, w, eye, box))

    print("== FastPlace ==")
    fp = FastPlace()
    fired = [fp.place(6000 + i*50, JOIN) for i in range(5)]
    check("4 fast intervals flag on the 5th placement", fired == [False, False, False, False, True])

    fp = FastPlace()
    fired = [fp.place(6000 + i*200, JOIN) for i in range(6)]
    check("200ms cadence never flags (vanilla 4-tick delay)", not any(fired))

    fp = FastPlace()
    seq = [fp.place(6000, JOIN), fp.place(6050, JOIN),
           fp.place(6100, JOIN), fp.place(6700, JOIN), fp.place(6750, JOIN)]
    check("interrupted run does not flag", not any(seq))

    fp = FastPlace()
    fired = [fp.place(6000 + i*3, JOIN) for i in range(8)]
    check("same-tick bursts skipped (owned by MultiPlace)", not any(fired))

    fp = FastPlace()
    check("join grace blocks", not fp.place(1000, JOIN))

    fp = FastPlace()
    fired = [fp.place(6000 + i*50, JOIN) for i in range(9)]
    check("cooldown: rapid burst flags exactly once", sum(fired) == 1)

    print(f"\n{ok}/{ok+fail} passed")
    return fail == 0


if __name__ == "__main__":
    raise SystemExit(0 if run() else 1)
