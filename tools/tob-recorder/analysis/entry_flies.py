import json,sys,collections
ME='TM 19'
L=[json.loads(l) for l in open(sys.argv[1])]
L=[l for l in L if l['type']=='tick' and l['t']>=580]
STALL={1061:3,1062:3,1074:2,728:7}
info={}
casts={}
for l in L:
  t=l['t'];me=[p for p in l['players'] if p['name']==ME];b=[n for n in l['npcs'] if n.get('id')==10812]
  fl=sum(1 for e in l['ev'] if e['e']=='projectile' and e['id']==1568 and e.get('tgt',{}).get('p')==ME)
  hs=[e['amt'] for e in l['ev'] if e['e']=='hitsplat' and e['actor'].get('p')==ME]
  stun=any(e['e']=='chat' and 'stunned' in e['msg'] for e in l['ev'])
  for e in l['ev']:
    if e['e']=='spotanim' and e['actor'].get('p')==ME:
      for sp in e['spots']:
        if sp[0] in STALL: casts[t]=STALL[sp[0]]
  d=None
  if me and b and b[0].get('pos'):
    px,py=me[0]['pos'][:2];bx,by=b[0]['pos'][:2]
    dx=0 if bx<=px<=bx+4 else min(abs(px-bx),abs(px-bx-4)); dy=0 if by<=py<=by+4 else min(abs(py-by),abs(py-by-4))
    d=max(dx,dy)
  info[t]=dict(fl=fl,hs=hs,stun=stun,d=d,pose=b[0].get('pose') if b else None,dead=not me)
held=set()
for C,lk in casts.items():
  for k in range(C,C+lk+1): held.add(k)
c=collections.Counter()
for t in sorted(info):
  if t in held or t-1 not in info: continue
  i=info[t];p=info[t-1]
  if i['stun'] or i['dead']: continue
  c[(p['fl']>0, len(i['hs'])>0, p['d'], p['pose'])]+=1
for k,v in sorted(c.items(),key=lambda x:(str(x[0][3]),x[0][2] if x[0][2] is not None else -1,x[0][0],x[0][1])): print(k,v)
