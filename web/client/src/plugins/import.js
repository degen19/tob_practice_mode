import { CORE_SETTINGS, PLUGINS } from "./registry.js";

/** java.util.Properties text: comments, `key=value` / `key:value` / `key value`, escapes, continued lines. */
export function parseProperties(text) {
  const props = new Map();
  const lines = text.replace(/\r\n?/g, "\n").split("\n");
  for (let i = 0; i < lines.length; i++) {
    let line = lines[i].replace(/^[ \t\f]+/, "");
    if (!line || line[0] === "#" || line[0] === "!") continue;
    while (endsWithOddBackslashes(line) && i + 1 < lines.length) {
      line = line.slice(0, -1) + lines[++i].replace(/^[ \t\f]+/, "");
    }
    let k = 0;
    while (k < line.length && !"=: \t\f".includes(line[k])) k += line[k] === "\\" ? 2 : 1;
    const key = unescape(line.slice(0, k));
    let v = k;
    while (v < line.length && " \t\f".includes(line[v])) v++;
    if (v < line.length && "=:".includes(line[v])) v++;
    while (v < line.length && " \t\f".includes(line[v])) v++;
    props.set(key, unescape(line.slice(v)));
  }
  return props;
}

function endsWithOddBackslashes(s) {
  let n = 0;
  for (let i = s.length - 1; i >= 0 && s[i] === "\\"; i--) n++;
  return n % 2 === 1;
}

function unescape(s) {
  return s.replace(/\\(u[0-9a-fA-F]{4}|.)/g, (m, e) => {
    if (e[0] === "u" && e.length === 5) return String.fromCharCode(parseInt(e.slice(1), 16));
    return { t: "\t", n: "\n", r: "\r", f: "\f" }[e] ?? e;
  });
}

/** RuneLite's ColorUtil.fromString: "#RRGGBB", "#AARRGGBB", or the signed int of Color.getRGB(). */
export function runeliteColor(value) {
  const s = value.trim();
  let argb;
  if (s.startsWith("#")) {
    const hex = s.slice(1);
    if (!/^[0-9a-fA-F]{6}$|^[0-9a-fA-F]{8}$/.test(hex)) return null;
    argb = hex.length === 6 ? "FF" + hex : hex;
  } else if (/^-?\d+$/.test(s)) {
    argb = (Number(s) >>> 0).toString(16).padStart(8, "0");
  } else {
    return null;
  }
  return argb.toUpperCase();
}

function convert(option, raw) {
  switch (option.type) {
    case "boolean":
      return raw === "true" ? true : raw === "false" ? false : undefined;
    case "color":
      return runeliteColor(raw) ?? undefined;
    case "number": {
      const n = Number(raw);
      return Number.isInteger(n) && n >= option.min && n <= option.max ? n : undefined;
    }
    case "real": {
      const n = Number(raw);
      return Number.isFinite(n) && n >= option.min && n <= option.max ? n : undefined;
    }
    case "dimension": {
      const m = /^\s*(\d+)\s*x\s*(\d+)\s*$/.exec(raw);
      return m && Number(m[1]) >= 1 && Number(m[2]) >= 1 ? `${Number(m[1])}x${Number(m[2])}` : undefined;
    }
    case "select":
      return option.choices.includes(raw) ? raw : undefined;
    default:
      return raw;
  }
}

/**
 * What a RuneLite profile export sets for the browser's plugins. Every plugin with a RuneLite
 * counterpart gets its enabled state and each option the export has; the report says, per plugin,
 * what carried over and what was left at the browser's default.
 */
export function importProfile(props, plugins = PLUGINS, core = CORE_SETTINGS) {
  const result = { plugins: {}, data: {}, config: {}, report: [] };
  for (const settings of core) {
    const { group } = settings.runelite;
    const imported = [];
    const skipped = [];
    for (const option of settings.options) {
      const raw = props.get(`${group}.${option.rl}`);
      if (raw === undefined) continue;
      const value = convert(option, raw);
      if (value === undefined) skipped.push(option.label);
      else {
        result.config[`${group}.${option.rl}`] = String(value);
        imported.push(option.label);
      }
    }
    if (imported.length > 0) {
      for (const option of settings.options) {
        const key = `${group}.${option.rl}`;
        if (option.rlDefault !== undefined && !(key in result.config) && props.get(key) === undefined) {
          result.config[key] = option.rlDefault;
          imported.push(`${option.label} (RuneLite's default)`);
        }
      }
    }
    result.report.push({ plugin: settings.label, status: imported.length > 0 ? "imported" : "not-in-profile", imported, skipped });
  }
  for (const plugin of plugins) {
    if (!plugin.runelite) {
      result.report.push({ plugin: plugin.label, status: "browser-only", imported: [], skipped: [] });
      continue;
    }
    const { group, plugin: enableKey, data } = plugin.runelite;
    const entry = { settings: {} };
    const enabled = props.get(`runelite.${enableKey}`);
    if (enabled === "true" || enabled === "false") entry.enabled = enabled === "true";
    const imported = [];
    const skipped = [];
    for (const option of plugin.options) {
      const raw = props.get(`${group}.${option.rl}`);
      if (raw === undefined) continue;
      const value = convert(option, raw);
      if (value === undefined) skipped.push(option.label);
      else {
        entry.settings[option.key] = value;
        imported.push(option.label);
      }
    }
    let dataCount = 0;
    if (data) {
      for (const [k, v] of props) {
        if (!k.startsWith(group + ".")) continue;
        const name = k.slice(group.length + 1);
        if (!data.test(name)) continue;
        result.data[`${plugin.key}.${name}`] = v;
        dataCount++;
      }
    }
    const touched = entry.enabled !== undefined || imported.length > 0 || dataCount > 0;
    if (touched) result.plugins[plugin.key] = entry;
    result.report.push({
      plugin: plugin.label,
      status: touched ? "imported" : "not-in-profile",
      enabled: entry.enabled,
      imported,
      skipped,
      dataCount,
    });
  }
  return result;
}
