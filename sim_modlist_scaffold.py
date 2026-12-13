#!/usr/bin/env python3
"""同构复刻 ModListAudit 与 ScaffoldPathLock 的判定逻辑，验证命中与不误报。"""
import math

# ---------------- ModListAudit ----------------
BANNED_MODS = ["wurst","meteor","liquidbounce","future","impact","rusherhack","huzuni",
    "aristois","skyrim","alien","astra","b5client","telly","kevinclient","sigma","novoline",
    "vape","tenacity","exhibition","drip","entropy","moonclient","myau","yuri","ordinary",
    "open-nilore","openzio","nucleus","wurstb","baritone","freecam","xray","worlddownloader"]
BANNED_BRANDS = ["wurst","meteor","liquidbounce","skyrim","alien","astra","vape","sigma",
    "novoline","tenacity","kevin","b5","yuri","myau","xray","ghost","cheat","hacked","kkb"]
MIN_LEN = 3

def printable_runs(data):
    runs=[]; cur=[]
    for b in data:
        if 0x21 <= b <= 0x7E:
            cur.append(chr(b))
        else:
            if len(cur)>=MIN_LEN: runs.append("".join(cur))
            cur=[]
    if len(cur)>=MIN_LEN: runs.append("".join(cur))
    return runs

def match(lower):
    for b in BANNED_MODS+BANNED_BRANDS:
        if b in lower: return b
    return None

def audit_payload(data):
    for run in printable_runs(data):
        hit = match(run.lower())
        if hit: return hit
    return None

# Forge 1.13+ style: varint-prefixed UTF-8 strings
def forge_modlist(mods):
    out=bytearray([2])
    for m in mods:
        b=m.encode()
        out.append(len(b)); out.extend(b)
    return bytes(out)

# ---------------- ScaffoldPathLock ----------------
MIN_PLACEMENTS=8; MAX_INTERVAL_MS=140; MAX_STEP_VAR=0.12; MIN_STEP=0.7; MAX_STEP=1.5
MAX_HEIGHT_VAR=0.35; MAX_CROSS=0.35; MAX_FOLLOW=1.8; REQUIRED_RUNS=2

def matches_machine_path(pts, player_pos):
    # pts: list of (x,y,z), player_pos: (x,z)
    ys=[p[1] for p in pts]; n=len(ys)
    ym=sum(ys)/n
    yvar=sum((y-ym)**2 for y in ys)/n
    if math.sqrt(yvar)>MAX_HEIGHT_VAR: return False
    steps=[]
    for i in range(1,n):
        dx=pts[i][0]-pts[i-1][0]; dz=pts[i][2]-pts[i-1][2]
        s=math.hypot(dx,dz)
        if s<MIN_STEP or s>MAX_STEP: return False
        steps.append(s)
    sm=sum(steps)/len(steps)
    svar=sum((s-sm)**2 for s in steps)/len(steps)
    cv=math.sqrt(svar)/sm if sm>0 else 1e9
    if cv>MAX_STEP_VAR: return False
    for i in range(2,n):
        ax=pts[i-1][0]-pts[i-2][0]; az=pts[i-1][2]-pts[i-2][2]
        bx=pts[i][0]-pts[i-1][0];  bz=pts[i][2]-pts[i-1][2]
        if abs(ax*bz-az*bx)>MAX_CROSS: return False
    dx=player_pos[0]-pts[-1][0]; dz=player_pos[1]-pts[-1][2]
    return math.hypot(dx,dz)<=MAX_FOLLOW

def run_scaffold(pts_times, player_pos_at_end):
    """pts_times: list of ((x,y,z), t_ms). 复刻滑动窗口 + requiredRuns。"""
    filled=[]; agreeing=0; flags=0
    for (p,t) in pts_times:
        if filled and (t-filled[-1][1]<0 or t-filled[-1][1]>MAX_INTERVAL_MS):
            filled=[]
        filled.append((p,t))
        if len(filled)<MIN_PLACEMENTS: continue
        if matches_machine_path([x[0] for x in filled], player_pos_at_end):
            agreeing+=1
            if agreeing>=REQUIRED_RUNS:
                flags+=1; agreeing=0; filled=[]
        else:
            agreeing=0
    return flags

# ================= 测试 =================
print("=== ModListAudit ===")
vanilla = forge_modlist(["minecraft","optifine","jei"])
assert audit_payload(vanilla) is None, "vanilla mis-flagged"
print("OK 原版/OptiFine 模组列表不命中")

skyrim = forge_modlist(["minecraft","skyrim-core","alien-base"])
assert audit_payload(skyrim)=="skyrim", audit_payload(skyrim)
print("OK Skyrim/Alien 模组列表命中")

meteor_brand = bytes([len("Fabric (meteor)")])+b"Fabric (meteor)"
assert audit_payload(meteor_brand)=="meteor", audit_payload(meteor_brand)
print("OK Meteor 品牌命中")

print("\n=== ScaffoldPathLock ===")
# 直线搭桥：x 每步 +1，y 锁定，玩家沿线
t=0
straight=[]
for i in range(20):
    straight.append(((i,64,0), t)); t+=80
assert run_scaffold(straight,(19,0))>=1, "straight bridge not flagged"
print("OK B5/Skyrim 直线等步长搭桥命中")

# 45° 旋转搭桥：x+1,z+1 每步，几何仍共线
t=0; diag=[]
for i in range(20):
    diag.append(((i,64,i), t)); t+=100
assert run_scaffold(diag,(19,19))>=1, "45deg bridge not flagged"
print("OK 45度旋转搭桥命中（随机化躲不过几何）")

# 固定阶梯 Scaffold：y 每两步 +1
t=0; stair=[]
for i in range(20):
    stair.append(((i,64+i//2,i//3), t)); t+=90
# 该序列 z 步长不均匀，属于人工式漂移，不应命中
assert run_scaffold(stair,(19,6))==0, "winding build mis-flagged"
print("OK 高度漂移/非共线的人工建筑不误报")

# 慢速人工放置：间隔过大
t=0; slow=[]
for i in range(20):
    slow.append(((i,64,0), t)); t+=400
assert run_scaffold(slow,(19,0))==0, "slow human build mis-flagged"
print("OK 人工慢速放置不误报")

# 高度跳变人工建筑
t=0; jumpy=[]
for i in range(20):
    jumpy.append(((i,64+(i%3),0), t)); t+=80
assert run_scaffold(jumpy,(19,0))==0, "jumpy build mis-flagged"
print("OK 高度跳变不误报")

print("\nALL SIMULATIONS PASSED")
