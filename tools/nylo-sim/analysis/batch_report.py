"""batch_report.py <name>...: the brief's Nylo buckets and median from bot-batch result lines, per name."""
import glob, re, statistics as st, sys

BUCKETS = [(284, '2:50'), (288, '2:52'), (292, '2:55'), (296, '2:57'), (300, '3:00')]


def label(t):
    for top, name in BUCKETS:
        if t <= top:
            return name
    return 'slower'


for name in sys.argv[1:]:
    ticks = []
    for f in sorted(glob.glob(f'/home/claude/work/batch/{name}_*.txt')):
        ticks += [int(m) for m in re.findall(r'Vasilias at room tick (\d+)', open(f).read())]
    if not ticks:
        print(name, 'no rooms')
        continue
    counts = {b: 0 for _, b in BUCKETS + [(0, 'slower')]}
    for t in ticks:
        counts[label(t)] += 1
    med = st.median(ticks)
    clock = f'{int(med * 0.6 // 60)}:{med * 0.6 % 60:04.1f}'
    print(f'{name}: {len(ticks)} rooms | ' + ' '.join(f'{b} {c}' for b, c in counts.items()) +
          f' | median {med:g} ({clock}) | mean {st.mean(ticks):.2f}')
