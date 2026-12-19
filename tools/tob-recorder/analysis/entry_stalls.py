import json,sys,collections
STALL={1061:('HUMID',3),1062:('SBS',3),1074:('KIT',2),728:('CONTACT',7)}
ME='TM 19'
def load(p):
  return [json.loads(l) for l in open(p)]
def room_of(l):
  ids={n.get('id') for n in l.get('npcs',[])}
  if ids & {10812,8359,10813}: return 'Bloat'
  if ids & set(range(10814,10820))|set(range(8360,8366)): return 'Maiden'
  return None
def ctype(e):
  a=e['action']; o=e['option']
  if a=='WALK': return 'walk'
  if a.startswith('NPC_') and o=='Attack': return 'red:'+('boss' if 'Maiden' in e['target'] or 'Bloat' in e['target'] or 'Pestilent' in e['target'] else 'crab' if 'Nylocas' in e['target'] or 'Matomenos' in e['target'] else e['target'][-12:])
  if a.startswith('GAME_OBJECT'): return 'loc:'+o
  if a.startswith('NPC_'): return 'npc:'+o
  if a=='WIDGET_TARGET_ON_NPC': return 'spell_npc'
  return None
def main(path):
  L=[l for l in load(path) if l['type']=='tick']
  T={l['t']:l for l in L}
  pos={};dest={};room={};clicks=collections.defaultdict(list);anims=collections.defaultdict(list);casts=[];hits=collections.defaultdict(list);pose={}
  for l in L:
    t=l['t']; me=[p for p in l['players'] if p['name']==ME]
    if me: pos[t]=tuple(me[0]['pos']); pose[t]=me[0].get('pose')
    dest[t]=l.get('self',{}).get('dest'); room[t]=room_of(l)
    for e in l.get('ev',[]):
      k=e['e']
      if k=='click':
        c=ctype(e)
        if c: clicks[t].append(c)
      elif k=='anim' and e['actor'].get('p')==ME: anims[t].append(e['anim'])
      elif k=='hitsplat' and e['actor'].get('p')==ME: hits[t].append(e['amt'])
      elif k=='spotanim' and e['actor'].get('p')==ME:
        for sp in e['spots']:
          if sp[0] in STALL: casts.append((t,)+STALL[sp[0]])
  def mv(t):
    if t in pos and t-1 in pos and pos[t][2]==pos[t-1][2]: return max(abs(pos[t][0]-pos[t-1][0]),abs(pos[t][1]-pos[t-1][1]))
    return None
  out=[]
  seen=set()
  for (C,sp,lk) in casts:
    if C in seen: continue
    seen.add(C)
    # pending path at cast: last movement click before C (within 15 ticks) and dest at C-1
    last=None
    for k in range(C,C-15,-1):
      cs=[c for c in clicks.get(k,[]) if c and not c.startswith('spell')]
      if cs: last=(k-C,cs[-1]); break
    during=[(k-C,c) for k in range(C+1,C+lk) for c in clicks.get(k,[])]
    seq=[mv(k) for k in range(C-1,C+lk+2)]
    out.append(dict(t=C,room=room.get(C),spell=sp,lock=lk,lastclick=last,destbefore=dest.get(C-1) is not None,destat=dest.get(C),during=during,seq=seq,
      anims=[(k-C,a) for k in range(C-1,C+lk+3) for a in anims.get(k,[])],hits=[(k-C,h) for k in range(C,C+lk+2) for h in hits.get(k,[])]))
  return out
if __name__=='__main__':
  for r in main(sys.argv[1]): print(json.dumps(r))
