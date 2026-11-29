import glob,re,statistics as st,sys
name=sys.argv[1]
for side in 'AB':
    t=[]
    for f in sorted(glob.glob(f'/home/claude/work/batch/{name}{side}_*.txt')): t+=[int(x) for x in re.findall(r'Vasilias at room tick (\d+)',open(f).read())]
    if not t: continue
    c=lambda lo,hi: sum(1 for x in t if lo<x<=hi)
    print(f'{side}: {len(t)} rooms | <=2:52 {c(0,288)} 2:55 {c(288,292)} 2:57 {c(292,296)} 3:00 {c(296,300)} slower {c(300,999)} | median {st.median(t):g} mean {st.mean(t):.2f} | 2:55.2 or better {c(0,292)} ({100*c(0,292)/len(t):.0f}%)')
