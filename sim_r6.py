#!/usr/bin/env python3
"""逻辑仿真：PojavBounceNew Nextgen 三个新检测。
VelocityDigExempt / UseItemRestart / CollisionSpeedBoost
"""

passed = 0
failed = 0


def check(name, got, want):
    global passed, failed
    if got == want:
        passed += 1
        print(f"PASS {name}")
    else:
        failed += 1
        print(f"FAIL {name}: got {got}, want {want}")


class Player:
    def __init__(self, x=0.0, y=64.0, z=0.0):
        self.x, self.y, self.z = x, y, z
        self.lastX, self.lastY, self.lastZ = x, y, z
        self.joinTime = 0
        self.lastDamageTakenMs = -100000
        self.speed = 0.1
        self.gamemode = "SURVIVAL"
        self.vehicle = False
        self.gliding = False
        self.flying = False
        self.climbing = False
        self.inWater = False
        self.teleport = False
        self.dup117 = False
        self.colliding = []


class VelocityDigExempt:
    def __init__(self, p):
        self.p = p
        self.zeroDistSq = 0.0001
        self.syncWindowMs = 150
        self.maxBlockDistance = 3.5
        self.flagCooldownMs = 500
        self.joinGraceMs = 5000
        self.lastZero = None
        self.activePos = None
        self.activeAt = 0
        self.lastFlag = -10**9
        self.flags = 0

    def pos(self, now, x, y, z):
        p = self.p
        if p.teleport or p.dup117 or p.vehicle:
            self.lastZero = None
            self.activePos = None
            return
        dx, dy, dz = x - p.lastX, y - p.lastY, z - p.lastZ
        if dx * dx + dy * dy + dz * dz <= self.zeroDistSq:
            self.lastZero = now
        p.lastX, p.lastY, p.lastZ = x, y, z

    def dig(self, now, action, pos):
        p = self.p
        if p.teleport or p.dup117 or p.vehicle:
            self.lastZero = None
            self.activePos = None
            return
        if action == "START":
            self.activePos = pos
            self.activeAt = now
            return
        if action in ("CANCEL", "FINISH"):
            started = self.activePos == pos and now - self.activeAt <= 60000
            if action == "CANCEL":
                if started:
                    self.activePos = None
                return
            if started:
                self.activePos = None
                return
            if self.lastZero is None or now - self.lastZero > self.syncWindowMs:
                return
            if now - p.joinTime < self.joinGraceMs:
                return
            bx, by, bz = pos[0] + 0.5 - p.x, pos[1] + 0.5 - p.y, pos[2] + 0.5 - p.z
            dsq = bx * bx + by * by + bz * bz
            if dsq > self.maxBlockDistance ** 2:
                return
            if now - self.lastFlag < self.flagCooldownMs:
                return
            self.lastFlag = now
            self.lastZero = None
            self.flags += 1


class UseItemRestart:
    CONTINUOUS = {"BOW", "CROSSBOW", "TRIDENT", "SHIELD", "POTION", "MILK", "HONEY",
                  "GAPPLE", "EGAPPLE", "SPYGLASS", "HORN", "EDIBLE"}

    def __init__(self, p):
        self.p = p
        self.repeatWindowMs = 1000
        self.minGapMs = 20
        self.minRestarts = 3
        self.flagCooldownMs = 2000
        self.joinGraceMs = 5000
        self.active = False
        self.lastUse = 0
        self.restarts = 0
        self.windowStart = 0
        self.lastFlag = -10**9
        self.flags = 0

    def reset(self):
        self.active = False
        self.lastUse = 0
        self.restarts = 0
        self.windowStart = 0

    def use(self, now, item, empty=False, both_together=False):
        p = self.p
        if now - p.joinTime < self.joinGraceMs:
            self.reset()
            return
        if self.active and self.lastUse and now - self.lastUse <= self.repeatWindowMs and now - self.lastUse >= self.minGapMs:
            if self.windowStart == 0 or now - self.windowStart > self.repeatWindowMs:
                self.windowStart = now
                self.restarts = 0
            self.restarts += 1
            if self.restarts >= self.minRestarts and now - self.lastFlag >= self.flagCooldownMs:
                self.lastFlag = now
                self.restarts = 0
                self.windowStart = now
                self.flags += 1
        elif (not self.active) or (not self.lastUse) or (now - self.lastUse > self.repeatWindowMs):
            self.restarts = 0
            self.windowStart = now
        if (not empty) and item in self.CONTINUOUS:
            self.active = True
        self.lastUse = now

    def release(self, now):
        self.reset()

    def slot(self, now):
        self.reset()


