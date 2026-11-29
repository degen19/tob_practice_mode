# tfit.py <ids...>: tile-fired boss projectiles; which distance (from the boss's box or from the start tile) gives
# flight == a + b*D most often.
import json,glob,collections,sys
ids=set(map(int,sys.argv[1:])); src=__import__('os').environ['REC']; rows=[]
for f in sorted(glob.glob(src+'/*.jsonl')):
    size={}; npcs=[]
    for line in open(f):
        o=json.loads(line)
        if o.get('type')!='tick': continue
        for e in o.get('ev',[]):
            if e['e']=='npc_info': size[e['i']]=e.get('size',1)
            if e['e']!='projectile' or e['id'] not in ids or not e.get('to'): continue
            boss=max(npcs,key=lambda n:size.get(n['i'],1),default=None)
            if not boss: continue
            rows.append((e['id'],boss['pos'][:2]+[size.get(boss['i'],1)],e['from'][:2],e['to'][:2],e['end']-e['start']))
        npcs=o.get('npcs',[])
ch=lambda x,y:max(abs(x[0]-y[0]),abs(x[1]-y[1]))
def edge(a,t):
    dx=max(0,t[0]-(a[0]+a[2]-1),a[0]-t[0]); dz=max(0,t[1]-(a[1]+a[2]-1),a[1]-t[1]); return max(dx,dz)
defs={'from->to':lambda r:ch(r[2],r[3]),'bossSW->to':lambda r:ch(r[1],r[3]),'bossEdge->to':lambda r:edge(r[1],r[3]),
 'bossCenter->to':lambda r:ch([r[1][0]+r[1][2]//2,r[1][1]+r[1][2]//2],r[3])}
for pid in sorted(ids):
    R=[r for r in rows if r[0]==pid]
    res=[]
    for name,fn in defs.items():
        best=max(((a,b,sum(1 for r in R if abs(r[4]-(a+b*fn(r)))<=1)) for a in range(-30,200,1) for b in (0,3,4,5,6,8,10,15,20,30)),key=lambda x:x[2])
        res.append((best[2]/max(1,len(R)),name,best[0],best[1]))
    res.sort(reverse=True)
    print(pid,len(R),' | '.join(f"{n}: {a}+{b}*D {s:.2f}" for s,n,a,b in res[:2]))
