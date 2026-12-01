import React, { useEffect, useRef, useState } from 'react';
import { addRosterUnit, getRosterUnits, removeRosterUnit, setTrenchMole, setWarband, setUnitUpgrade, renameRosterUnit, duplicateRosterUnit } from './rosterApi.js';
import { unitLabel } from './unitLabel.js';
import { sortRosterUnits } from './rosterOrder.js';
import RosterUnitDetails, { recruitmentPrice } from './RosterUnitDetails.jsx';

export default function RosterUnits({ rosterId, onRosterUpdated, onBusyChange, onSessionExpired, variantCode }) {
  const [view, setView] = useState(null);
  const [selectedId, setSelectedId] = useState(null);
  const savedUnits = sortRosterUnits(view?.units ?? []);
  const [query, setQuery] = useState('');
  const [busy, setBusy] = useState(false);
  const [equipmentBusy, setEquipmentBusy] = useState(false);
  const [equipmentVersion, setEquipmentVersion] = useState(0);
  const equipmentBusyRef = useRef(false);
  const working = busy || equipmentBusy;
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const requestRef = useRef(null);
  const busyRef = useRef(false);
  const callbacks = useRef({});
  callbacks.current = { onRosterUpdated, onBusyChange, onSessionExpired };

  async function perform(action, message = '', selectAdded = false) {
    if (busyRef.current || equipmentBusyRef.current) return;
    const controller = new AbortController();
    requestRef.current = controller;
    busyRef.current = true;
    setBusy(true);
    callbacks.current.onBusyChange(true);
    setError('');
    setNotice('');
    try {
      const result = await action(controller.signal);
      if (controller.signal.aborted) return;
      setView(result);
      setEquipmentVersion(current => current + 1);
      setSelectedId(current => {
        if (selectAdded) {
          const previousIds = new Set((view?.units ?? []).map(unit => unit.id));
          const added = result.units.find(unit => !previousIds.has(unit.id));
          if (added) return added.id;
        }
        if (result.units.some(unit => unit.id === current)) return current;
        const previousIndex = savedUnits.findIndex(unit => unit.id === current);
        const next = sortRosterUnits(result.units);
        return next[Math.max(0, Math.min(previousIndex, next.length - 1))]?.id ?? null;
      });
      callbacks.current.onRosterUpdated(result.roster);
      setNotice(message);
    } catch (reason) {
      if (controller.signal.aborted) return;
      if (reason.status === 401) { callbacks.current.onSessionExpired(); return; }
      setError(reason.message);
    } finally {
      if (!controller.signal.aborted && requestRef.current === controller) {
        busyRef.current = false;
        setBusy(false);
        callbacks.current.onBusyChange(false);
      }
    }
  }

  function load() { perform(signal => getRosterUnits(rosterId, signal)); }

  useEffect(() => {
    setView(null);
    setSelectedId(null);
    setQuery('');
    load();
    return () => {
      requestRef.current?.abort();
      busyRef.current = false;
      callbacks.current.onBusyChange(false);
    };
  }, [rosterId]);

  useEffect(() => {
    if (view && variantCode && variantCode !== view.roster.variantCode) load();
  }, [variantCode]);

  const needle = query.trim().toLowerCase();
  const available = (view?.availableUnits ?? []).filter(unit => `${unit.name} ${unit.type}`.toLowerCase().includes(needle));
  const selectedUnit = savedUnits.find(unit => unit.id === selectedId);

  return <section className="roster-units" aria-labelledby="roster-units-heading">
    <div className="unit-section-heading"><h4 id="roster-units-heading">Units</h4>
      <button type="button" disabled={working} onClick={load}>Refresh units</button></div>
    {busy && <p className="unit-feedback" role="status">Updating units…</p>}
    {notice && <p className="unit-feedback account-notice" role="status">{notice}</p>}
    {error && <p className="unit-feedback account-error" role="alert">{error}</p>}
    {view && <>
      {view.warband && <div className="warband-header">
        <label>Warband<select value={view.warband.code} disabled={working} aria-label="Warband"
          onChange={event => perform(signal => setWarband(rosterId,event.target.value,signal))}>
          {view.warband.variants.map(variant => <option key={variant.code} value={variant.code}>{variant.name}</option>)}
        </select></label>
        <details className="profile-details faction-rules"><summary>Faction rules</summary>
          <dl className="profile-rules">{view.warband.rules.map(rule => <div key={rule.name}>
            <dt>{rule.name}</dt><dd>{rule.summary} <a href={rule.url} target="_blank" rel="noreferrer">p. {rule.page}</a></dd>
          </div>)}</dl>
        </details>
      </div>}
      <div className="unit-columns">
        <section className="saved-unit-panel" aria-labelledby="saved-units-heading">
          <h5 id="saved-units-heading">Roster units ({savedUnits.length})</h5>
          {!savedUnits.length && <p className="unit-empty">No units added.</p>}
          <ul className="unit-list saved-unit-list">{savedUnits.map((unit, index) => <li key={unit.id}>
            <button type="button" className="unit-select" aria-pressed={unit.id === selectedId}
              aria-label={`Select ${unit.customName || unit.name} ${index + 1}`} disabled={working} onClick={() => setSelectedId(unit.id)}>
              <strong>{unitLabel(unit)}</strong><span>{unit.customName ? `${unit.name} · ` : ''}{unit.type}{unit.costs ? ` · ${unit.costs.totalCost} ducats` : ''}{unit.costs?.glorySpent > 0 && ` · ${unit.costs.glorySpent} Glory`}</span>
            </button>
            <button type="button" disabled={working} aria-label={`Remove ${unit.customName || unit.name} ${index + 1}`}
              onClick={() => perform(signal => removeRosterUnit(rosterId, unit.id, signal), `${unit.name} removed.`)}>Remove</button>
          </li>)}</ul>
        </section>
        <RosterUnitDetails key={`${selectedUnit?.id}:${equipmentVersion}`} unit={selectedUnit} rosterId={rosterId} busy={working}
          variantCode={view.roster.variantCode}
          onRename={name => perform(signal => renameRosterUnit(rosterId,selectedId,name,signal))}
          onDuplicate={() => perform(signal => duplicateRosterUnit(rosterId,selectedId,signal),'',true)}
          onUpgrade={(code,enabled) => perform(signal => setUnitUpgrade(rosterId,selectedId,code,enabled,signal))}
          onTrenchMole={enabled => perform(signal => setTrenchMole(rosterId, selectedId, enabled, signal))}
          onSessionExpired={onSessionExpired} onBusyChange={value => {
            equipmentBusyRef.current = value;
            setEquipmentBusy(value);
            callbacks.current.onBusyChange(busyRef.current || value);
          }} onUpdated={result => {
            setView(current => current && current.roster.id === result.roster.id ? {
              ...current, roster: result.roster,
              units: current.units.map(unit => unit.id === result.rosterUnitId ? { ...unit, costs: result.unitCost, profile: result.unitProfile ?? unit.profile, upgrades: result.upgrades ?? unit.upgrades } : unit)
            } : current);
            callbacks.current.onRosterUpdated(result.roster);
          }} />
      </div>
        <section className="unit-recruitment" aria-labelledby="available-units-heading">
          <h5 id="available-units-heading">Available units</h5>
          <label className="unit-search">Search available units<input type="search" value={query}
            placeholder="Unit name or role" onChange={event => setQuery(event.target.value)} /></label>
          {!available.length && <p className="unit-empty">{view.availableUnits.length ? 'No units match your search.' : 'No units available for this faction.'}</p>}
          <ul className="unit-list recruitment-list">{available.map(unit => <li key={unit.id}>
            <div><strong>{unit.name}</strong><span>{unit.type} · {recruitmentPrice(unit)} ducats</span></div>
            <button type="button" disabled={working} aria-label={`Add ${unit.name}`}
              onClick={() => perform(signal => addRosterUnit(rosterId, unit.id, signal), `${unit.name} added.`, true)}>Add unit</button>
          </li>)}</ul>
        </section>
    </>}
  </section>;
}