class CollisionSpeedBoost:
    SLIPPERY = {"ICE", "PACKED_ICE", "BLUE_ICE", "FROSTED_ICE", "SLIME_BLOCK", "HONEY_BLOCK", "SOUL_SAND", "SOUL_SOIL"}

    def __init__(self, p):
        self.p = p
        self.minSpeed = 0.31
        self.requiredTicks = 8
        self.minColliding = 1
        self.minGapMs = 20
        self.maxGapMs = 120
        self.maxAttrSpeed = 0.135
        self.joinGraceMs = 5000
        self.damageGraceMs = 1500
        self.flagCooldownMs = 2000
        self.hasLast = False
        self.lastX = self.lastZ = 0.0
        self.lastTime = 0
        self.fastTicks = 0
        self.lastFlag = -10**9
        self.flags = 0
        self.below = "STONE"

    def move(self, now, x, z, onGround=True):
        p = self.p
        if not self.hasLast or p.teleport:
            self.hasLast = True
            self.lastX, self.lastZ, self.lastTime = x, z, now
            self.fastTicks = 0
            return
        gap = now - self.lastTime
        dx, dz = x - self.lastX, z - self.lastZ
        self.lastX, self.lastZ, self.lastTime = x, z, now
        if gap < self.minGapMs or gap > self.maxGapMs:
            self.fastTicks = 0
            return
        if (p.gamemode in ("SPECTATOR", "CREATIVE") or p.vehicle or p.gliding or p.flying
                or p.climbing or p.inWater or not onGround or p.speed > self.maxAttrSpeed):
            self.fastTicks = 0
            return
        if now - p.joinTime < self.joinGraceMs or now - p.lastDamageTakenMs <= self.damageGraceMs:
            self.fastTicks = 0
            return
        coll = max(p.colliding) if p.colliding else 0
        if coll < self.minColliding:
            self.fastTicks = 0
            return
        if self.below in self.SLIPPERY:
            self.fastTicks = 0
            return
        horizontal = (dx * dx + dz * dz) ** 0.5
        if horizontal > self.minSpeed:
            self.fastTicks += 1
        else:
            self.fastTicks = 0
            return
        if self.fastTicks >= self.requiredTicks and now - self.lastFlag >= self.flagCooldownMs:
            self.lastFlag = now
            self.flags += 1
            self.fastTicks = 0


# ---------------- VelocityDigExempt ----------------
p = Player(); p.joinTime = 0
c = VelocityDigExempt(p)
t = 6000
# VelocityGrim2344 alternativeBypass=true: 4 identical PosRot + STOP at feet block
for _ in range(4):
    t += 1; c.pos(t, 0.0, 64.0, 0.0)
t += 1; c.dig(t, "FINISH", (0, 64, 0))
check("Grim2344 alt=4 flags", c.flags, 1)

p = Player(); c = VelocityDigExempt(p); t = 6000
# alternativeBypass=false: single PosRot + STOP
t += 1; c.pos(t, 0.0, 64.0, 0.0)
t += 1; c.dig(t, "FINISH", (0, 64, 0))
check("Grim2344 alt=1 flags", c.flags, 1)

