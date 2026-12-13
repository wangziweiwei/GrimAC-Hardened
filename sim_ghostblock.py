#!/usr/bin/env python3
"""同构复刻 GhostBlockYoyo 状态机，验证 Xylitol GrimGhostBlock 命中且正常移动不误报。"""
MIN_DIP=0.05; MAX_DIP=0.15; COORD_TOL=0.01; ROT_TOL=0.01; MAX_WINDOW_MS=300; MIN_SEQ=1
SEEK_A, SEEK_DIP, SEEK_RETURN = 0, 1, 2

class GhostBlockYoyo:
    def __init__(self):
        self.state=SEEK_A; self.base=None; self.base_t=0; self.dip=0
        self.seq=0; self.win=0; self.flags=0
    def on_packet(self, t, pos, yaw, pitch, teleport=False, dup=False, riding=False):
        if teleport or dup or riding:
            self.reset(); return False
        if self.win==0 or t-self.win>=MAX_WINDOW_MS:
            self.win=t; self.seq=0
        same_xz = self.base is not None and abs(pos[0]-self.base[0])<=COORD_TOL and abs(pos[2]-self.base[2])<=COORD_TOL
        same_look = self.base is not None and abs(yaw-self.base[3])<=ROT_TOL and abs(pitch-self.base[4])<=ROT_TOL
        flag=False
        if self.state==SEEK_A:
            self.base=(pos[0],pos[1],pos[2],yaw,pitch); self.base_t=t; self.state=SEEK_DIP
        elif self.state==SEEK_DIP:
            dip=self.base[1]-pos[1]
            if same_xz and same_look and MIN_DIP<=dip<=MAX_DIP and t-self.base_t<=MAX_WINDOW_MS:
                self.dip=dip; self.state=SEEK_RETURN
            else:
                self.base=(pos[0],pos[1],pos[2],yaw,pitch); self.base_t=t
        elif self.state==SEEK_RETURN:
            back = same_xz and same_look and abs(pos[1]-self.base[1])<=COORD_TOL and t-self.base_t<=MAX_WINDOW_MS
            if back:
                self.seq+=1
                if self.seq>=MIN_SEQ:
                    self.flags+=1; flag=True; self.seq=0; self.win=t
            self.base=(pos[0],pos[1],pos[2],yaw,pitch); self.base_t=t; self.state=SEEK_DIP
        return flag
    def reset(self):
        self.state=SEEK_A; self.seq=0; self.win=0

def run(packets):
    c=GhostBlockYoyo(); f=0
    for p in packets:
        if c.on_packet(**p): f+=1
    return f

# 1. Xylitol GrimGhostBlock 三连包
seq=[
  dict(t=0,   pos=(100,64,200), yaw=90.0, pitch=0.0),
  dict(t=20,  pos=(100,63.9,200), yaw=90.0, pitch=0.0),
  dict(t=40,  pos=(100,64,200), yaw=90.0, pitch=0.0),
]
assert run(seq)>=1, "ghostblock yoyo not flagged"
print("OK Xylitol GrimGhostBlock A→A-0.1→A 命中")

# 2. 正常向前走（x 递增、y 不变）
walk=[dict(t=i*50, pos=(100+i*0.3,64,200), yaw=90.0, pitch=0.0) for i in range(10)]
assert run(walk)==0, "walking mis-flagged"
print("OK 正常水平移动不误报")

# 3. 跳跃（y 平滑上升下降，非 A→A-δ→A 同位置）
jump=[dict(t=i*50, pos=(100,64+0.3*min(i,5-i) if i<6 else 64,200), yaw=90.0, pitch=0.0) for i in range(10)]
assert run(jump)==0, "jump mis-flagged"
print("OK 原地跳跃不误报")

# 4. 下沉幅度过大（0.5 格）不算
deep=[
  dict(t=0, pos=(100,64,200), yaw=90.0, pitch=0.0),
  dict(t=20, pos=(100,63.5,200), yaw=90.0, pitch=0.0),
  dict(t=40, pos=(100,64,200), yaw=90.0, pitch=0.0),
]
assert run(deep)==0, "deep dip mis-flagged"
print("OK 超出 dip 范围不误报")

# 5. 旋转不同不算（真玩家转头）
turn=[
  dict(t=0, pos=(100,64,200), yaw=90.0, pitch=0.0),
  dict(t=20, pos=(100,63.9,200), yaw=91.0, pitch=0.0),
  dict(t=40, pos=(100,64,200), yaw=90.0, pitch=0.0),
]
assert run(turn)==0, "rotation change mis-flagged"
print("OK 转头场景不误报")

# 6. 传送后的零位移回弹不算
tp=[
  dict(t=0, pos=(100,64,200), yaw=90.0, pitch=0.0),
  dict(t=20, pos=(100,63.9,200), yaw=90.0, pitch=0.0, teleport=True),
  dict(t=40, pos=(100,64,200), yaw=90.0, pitch=0.0),
]
assert run(tp)==0, "teleport mis-flagged"
print("OK 传送场景不误报")

print("\nALL SIMULATIONS PASSED")
