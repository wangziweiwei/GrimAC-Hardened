#!/usr/bin/env python3
"""Isomorphic simulation of the two Skyrim-targeted checks.

PositionSpike  -> badpackets/PositionSpike.java
TransactionStarve -> misc/TransactionStarve.java
"""

import sys


def check(name, cond, detail=""):
    print(("PASS  " if cond else "FAIL  ") + name + (("  <- " + detail) if detail and not cond else ""))
    return cond


class Spike:
    def __init__(self, min_blocks=1000.0, grace_ms=5000, join_ms=0):
        self.min_blocks = min_blocks
        self.grace_ms = grace_ms
        self.join_ms = join_ms
        self.px = self.pz = 0.0
        self.has = False
        self.flags = 0

    def packet(self, t, x, z, teleport=False):
        if t - self.join_ms < self.grace_ms:
            self.has = False
            return
        if teleport:
            self.has = False
            return
        if self.has and ((x - self.px) ** 2 + (z - self.pz) ** 2) ** 0.5 >= self.min_blocks:
            self.flags += 1
            self.px, self.pz = x, z
            return
        self.px, self.pz, self.has = x, z, True


class Starve:
    def __init__(self, min_age=800, min_moves=12, grace_ms=5000, join_ms=0):
        self.min_age = min_age
        self.min_moves = min_moves
        self.grace_ms = grace_ms
        self.join_ms = join_ms
        self.tracking = False
        self.tracked = None
        self.moves = 0
        self.flags = 0
        self.outstanding = {}   # id -> sent ms
        self.reply_times = []

    def send_transaction(self, t, tid):
        self.outstanding[tid] = t

    def transaction_reply(self, t, tid=None):
        self.reply_times.append(t)
        self.tracking = False
        self.moves = 0
        if tid is not None:
            self.outstanding.pop(tid, None)

    def movement(self, t):
        if t - self.join_ms < self.grace_ms:
            self.tracking = False
            self.moves = 0
            return
        if not self.outstanding:
            self.tracking = False
            self.moves = 0
            return
        oldest_id, sent = min(self.outstanding.items(), key=lambda kv: kv[1])
        if not self.tracking or oldest_id != self.tracked:
            self.tracked = oldest_id
            self.moves = 0
            self.tracking = True
        age = t - sent
        if age < self.min_age:
            self.moves = 0
            return
        self.moves += 1
        if self.moves >= self.min_moves:
            self.moves = 0
            self.tracking = False
            self.flags += 1


def main():
    ok = True

    # ---------- PositionSpike ----------
    s = Spike()
    x = 0.0
    for i in range(100):          # sprint 0.28/tick
        x += 0.28
        s.packet(i * 50, x, 0.0)
    ok &= check("A 正常疾跑 100 tick：0 次", s.flags == 0)

    s = Spike()
    x = 100.0
    for i in range(60):           # creative flight 10/tick
        x += 10
        s.packet(i * 50, x, 0.0)
    ok &= check("B 创造飞行 10 格/tick：0 次", s.flags == 0)

    s = Spike()
    x = 0.0
    for i in range(40):           # elytra 30/tick
        x += 30
        s.packet(i * 50, x, 0.0)
    ok &= check("C 鞘翅 30 格/tick：0 次", s.flags == 0)

    s = Spike()
    s.packet(10_000, 0, 0)
    s.packet(10_050, 5000, 5000, teleport=True)   # server S08 + new pos
    s.packet(10_100, 5000, 5000)
    ok &= check("D 服务器传送 5000 格：0 次", s.flags == 0)

    s = Spike()
    s.packet(2_000, 0, 0)         # inside join grace
    s.packet(2_050, 10_000, 0)
    ok &= check("E 进服保护期内大跳：0 次", s.flags == 0)

    s = Spike()
    s.packet(10_000, 0, 0)
    s.packet(10_050, 10_000, 0)   # Skyrim Stuck
    ok &= check("F Stuck C04 x+10000：1 次", s.flags == 1, str(s.flags))

    s = Spike()
    s.packet(10_000, 0, 0)
    s.packet(10_050, 900, 0)      # 900 < 1000
    ok &= check("G 900 格（低于阈值）：0 次", s.flags == 0)

    # ---------- TransactionStarve ----------
    s = Starve(join_ms=-20_000)
    s.send_transaction(1000, -1)
    for i in range(40):
        t = 1000 + i * 50
        if i == 1:
            s.transaction_reply(t, -1)   # 50ms RTT
        s.movement(t)
    ok &= check("H 原版 50ms 回执：0 次", s.flags == 0)

    s = Starve(join_ms=-20_000)
    s.send_transaction(1000, -1)
    for i in range(40):
        t = 1000 + i * 50
        if i == 8:
            s.transaction_reply(t, -1)   # 400ms RTT
        s.movement(t)
    ok &= check("I 400ms 高延迟玩家：0 次", s.flags == 0)

    s = Starve(join_ms=-20_000)
    s.send_transaction(1000, -1)
    for i in range(60):
        s.movement(1000 + i * 50)        # 从不回执
    ok &= check("J Skyrim Stuck 取消 C0F：至少 1 次", s.flags >= 1, str(s.flags))

    s = Starve(join_ms=-20_000)
    s.send_transaction(1000, -1)
    for i in range(60):
        t = 1000 + i * 50
        if i == 20:
            s.transaction_reply(t, -1)   # 1s 后才回执，但仍是回执
        s.movement(t)
    ok &= check("K 1s 才回执（仍会回执）：0 次", s.flags == 0, str(s.flags))

    s = Starve(join_ms=-20_000)
    s.send_transaction(1000, -1)
    for i in range(3):
        s.movement(1000 + i * 50)        # 随后整条连接静默
    ok &= check("L 真卡顿（移动也停）：0 次", s.flags == 0)

    s = Starve(join_ms=0)
    s.send_transaction(1000, -1)
    for i in range(60):
        s.movement(1000 + i * 50)
    # join_ms=0 表示玩家已在线很久；进服保护期单独测
    s2 = Starve(join_ms=900)
    s2.send_transaction(1000, -1)
    for i in range(40):
        s2.movement(1000 + i * 50)
    ok &= check("M 进服 5s 内不回执：0 次", s2.flags == 0, str(s2.flags))

    s = Starve(join_ms=-20_000)
    s.send_transaction(1000, 77)         # 插件事务（正 id 不会进队列，这里模拟未被追踪）
    s.outstanding.clear()
    for i in range(60):
        s.movement(1000 + i * 50)
    ok &= check("N 无未确认事务：0 次", s.flags == 0)

    print()
    print("RESULT:", "ALL PASS" if ok else "SOME FAILED")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
