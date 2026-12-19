import json,sys,collections
ME='TM 19'
L=[json.loads(l) for l in open(sys.argv[1])]
L=[l for l in L if l['type']=='tick' and l['t']>=580]
T={l['t']:l for l in L}
STALL={1061:('HUMID',3),1062:('SBS',3),1074:('KIT',2),728:('CONTACT',7)}
fly=collections.Counter();hits=collections.defaultdict(list);proc=set();hp={};casts={};stun=set();neck={};dead=set();prot={}
for l in L:
  t=l['t'];hp[t]=l['self'].get('hp');prot[t]=l['self'].get('prayers')
  me=[p for p in l['players'] if p['name']==ME]
  neck[t]=me[0]['eq'][2] if me and len(me[0].get('eq',[]))>2 else None
  for e in l['ev']:
    if e['e']=='projectile' and e['id']==1568 and e.get('tgt',{}).get('p')==ME: fly[t]+=1
    if e['e']=='hitsplat' and e['actor'].get('p')==ME: hits[t].append(e['amt'])
    if e['e']=='chat' and 'phoenix necklace heals' in e['msg']: proc.add(t)
    if e['e']=='chat' and 'stunned' in e['msg']: stun.add(t)
    if e['e']=='death' and e['actor'].get('p')==ME: dead.add(t)
    if e['e']=='spotanim' and e['actor'].get('p')==ME:
      for sp in e['spots']:
        if sp[0] in STALL: casts.setdefault(t,STALL[sp[0]])
# baseline: outside stalls, fly at k -> hits at k+1
held=set()
for C,(s,lk) in casts.items():
  for k in range(C,C+lk+1): held.add(k)
a=collections.Counter()
for t in sorted(fly):
  if t+1 in held or t in held or t+1 in stun or t+1 in dead: continue
  a[(fly[t],len(hits.get(t+1,[])))]+=1
print('baseline fly(k) -> hitsplats(k+1) outside stalls:',sorted(a.items()))
print('C spell | flies fired C-1..C+lk-2 (land in lock) | hits C..C+lk-1 | hits at C+lk | proc@C+lk | hp C-1 / C+lk | neck@C+lk-1 | stun')
for C in sorted(casts):
  s,lk=casts[C]
  fl=[fly.get(k,0) for k in range(C-1,C+lk)]
  inlock=[hits.get(k,[]) for k in range(C,C+lk)]
  rel=hits.get(C+lk,[])
  print(C,s,'fly',fl,'hitsInLock',inlock,'release',rel,'proc' if C+lk in proc else '-', 'procAt',[k-C for k in proc if C-1<=k<=C+lk+1],'hp',hp.get(C-1),hp.get(C+lk-1),hp.get(C+lk),'neck',neck.get(C+lk-1),'stun' if C+lk in stun else '', 'next',hits.get(C+lk+1,[]))
print('--- proc cases: fly fired at C+lk (lands C+lk+1) and hits at C+lk+1; non-proc same')
for C in sorted(casts):
  s,lk=casts[C]; R=C+lk
  print(C, 'proc' if R in proc else 'noproc', 'flyAtRelease',fly.get(R,0),'hitsNext',hits.get(R+1,[]),'flyNext',fly.get(R+1,0),'hitsNext2',hits.get(R+2,[]))
# all procs anywhere
print('all procs:',sorted(proc))
for p in sorted(proc):
  print(p,'hp before',hp.get(p-1),'hits',hits.get(p,[]),'hp after',hp.get(p),'fly at p',fly.get(p,0),'hits p+1',hits.get(p+1,[]),'in stall release' if any(p==C+casts[C][1] for C in casts) else '')
