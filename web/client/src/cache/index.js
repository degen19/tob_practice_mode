import { Packet } from "../net/packet.js";

/** The master index (255/255): one crc and version per archive. */
export function parseMasterIndex(data) {
  const p = new Packet(data);
  const archives = [];
  while (p.remaining >= 8) archives.push({ crc: p.g4(), version: p.g4s() });
  return archives;
}

/** A reference table (255/n): the groups of archive n, their crcs, versions and files. */
export function parseReferenceTable(data) {
  const p = new Packet(data);
  const protocol = p.g1();
  if (protocol < 5 || protocol > 7) throw new Error(`reference table protocol ${protocol}`);
  const version = protocol >= 6 ? p.g4s() : 0;
  const flags = p.g1();
  const named = (flags & 1) !== 0;
  const big = protocol >= 7;
  const read = () => (big ? p.gSmart2or4() : p.g2());
  const count = read();
  const ids = new Array(count);
  let id = 0;
  for (let i = 0; i < count; i++) ids[i] = id += read();
  const groups = ids.map((gid) => ({ id: gid, nameHash: 0, crc: 0, version: 0, files: [] }));
  if (named) for (const g of groups) g.nameHash = p.g4s();
  for (const g of groups) g.crc = p.g4s();
  if (flags & 8) for (const g of groups) p.gdata(4);
  if (flags & 2) for (const g of groups) p.gdata(64);
  if (flags & 4) for (const g of groups) p.gdata(8);
  for (const g of groups) g.version = p.g4s();
  const fileCounts = groups.map(() => read());
  groups.forEach((g, i) => {
    let fid = 0;
    for (let j = 0; j < fileCounts[i]; j++) g.files.push({ id: (fid += read()), nameHash: 0 });
  });
  if (named) for (const g of groups) for (const f of g.files) f.nameHash = p.g4s();
  return { protocol, version, named, groups };
}
