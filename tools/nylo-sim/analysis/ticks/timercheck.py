"""timercheck.py <server log>...: run a batch with TOB_TIMER_TRACE=1, then check the instance timer box tick by tick (TOB_TIMER_TRACE): every push one map clock after
the last with the value one on (4 -> 1), the box open, and each Nylocas wave and Vasilias on a shown 1."""
import re, sys
from collections import defaultdict
for log in sys.argv[1:]:
    seq = defaultdict(list); shown = {}; events = []; bad = []
    for l in open(log, errors='ignore'):
        m = re.match(r'tobtimer (\S+) (\S+) clock (\d+) t (-?\d+) shows (\d) open (\w+)', l)
        if m:
            o, v, c, t, s, op = m.group(1), m.group(2), int(m.group(3)), int(m.group(4)), int(m.group(5)), m.group(6)
            seq[(o, v)].append((c, s, op)); shown[(o, c)] = s; continue
        m = re.search(r'\[INFO\] - nylocas: (wave \d+|Vasilias) at t(\d+), clock (\d+), instance tick (\d+)', l)
        if m: events.append((m.group(1), int(m.group(3)), int(m.group(4))))
    pushes = sum(len(v) for v in seq.values())
    for k, a in seq.items():
        for (c0, s0, _), (c1, s1, op) in zip(a, a[1:]):
            if c1 != c0 + 1: bad.append(f'{k} gap clock {c0}->{c1}')
            elif s1 != s0 % 4 + 1: bad.append(f'{k} clock {c1} shows {s1} after {s0}')
            if op != 'true': bad.append(f'{k} clock {c1} box not open')
    # the owner of each event is ambiguous in the log line, so check the event's instance tick and that every
    # viewer's box showed 1 on that clock
    ev_bad = [e for e in events if e[2] != 1]
    off = [e for e in events if any(c == e[1] and s != 1 for (o, c), s in shown.items())]
    print(f'{log}: {len(seq)} viewer boxes, {pushes} pushes, {len(bad)} sequence faults, {len(events)} waves/bosses, '
          f'{len(ev_bad)} off instance tick 1, {len(off)} where some box on that clock did not show 1')
    for b in bad[:8]: print('  ', b)
