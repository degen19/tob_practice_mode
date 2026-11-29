# dfit.py <ids...>: which distance definition makes flight == a + b*D for the most projectiles
import json,glob,collections,sys
ids=set(map(int,sys.argv[1:])); src=__import__('os').environ['REC']
rows=[]
for f in sorted(glob.glob(src+'/*.jsonl')):
    size={}; pos={}; pp={}
    for line in open(f):
        o=json.loads(line)
        if o.get('type')!='tick': continue
        for e in o.get('ev',[]):
            if e['e']=='npc_info': size[e['i']]=e.get('size',1)
            if e['e']!='projectile' or e['id'] not in ids: continue
            s,t=e.get('srcOn') or {},e.get('tgt') or {}
            def g(a):
                if 'n' in a and a['n'] in pos: return pos[a['n']][:2]+[size.get(a['n'],1)]
                if 'p' in a and a['p'] in pp: return pp[a['p']][:2]+[1]
            a,b=g(s),g(t)
            if not a or not b: continue
            rows.append((e['id'],a,b,e['from'][:2],(e.get('to') or e['from'])[:2],e['end']-e['start']))
        pos={n['i']:n['pos'] for n in o.get('npcs',[])}; pp={p['name']:p['pos'] for p in o.get('players',[])}
ch=lambda x,y:max(abs(x[0]-y[0]),abs(x[1]-y[1]))
def edge(a,b):
    dx=max(0,b[0]-(a[0]+a[2]-1),a[0]-(b[0]+b[2]-1)); dz=max(0,b[1]-(a[1]+a[2]-1),a[1]-(b[1]+b[2]-1)); return max(dx,dz)
defs={'edge':lambda r:edge(r[1],r[2]),'sw':lambda r:ch(r[1],r[2]),
 'center':lambda r:ch([r[1][0]+r[1][2]//2,r[1][1]+r[1][2]//2],[r[2][0]+r[2][2]//2,r[2][1]+r[2][2]//2]),
 'raw':lambda r:ch(r[3],r[4]),'from_srcpos_to_raw':lambda r:ch(r[1],r[4]),'edge+size-1':lambda r:edge(r[1],r[2])+r[2][2]-1}
for pid in sorted(ids):
    R=[r for r in rows if r[0]==pid]
    for name,fn in defs.items():
        best=max(((a,b,sum(1 for r in R if r[5]==a+b*fn(r))) for a in range(0,80,5) for b in (3,4,5,6,10,15)),key=lambda x:x[2])
        print(pid,len(R),name,'flight = %d + %d*D'%best[:2],'hits %.2f'%(best[2]/max(1,len(R))))
