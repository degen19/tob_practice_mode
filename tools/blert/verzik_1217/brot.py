import os
import json,glob,collections
N={18:'A',19:'M',20:'R',21:'G',22:'W',23:'Y',24:'B'}
seqs=collections.Counter(); gaps=collections.Counter()
for s in (2,3,4,5):
  for f in glob.glob(os.path.join(os.environ.get('BLERT_VERZIK','data/verzik'),str(s),'*.json')):
    ev=json.load(open(f))
    atk=[(e['tick'],e['npcAttack']['attack']) for e in ev if e['type']==10 and e['npc']['id']==8374]
    seqs[''.join(N.get(a,'?') for _,a in atk)[:24]]+=1
    for (t0,a0),(t1,a1) in zip(atk,atk[1:]): gaps[(N.get(a0),t1-t0)]+=1
for k,v in seqs.most_common(8): print(v,k)
for k,v in sorted(gaps.items(),key=lambda x:(str(x[0][0]),x[0][1])): 
    if v>2: print(k,v)