p = Player(); c = VelocityDigExempt(p); t = 6000
# Hachimi GrimPacket: PosRot + STOP on adjacent solid block within reach
c.pos(t, 0.0, 64.0, 0.0)
t += 1; c.dig(t, "FINISH", (1, 63, 0))
check("Hachimi adjacent finish flags", c.flags, 1)

p = Player(); c = VelocityDigExempt(p); t = 6000
# vanilla: START then FINISH same block 100ms later
c.dig(t, "START", (0, 63, 0))
t += 100; c.dig(t, "FINISH", (0, 63, 0))
check("vanilla start-finish no flag", c.flags, 0)

p = Player(); c = VelocityDigExempt(p); t = 6000
# FINISH without START but no zero-distance position packet
c.dig(t, "FINISH", (0, 63, 0))
check("finish without zero-dist no flag", c.flags, 0)

p = Player(); c = VelocityDigExempt(p); t = 6000
# zero-dist position then finish far away block
c.pos(t, 0.0, 64.0, 0.0)
c.dig(t + 1, "FINISH", (10, 60, 10))
check("finish far block no flag", c.flags, 0)

p = Player(); c = VelocityDigExempt(p); t = 6000
# teleport resets zero-dist tracking
c.pos(t, 0.0, 64.0, 0.0)
p.teleport = True
t += 1; c.pos(t, 5.0, 64.0, 5.0)
t += 1; c.dig(t, "FINISH", (0, 63, 0))
check("teleport resets no flag", c.flags, 0)

p = Player(); c = VelocityDigExempt(p); p.vehicle = True; t = 6000
c.pos(t, 0.0, 64.0, 0.0)
t += 1; c.dig(t, "FINISH", (0, 64, 0))
check("vehicle ignored", c.flags, 0)

p = Player(); c = VelocityDigExempt(p); t = 1000
c.pos(t, 0.0, 64.0, 0.0)
c.dig(t + 1, "FINISH", (0, 64, 0))
check("join grace ignored", c.flags, 0)

p = Player(); c = VelocityDigExempt(p); t = 6000
c.pos(t, 0.0, 64.0, 0.0)
c.dig(t + 1, "FINISH", (0, 64, 0))
t += 200
c.pos(t, 0.0, 64.0, 0.0)
c.dig(t + 1, "FINISH", (0, 64, 0))
check("cooldown limits repeated flags", c.flags, 1)

p = Player(); c = VelocityDigExempt(p); t = 6000
c.dig(t, "START", (0, 63, 0))
t += 10; c.pos(t, 0.0, 64.0, 0.0)
t += 1; c.dig(t, "FINISH", (2, 63, 0))
check("finish different block after start flags", c.flags, 1)

p = Player(); c = VelocityDigExempt(p); t = 6000
c.dig(t, "START", (0, 63, 0))
t += 50; c.dig(t, "CANCEL", (0, 63, 0))
t += 10; c.pos(t, 0.0, 64.0, 0.0)
t += 1; c.dig(t, "FINISH", (0, 63, 0))
check("finish after cancel without start flags", c.flags, 1)

p = Player(); c = VelocityDigExempt(p); t = 6000
# zero-dist too old (200ms > 150ms)
c.pos(t, 0.0, 64.0, 0.0)
t += 200; c.dig(t, "FINISH", (0, 64, 0))
check("stale zero-dist no flag", c.flags, 0)

# ---------------- UseItemRestart ----------------
p = Player(); p.joinTime = 0
c = UseItemRestart(p); t = 6000
c.use(t, "GAPPLE")
for i in range(4):
    t += 50; c.use(t, "GAPPLE")
check("Grim2371 repeat flags", c.flags, 1)

p = Player(); c = UseItemRestart(p); t = 6000
c.use(t, "BOW")
for i in range(4):
    t += 50; c.use(t, "BOW", empty=True)
check("Grim2360 offhand repeat flags", c.flags, 1)

