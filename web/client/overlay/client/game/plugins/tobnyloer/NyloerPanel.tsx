import { useCallback, useState, useSyncExternalStore, type CSSProperties, type ReactNode } from "react";
import { NavigationButton } from "@runelite/client/ui/NavigationButton";
import { darkerPresetsToString, parseDarkerPresets, type DarkerEntry, type DarkerPreset } from "./nyloer";
import type { NyloerPlugin, Role } from "./NyloerPlugin";

/** NyloerSidePanel's selected-role colours; unselected roles are grey. */
const ROLE_COLORS: Record<Role, string> = { mage: "#00ffff", range: "#00ff00", melee: "#ffffff", custom: "#ff00ff" };
const ROLE_ORDER: [Role, string][] = [["mage", "Mage"], ["melee", "Melee"], ["range", "Range"], ["custom", "Custom"]];
const STATS_COLUMNS = ["Room", "Boss", "Waves", "Pre", "1-12", "13-19", "21", "22-27", "28", "29", "30", "bigs22", "bigs29", "bigs30", "bigs31"];

const frameStyle: CSSProperties = { border: "1px solid #000", padding: "6px 6px 8px", marginTop: 15 };
const titleStyle: CSSProperties = { fontFamily: "RuneScape, sans-serif", fontSize: 16, margin: "-2px 0 6px" };
const buttonStyle: CSSProperties = { background: "#1e1e1e", border: "1px solid #000", color: "#fff", font: "12px Dialog, sans-serif", cursor: "pointer" };
const cellStyle: CSSProperties = { textAlign: "center", height: 25, fontSize: 12, padding: "0 4px", whiteSpace: "nowrap" };

function Frame({ title, children }: { title: string; children: ReactNode }): JSX.Element {
    return <section style={frameStyle}><div style={titleStyle}>{title}</div>{children}</section>;
}

export function NyloerPanel({ plugin }: { plugin: NyloerPlugin }): JSX.Element {
    const subscribe = useCallback((listener: () => void) => plugin.subscribe(listener), [plugin]);
    const getSnapshot = useCallback(() => plugin.getPanelState(), [plugin]);
    const state = useSyncExternalStore(subscribe, getSnapshot, getSnapshot);
    const [editing, setEditing] = useState(false);
    const presets = parseDarkerPresets(state.presets);
    const selectedIndex = presets.findIndex((p) => p.name === state.selectedPreset);

    return (
        <div className="rl-sidebar-panel-content" style={{ padding: 10, overflow: "auto", background: "#282828" }}>
            <Frame title="Role Swaps">
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr" }}>
                    {ROLE_ORDER.map(([role, label]) => (
                        <button key={role} type="button" data-nyloer-role={role} onClick={() => plugin.selectRole(role)}
                            style={{ ...buttonStyle, height: 40, color: state.role === role ? ROLE_COLORS[role] : "#808080" }}>
                            {label}
                        </button>
                    ))}
                </div>
            </Frame>
            <Frame title="Dim">
                <div style={{ display: "flex", gap: 4 }}>
                    <select aria-label="Dim preset" value={selectedIndex >= 0 ? presets[selectedIndex].name : ""}
                        onChange={(e) => plugin.selectPreset(e.target.value)} style={{ flex: 1, minWidth: 0, font: "12px Dialog, sans-serif" }}>
                        <option value="">Select preset...</option>
                        {presets.map((p) => <option key={p.name} value={p.name}>{p.name}</option>)}
                    </select>
                    <button type="button" title="Configure presets" style={{ ...buttonStyle, width: 28 }} onClick={() => setEditing(!editing)}>{"⚙"}</button>
                </div>
                {editing && <PresetsEditor presets={presets} onChange={(next) => plugin.savePresets(darkerPresetsToString(next))} />}
            </Frame>
            <Frame title="Stalls">
                <div style={{ maxHeight: 325, overflowY: "auto", background: "#1e1e1e" }}>
                    <table style={{ width: "100%", borderCollapse: "collapse" }}>
                        <thead><tr>{["Wave", "Alive", "Total"].map((h) => <th key={h} style={cellStyle}>{h}</th>)}</tr></thead>
                        <tbody>
                            {state.stalls.map((s, i) => (
                                <tr key={i}><td style={cellStyle}>{s.wave}</td><td style={cellStyle}>{`${s.aliveCount}/${s.capSize}`}</td><td style={cellStyle}>{s.totalStalls}</td></tr>
                            ))}
                        </tbody>
                    </table>
                </div>
            </Frame>
            <Frame title="Recent Times">
                <div style={{ maxHeight: 325, overflow: "auto", background: "#1e1e1e" }}>
                    <table style={{ borderCollapse: "collapse" }}>
                        <thead><tr>{STATS_COLUMNS.map((h) => <th key={h} style={cellStyle}>{h}</th>)}</tr></thead>
                        <tbody>{state.stats.map((row, i) => <tr key={i}>{row.map((v, j) => <td key={j} style={cellStyle}>{v}</td>)}</tr>)}</tbody>
                    </table>
                </div>
                <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", marginTop: 5 }}>
                    <button type="button" style={{ ...buttonStyle, height: 25 }} onClick={() => void navigator.clipboard?.writeText(plugin.statsText())}>Copy</button>
                    <button type="button" style={{ ...buttonStyle, height: 25 }} onClick={() => plugin.clearStats()}>Clear</button>
                </div>
            </Frame>
        </div>
    );
}

