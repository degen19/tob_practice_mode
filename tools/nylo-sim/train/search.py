"""search.py: trains the Nylocas bots' planning settings on the server's corrected room, one team size at a time.
Coordinate search: from the current settings, try each candidate value of one setting at a time (48 rooms a trial)
and keep it when the mean room time beats the best so far by more than MARGIN ticks; a kept change is re-run once
more (another 48 rooms) and must hold up over the 96. Every trial is logged to train/trials.tsv."""
import os, re, subprocess, statistics as st, sys, time

SIZES = [int(x) for x in sys.argv[1].split(',')] if len(sys.argv) > 1 else [3, 4, 2]
MARGIN = 0.8
GEN = os.environ.get('SEARCH_GEN', '')
KNOBS = [
    ('TOB_NYLO_POP_EAGER', ['1', '0']),
    ('TOB_NYLO_POP_ROOM', ['2', '4']),
    ('TOB_NYLO_HOLD_LIFE', ['5', '11']),
    ('TOB_NYLO_LOOKAHEAD', ['2', '4']),
    ('TOB_NYLO_FIT_SLACK', ['0', '2']),
    ('TOB_NYLO_CLAIM_KILL', ['0.6', '0.9']),
    ('TOB_NYLO_RESERVE', ['2', '6']),
    ('TOB_NYLO_PLANNER', ['0']),
    ('TOB_NYLO_KEYED_DOOMED', ['0']),
    ('TOB_NYLO_LEAVE_ON', ['0']),
    ('TOB_NYLO_FOLLOW_EARLY', ['1']),
    ('TOB_NYLO_LEAD', ['1', '3']),
    ('TOB_NYLO_FUSE', ['1', '3']),
]
CLEANUP = {1: 48, 2: 32, 3: 30, 4: 26, 5: 23}
ROOT = '/home/claude/tob_practice_mode'
LOG = '/home/claude/work/train/trials.tsv'


def trial(size, env, name, batches=4):
    ticks = []
    for i in range(1, batches + 1):
        out = f'/home/claude/work/train/batch/{name}_{i}.txt'
        if not (os.path.exists(out) and 'Vasilias at room tick' in open(out).read()):
            e = dict(os.environ, TOB_TRIO_SIZE=str(size), **env)
            with open(out, 'w') as f:
                subprocess.run(['timeout', '1500', 'sh', '/home/claude/work/batch.sh', 'nylo', 'tools/bot-batch/blank12.params', f'/tmp/tr_{name}_{i}.log'], cwd=ROOT, env=e, stdout=f, stderr=subprocess.STDOUT)
        ticks += [int(t) for t in re.findall(r'Vasilias at room tick (\d+)', open(out).read())]
    mean = st.mean(ticks) if ticks else 999
    with open(LOG, 'a') as f:
        f.write(f'{time.strftime("%H:%M")}\t{size}\t{name}\t{" ".join(f"{k}={v}" for k, v in sorted(env.items()))}\t{len(ticks)}\t{mean:.2f}\n')
    print(f'{size} {name}: {mean:.2f} over {len(ticks)} rooms  {env}', flush=True)
    return mean, ticks


def tag(env):
    return '_'.join(f"{k.replace('TOB_NYLO_', '').lower()}{v}" for k, v in sorted(env.items())) or 'base'


os.makedirs('/home/claude/work/train/batch', exist_ok=True)
for size in SIZES:
    best = {}
    best_mean, best_ticks = trial(size, best, f'{GEN}s{size}_base')
    knobs = KNOBS + [('TOB_NYLO_CLEANUP', None)]
    for key, values in knobs:
        if values is None:
            c = CLEANUP[size]
            values = []
            for d in (-4, 4):
                arr = dict(CLEANUP); arr[size] = c + d
                values.append(','.join(str(arr[k]) for k in sorted(arr)))
        for v in values:
            env = dict(best, **{key: v})
            mean, ticks = trial(size, env, f'{GEN}s{size}_{tag(env)}')
            if mean < best_mean - MARGIN:
                more, ticks2 = trial(size, env, f'{GEN}s{size}_{tag(env)}_more')
                allm = st.mean(ticks + ticks2)
                if allm < best_mean - MARGIN / 2:
                    best, best_mean = env, allm
                    print(f'  kept {key}={v}: {best_mean:.2f}', flush=True)
                    break
    print(f'SIZE {size} DONE best {best_mean:.2f} {best}', flush=True)
    with open(LOG, 'a') as f:
        f.write(f'done\t{size}\tbest\t{" ".join(f"{k}={v}" for k, v in sorted(best.items()))}\t-\t{best_mean:.2f}\n')
