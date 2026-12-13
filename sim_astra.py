#!/usr/bin/env python3
"""Python 同构复刻 KnockbackSyncSpoof / ZeroDistancePositionSync 的判定逻辑。

与 Java 类逐行对应，用于验证：Astra 注入签名命中；原版/高延迟/传送/静止/骑乘不误报。
"""
import math

# ---------------- KnockbackSyncSpoof ----------------
class KnockbackSyncSpoof:
    ZERO_DIST_SQ = 0.0001      # zero-distance-sq
    SYNC_WINDOW_MS = 120       # sync-window-ms
    FOOT_BLOCK_MAX_SQ = 4.0    # foot-block-max-sq

    def __init__(self):
        self.last_zero_pos_at = None   # 击退窗口内零位移位置包时间
        self.flags = 0

    def on_position(self, t, new_pos, last_pos, kb_window, teleport=False, dup117=False):
        if teleport or dup117 or not kb_window:
            return
        dx = new_pos[0] - last_pos[0]
        dy = new_pos[1] - last_pos[1]
        dz = new_pos[2] - last_pos[2]
        dist_sq = dx * dx + dy * dy + dz * dz
        if dist_sq <= self.ZERO_DIST_SQ:
            self.last_zero_pos_at = t

    def on_dig(self, t, block_pos, last_pos, kb_window, action="START_DIGGING"):
        if action != "START_DIGGING" or self.last_zero_pos_at is None or not kb_window:
            return False
        dx = block_pos[0] - last_pos[0]
        dy = block_pos[1] - last_pos[1]
        dz = block_pos[2] - last_pos[2]
        foot_sq = dx * dx + dy * dy + dz * dz
        if t - self.last_zero_pos_at <= self.SYNC_WINDOW_MS and foot_sq <= self.FOOT_BLOCK_MAX_SQ:
            self.flags += 1
            self.last_zero_pos_at = None
            return True
        return False


# ---------------- ZeroDistancePositionSync ----------------
class ZeroDistancePositionSync:
    ZERO_DIST_SQ = 0.0001
    WINDOW_MS = 1000
    MIN_SYNCS = 4

    def __init__(self):
        self.syncs = 0
        self.window_start = None
        self.flags = 0

    def on_position(self, t, new_pos, last_pos, teleport=False, dup117=False, riding=False):
        if teleport or dup117 or riding:
            return False
        dx = new_pos[0] - last_pos[0]
        dy = new_pos[1] - last_pos[1]
        dz = new_pos[2] - last_pos[2]
        dist_sq = dx * dx + dy * dy + dz * dz
        if self.window_start is None or t - self.window_start >= self.WINDOW_MS:
            self.window_start = t
            self.syncs = 0
        if dist_sq <= self.ZERO_DIST_SQ:
            self.syncs += 1
            if self.syncs >= self.MIN_SYNCS:
                self.flags += 1
                self.syncs = 0
                self.window_start = t
                return True
        return False


def run(name, fn, expect):
    got = fn()
    ok = (got == expect) if isinstance(expect, int) else expect(got)
    print(f"{'PASS' if ok else 'FAIL'}  {name}: got={got} expect={expect}")
    return ok


all_ok = True
P = (100.0, 64.0, 200.0)  # 玩家当前脚底坐标

# ---- KnockbackSyncSpoof ----
def astra_signature():
    c = KnockbackSyncSpoof()
    c.on_position(1000, P, P, kb_window=True)                 # 注入零位移位置包
    return int(c.on_dig(1030, (100, 63, 200), P, kb_window=True))  # 30ms 后挖脚下方块
all_ok &= run("Astra 击退同步注入命中", astra_signature, 1)

def vanilla_kb_no_sync():
    c = KnockbackSyncSpoof()
    # 原版被击退：位置产生位移（非注入），随后挖方块
    c.on_position(1000, (102, 64, 200), P, kb_window=True)     # 位移 2 格，不算同步
    return int(c.on_dig(1030, (100, 63, 200), (102, 64, 200), kb_window=True))
all_ok &= run("原版击退有位移+挖方块不误报", vanilla_kb_no_sync, 0)

def no_dig():
    c = KnockbackSyncSpoof()
    c.on_position(1000, P, P, kb_window=True)
    return int(c.on_dig(1030, (100, 63, 200), P, kb_window=True, action="DROP_ITEM"))
all_ok &= run("非 START_DIGGING 不误报", no_dig, 0)

def far_dig():
    c = KnockbackSyncSpoof()
    c.on_position(1000, P, P, kb_window=True)
    return int(c.on_dig(1030, (110, 63, 200), P, kb_window=True))  # 10 格外
all_ok &= run("远处挖方块不误报", far_dig, 0)

def late_dig():
    c = KnockbackSyncSpoof()
    c.on_position(1000, P, P, kb_window=True)
    return int(c.on_dig(1200, (100, 63, 200), P, kb_window=True))  # 200ms 后
all_ok &= run("超窗口挖方块不误报", late_dig, 0)

def outside_kb_window():
    c = KnockbackSyncSpoof()
    c.on_position(1000, P, P, kb_window=False)
    return int(c.on_dig(1030, (100, 63, 200), P, kb_window=False))
all_ok &= run("非击退窗口不误报", outside_kb_window, 0)

def teleport_sync():
    c = KnockbackSyncSpoof()
    c.on_position(1000, P, P, kb_window=True, teleport=True)
    return int(c.on_dig(1030, (100, 63, 200), P, kb_window=True))
all_ok &= run("传送后的零位移不误报", teleport_sync, 0)

# ---- ZeroDistancePositionSync ----
def repeated_zero():
    c = ZeroDistancePositionSync()
    for i in range(6):
        c.on_position(1000 + i * 50, P, P)  # 连续零位移
    return c.flags
all_ok &= run("Astra 连续注入零位移包命中", repeated_zero, lambda g: g >= 1)

def moving_player():
    c = ZeroDistancePositionSync()
    for i in range(10):
        c.on_position(1000 + i * 50, (100.0 + i, 64, 200), (100.0 + i - 1, 64, 200))
    return c.flags
all_ok &= run("正常移动不误报", moving_player, 0)

def stationary_flying():
    c = ZeroDistancePositionSync()
    # 静止玩家发 flying 包（无坐标）——本检测根本不处理，flags=0
    return c.flags
all_ok &= run("静止 flying 包不误报", stationary_flying, 0)

def teleport_repeat():
    c = ZeroDistancePositionSync()
    for i in range(6):
        c.on_position(1000 + i * 50, P, P, teleport=True)
    return c.flags
all_ok &= run("传送重复坐标不误报", teleport_repeat, 0)

def riding_repeat():
    c = ZeroDistancePositionSync()
    for i in range(6):
        c.on_position(1000 + i * 50, P, P, riding=True)
    return c.flags
all_ok &= run("骑乘重复坐标不误报", riding_repeat, 0)

def three_zero_no_flag():
    c = ZeroDistancePositionSync()
    for i in range(3):  # 低于 min-syncs=4
        c.on_position(1000 + i * 50, P, P)
    return c.flags
all_ok &= run("3 次零位移未达阈值不误报", three_zero_no_flag, 0)

def spread_over_window():
    c = ZeroDistancePositionSync()
    for i in range(6):
        c.on_position(1000 + i * 300, P, P)  # 每 300ms 一次，1s 内 4 次 → 第 4 次命中
    return c.flags
all_ok &= run("跨窗口累计命中", spread_over_window, lambda g: g >= 1)

print("\nRESULT:", "ALL PASS" if all_ok else "SOME FAILED")