/** DarkerPresetsDialog, inside the panel: the presets and the selected one's dim entries. */
function PresetsEditor({ presets, onChange }: { presets: DarkerPreset[]; onChange(next: DarkerPreset[]): void }): JSX.Element {
    const [selected, setSelected] = useState(0);
    const [naming, setNaming] = useState<{ mode: "new" | "rename" | "duplicate"; name: string } | null>(null);
    const index = Math.min(selected, presets.length - 1);
    const preset = index >= 0 ? presets[index] : undefined;

    const setEntries = (entries: DarkerEntry[]) => {
        if (!preset) return;
        onChange(presets.map((p, i) => (i === index ? { name: p.name, entries } : p)));
    };
    const editEntry = (i: number, patch: Partial<DarkerEntry>) => {
        if (!preset) return;
        setEntries(preset.entries.map((e, j) => {
            if (j !== i) return e;
            const next = { ...e, ...patch };
            if (!next.executionOverride) { next.triggerWave = next.wave; next.triggerOffset = next.offset; }
            return next;
        }));
    };
    const finishNaming = () => {
        if (!naming) return;
        const name = naming.name.trim();
        if (name !== "") {
            if (naming.mode === "new") { onChange([...presets, { name, entries: [] }]); setSelected(presets.length); }
            if (naming.mode === "rename" && preset) onChange(presets.map((p, i) => (i === index ? { name, entries: p.entries } : p)));
            if (naming.mode === "duplicate" && preset) { onChange([...presets, { name, entries: preset.entries.map((e) => ({ ...e })) }]); setSelected(presets.length); }
        }
        setNaming(null);
    };
    const num = (value: number, min: number, max: number, set: (n: number) => void) => (
        <input type="number" value={value} min={min} max={max} style={{ width: "100%", minWidth: 0 }}
            onChange={(e) => { const n = Math.trunc(Number(e.target.value)); if (Number.isFinite(n)) set(Math.max(min, Math.min(max, n))); }} />
    );

    return (
        <div style={{ marginTop: 6, fontSize: 12 }}>
            <div style={{ border: "1px solid #000", padding: 6 }}>
                <div style={{ color: "#c0c0c0", marginBottom: 4 }}>Presets</div>
                <select size={Math.max(2, Math.min(6, presets.length))} value={index >= 0 ? String(index) : ""} onChange={(e) => setSelected(Number(e.target.value))}
                    style={{ width: "100%", background: "#1e1e1e", color: "#fff" }} aria-label="Presets">
                    {presets.map((p, i) => <option key={i} value={String(i)}>{p.name}</option>)}
                </select>
                {naming ? (
                    <div style={{ display: "flex", gap: 2, marginTop: 4 }}>
                        <input autoFocus value={naming.name} aria-label="Preset name" placeholder="Preset name" style={{ flex: 1, minWidth: 0 }}
                            onChange={(e) => setNaming({ ...naming, name: e.target.value })}
                            onKeyDown={(e) => { if (e.key === "Enter") finishNaming(); if (e.key === "Escape") setNaming(null); }} />
                        <button type="button" style={buttonStyle} onClick={finishNaming}>OK</button>
                    </div>
                ) : (
                    <div style={{ display: "grid", gridTemplateColumns: "1fr 1fr", gap: 2, marginTop: 4 }}>
                        <button type="button" style={buttonStyle} onClick={() => setNaming({ mode: "new", name: "" })}>+ New</button>
                        <button type="button" style={buttonStyle} disabled={!preset} onClick={() => preset && setNaming({ mode: "duplicate", name: `${preset.name} Copy` })}>Duplicate</button>
                        <button type="button" style={buttonStyle} disabled={!preset} onClick={() => preset && setNaming({ mode: "rename", name: preset.name })}>Rename</button>
                        <button type="button" style={buttonStyle} disabled={!preset} onClick={() => { if (preset) { onChange(presets.filter((_, i) => i !== index)); setSelected(Math.max(0, index - 1)); } }}>Delete</button>
                    </div>
                )}
            </div>
            {preset && (
                <div style={{ border: "1px solid #000", padding: 6, marginTop: 6 }}>
                    <div style={{ color: "#c0c0c0", lineHeight: 1.35, marginBottom: 6 }}>
                        W = dim wave.<br />Off = dim wave offset.<br />Adjust = optional execution tick override.<br />
                        In Adjust, first value is execution wave and second value is execution wave offset.<br />
                        Smalls/Bigs = whether this dim applies to small/big nylos.
                    </div>
                    <div style={{ display: "grid", gridTemplateColumns: "18px 1fr 1fr 2fr 42px 30px 16px", gap: 2, alignItems: "center", color: "#c0c0c0" }}>
                        <span /><span style={{ textAlign: "center" }}>W</span><span style={{ textAlign: "center" }}>Off</span>
                        <span style={{ textAlign: "center" }}>Execution Tick</span><span style={{ textAlign: "center" }}>Smalls</span><span style={{ textAlign: "center" }}>Bigs</span><span />
                    </div>
                    {preset.entries.map((e, i) => (
                        <div key={i} data-nyloer-entry={i} style={{ display: "grid", gridTemplateColumns: "18px 1fr 1fr 2fr 42px 30px 16px", gap: 2, alignItems: "center", marginTop: 2 }}>
                            <span style={{ display: "flex", flexDirection: "column" }}>
                                <button type="button" title="Move up" style={{ ...buttonStyle, fontSize: 8, padding: 0 }} onClick={() => { if (i > 0) { const n = preset.entries.slice(); [n[i - 1], n[i]] = [n[i], n[i - 1]]; setEntries(n); } }}>{"▲"}</button>
                                <button type="button" title="Move down" style={{ ...buttonStyle, fontSize: 8, padding: 0 }} onClick={() => { if (i < preset.entries.length - 1) { const n = preset.entries.slice(); [n[i + 1], n[i]] = [n[i], n[i + 1]]; setEntries(n); } }}>{"▼"}</button>
                            </span>
                            {num(e.wave, 1, 31, (wave) => editEntry(i, { wave }))}
                            {num(e.offset, -100, 100, (offset) => editEntry(i, { offset }))}
                            {e.executionOverride ? (
                                <span style={{ display: "grid", gridTemplateColumns: "1fr 1fr 16px", gap: 2 }}>
                                    {num(e.triggerWave, 1, 31, (triggerWave) => editEntry(i, { triggerWave }))}
                                    {num(e.triggerOffset, -100, 100, (triggerOffset) => editEntry(i, { triggerOffset }))}
                                    <button type="button" style={{ ...buttonStyle, padding: 0 }} onClick={() => editEntry(i, { executionOverride: false })}>x</button>
                                </span>
                            ) : (
                                <button type="button" style={buttonStyle} onClick={() => editEntry(i, { executionOverride: true, triggerWave: e.wave, triggerOffset: e.offset })}>Adjust</button>
                            )}
                            <input type="checkbox" aria-label="Smalls" checked={e.dimSmalls} onChange={(ev) => editEntry(i, { dimSmalls: ev.target.checked })} />
                            <input type="checkbox" aria-label="Bigs" checked={e.dimBigs} onChange={(ev) => editEntry(i, { dimBigs: ev.target.checked })} />
                            <button type="button" title="Remove" style={{ ...buttonStyle, padding: 0 }} onClick={() => setEntries(preset.entries.filter((_, j) => j !== i))}>x</button>
                        </div>
                    ))}
                    <button type="button" style={{ ...buttonStyle, width: "100%", marginTop: 4, height: 24 }}
                        onClick={() => setEntries([...preset.entries, { wave: 1, offset: 0, triggerWave: 1, triggerOffset: 0, executionOverride: false, dimSmalls: true, dimBigs: true }])}>+</button>
                </div>
            )}
        </div>
    );
}

function NyloerIcon({ label }: { label: string }): JSX.Element {
    return <svg className="rl-sidebar-icon-svg" viewBox="0 0 24 24" role="img" aria-label={label}>
        <circle cx="12" cy="13" r="6" fill="none" stroke="currentColor" strokeWidth="1.8" />
        <path d="M6 9 3 6M18 9l3-3M6 17l-3 3M18 17l3 3M12 7V3" fill="none" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" />
    </svg>;
}

export function createNyloerNavigationButton(plugin: NyloerPlugin): NavigationButton {
    return NavigationButton.builder()
        .tooltip("Nyloer")
        .icon(NyloerIcon)
        .priority(6)
        .panel(() => <NyloerPanel plugin={plugin} />)
        .build();
}
