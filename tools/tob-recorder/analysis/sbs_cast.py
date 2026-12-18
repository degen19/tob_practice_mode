"""Spellbook Swaps cast mid-walk, split by how they were cast and where the caster was going.
python3 stall_movement.py <recordings...> > stalls.json && python3 sbs_cast.py stalls.json <recordings...>

Cast method: only the recording player's own clicks are recorded. A direct book option is a CC_OP on the spell with
option Standard/Ancient/Arceuus; the book-choice dialog is the chatbox menu (widget 219) still open at the cast
(a 219 closed before it is the barrier's or passage's prompt, followed by 193).
Destination: a red click on an NPC (its `tgt`), else the walk ends on a room's Barrier or Formidable passage (loc ops:
they vanish, teleport or cross the barrier there), else a walk-here. Outcome over the cast tick and the two after it."""
import collections, json, os, sys

SBS_SPOT = 1062
BARRIER = {32755}
PASSAGE = {32810, 32811, 32812, 32751, 33113}
BOOKS = {'Standard', 'Ancient', 'Arceuus'}


def ticks_of(path):
    out, me = [], None
    for line in open(path):
        if line.startswith('{"type":"start"'):
            me = json.loads(line).get('self')
        elif line.startswith('{"type":"tick"'):
            try:
                out.append(json.loads(line))
            except ValueError:
                pass
    return out, me


def scene_locs(paths):
    locs = set()
    for path in paths:
        for line in open(path):
            if not line.startswith('{"type":"scene"'):
                continue
            for o in json.loads(line).get('objects') or []:
                kind = 'barrier' if o['id'] in BARRIER else 'passage' if o['id'] in PASSAGE else None
                if kind:
                    locs.add((kind, tuple(o['pos']), tuple(o.get('sz', [1, 1]))))
    return locs


def near(locs, p, kind, rad):
    for k, q, s in locs:
        if k == kind and q[2] == p[2]:
            dx = max(q[0] - p[0], 0, p[0] - (q[0] + s[0] - 1))
            dy = max(q[1] - p[1], 0, p[1] - (q[1] + s[1] - 1))
            if max(dx, dy) <= rad:
                return True
    return False


def own_casts(paths):
    """How the recording player's own Spellbook Swaps were cast."""
    methods = collections.Counter()
    for path in paths:
        ticks, me = ticks_of(path)
        seen = set()
        for i, d in enumerate(ticks):
            for e in d.get('ev') or []:
                if e.get('e') != 'spotanim' or (e.get('actor') or {}).get('p') != me:
                    continue
                for sp in e.get('spots') or []:
                    if sp[0] != SBS_SPOT or sp[-1] in seen:
                        continue
                    seen.add(sp[-1])
                    window = [x for k in range(max(0, i - 3), i + 1) for x in ticks[k].get('ev') or []]
                    clicks = [x for x in window if x.get('e') == 'click' and 'Spellbook Swap' in str(x.get('target'))]
                    chat = [x['e'] for x in window if x.get('e') in ('widget_open', 'widget_close') and x.get('group') == 219]
                    dialog = bool(chat) and chat[-1] == 'widget_open'
                    if dialog:
                        methods['book-choice dialog'] += 1
                    elif any(c.get('option') in BOOKS for c in clicks):
                        methods['direct book option'] += 1
                    elif clicks:
                        methods['Cast, no dialog'] += 1
                    else:
                        methods['no menu click recorded, no dialog'] += 1
    return methods


def main():
    rows = [x for x in json.load(open(sys.argv[1])) if x['spell'] == 'SBS' and x['seq'][0] > 0 and x['seq'][1] > 0]
    paths = {os.path.basename(p): p for p in sys.argv[2:]}
    locs = scene_locs(paths.values())
    by_file = collections.defaultdict(list)
    for x in rows:
        by_file[x['file']].append(x)
    table = collections.Counter()
    for name, xs in by_file.items():
        ticks, _ = ticks_of(paths[name])
        for x in xs:
            i, who = x['tick'], x['name']

            def pos(k):
                if k < len(ticks):
                    for p in ticks[k]['players']:
                        if p['name'] == who:
                            return p.get('pos')

            walked, gone = [], False
            for k in range(i - 2, min(len(ticks) - 1, i + 40)):
                a, b = pos(k), pos(k + 1)
                if b is None or (a and (a[2] != b[2] or max(abs(a[0] - b[0]), abs(a[1] - b[1])) > 2)):
                    gone = True
                    break
                walked.append(b)
                if a == b and k >= i + 4:
                    break
            target = x['tgt'][1]
            if target and 'n' in target:
                dest = 'red click: NPC'
            elif walked and any(near(locs, p, 'passage', 2) for p in walked[-3:]) and (gone or near(locs, walked[-1], 'passage', 1)):
                dest = 'loc: Formidable passage'
            elif walked and (any(near(locs, p, 'barrier', 0) for p in walked) or near(locs, walked[-1], 'barrier', 1)):
                dest = 'loc: Barrier'
            else:
                dest = 'walk-here'
            s = x['seq']
            outcome = ('held from the cast' if not (s[2] or s[3] or s[4]) else 'ran through' if s[2] and s[3] and s[4]
                       else 'cast-tick step, then held' if s[2] and not (s[3] or s[4]) else 'other')
            here = pos(i)
            area = 'Sote shadow realm' if here and here[2] == 3 else 'Bloat' if x['room'] == 'Bloat' else 'elsewhere'
            preserve = '' if x['prays'] is None else ' Preserve' if 'PRESERVE' in x['prays'] else ' no Preserve'
            table[(dest, outcome)] += 1
            table[('area: ' + area, outcome)] += 1
            if preserve:
                table[('own cast,' + preserve, outcome)] += 1
    print('own casts:', dict(own_casts(paths.values())))
    for key in sorted(table):
        print(*key, table[key], sep='\t')


if __name__ == '__main__':
    main()