p = Player(); c = UseItemRestart(p); t = 10000
c.use(t, "GAPPLE")
check("single vanilla use no flag", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
for i in range(5):
    c.use(t, "GAPPLE")
    t += 100
    c.release(t)
    t += 400
check("release before each use no flag", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
c.use(t, "GAPPLE")
t += 2; c.use(t, "GAPPLE")
check("same-tick hand pair ignored", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
for i in range(6):
    c.use(t, "SNOWBALL")
    t += 100
check("instant item spam no flag", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
c.use(t, "GAPPLE")
for i in range(4):
    t += 50
    c.slot(t)
    c.use(t, "GAPPLE")
check("slot change resets no flag", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 1000
c.use(t, "GAPPLE")
for i in range(5):
    t += 50; c.use(t, "GAPPLE")
check("join grace ignored", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
c.use(t, "GAPPLE")
for i in range(8):
    t += 50; c.use(t, "GAPPLE")
check("cooldown limits flags", c.flags, 1)

p = Player(); c = UseItemRestart(p); t = 10000
c.use(t, "GAPPLE")
for i in range(4):
    t += 1200; c.use(t, "GAPPLE")
check("slow uses outside window no flag", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
for i in range(4):
    c.use(t, "GAPPLE")
    t += 10
check("gap below min-gap ignored", c.flags, 0)

p = Player(); c = UseItemRestart(p); t = 10000
c.use(t, "GAPPLE")
t += 50; c.use(t, "GAPPLE")
t += 50; c.use(t, "GAPPLE")
t += 50; c.use(t, "GAPPLE")
check("3 restarts needed", c.flags, 1)

# ---------------- CollisionSpeedBoost ----------------
def run_ticks(p, c, n, speed, dt=50, start_t=10000, start_x=0.0):
    t = start_t
    x = start_x
    for _ in range(n):
        x += speed
        t += dt
        c.move(t, x, 0.0)
    return t, x


p = Player(); p.joinTime = 0; p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36)
check("GrimCollide boost flags", c.flags, 1)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.2873)
check("vanilla sprint no flag", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.45)
check("2-entity boost flags", c.flags, 1)

p = Player(); p.speed = 0.169; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 12, 0.42)
check("speed potion ignored", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [0]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 12, 0.36)
check("no colliding entity no flag", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p); c.below = "ICE"
run_ticks(p, c, 12, 0.42)
check("ice surface ignored", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]; p.lastDamageTakenMs = 9500
c = CollisionSpeedBoost(p)
run_ticks(p, c, 12, 0.40)
check("recent damage ignored", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
t = 10000; x = 0.0
for _ in range(12):
    x += 0.36; t += 50; c.move(t, x, 0.0, onGround=False)
check("airborne ignored", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
t, x = run_ticks(p, c, 6, 0.36)
t, x = run_ticks(p, c, 1, 0.20, start_t=t, start_x=x)
t, x = run_ticks(p, c, 7, 0.36, start_t=t, start_x=x)
check("interrupted run not flagged", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36, dt=200)
check("large packet gap no flag", c.flags, 0)

p = Player(); p.joinTime = 0; p.speed = 0.13; p.colliding = [1]; p.gamemode = "CREATIVE"
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36)
check("creative ignored", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]; p.vehicle = True
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36)
check("vehicle ignored", c.flags, 0)

p = Player(); p.speed = 0.13; p.colliding = [1]; p.inWater = True
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36)
check("water ignored", c.flags, 0)

p = Player(); p.joinTime = 0; p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36, start_t=4000)
check("join grace ignored", c.flags, 0)

p = Player(); p.joinTime = 0; p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 20, 0.36)
check("cooldown limits flags", c.flags, 1)

p = Player(); p.speed = 0.13; p.colliding = [0, 1, 0]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 10, 0.36)
check("colliding within 3-tick window flags", c.flags, 1)

p = Player(); p.speed = 0.13; p.colliding = [1]
c = CollisionSpeedBoost(p)
run_ticks(p, c, 9, 0.36)
check("exactly 8 deltas flags", c.flags, 1)

print(f"\n{passed}/{passed+failed} passed")
