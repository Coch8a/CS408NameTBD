import React, { useState } from 'react';
import { unitLabel } from './unitLabel.js';
import EquipmentPanel from './EquipmentPanel.jsx';
import ProfileDetails, { ProfileStats } from './ProfileDetails.jsx';

export const recruitmentPrice = unit => unit.alternateCost > 0
  ? `${unit.cost} / ${unit.alternateCost}` : String(unit.cost);

export default function RosterUnitDetails({ unit, rosterId, onUpdated, onBusyChange, onSessionExpired, onTrenchMole, onUpgrade, onRename, onDuplicate, variantCode, busy }) {
  const [name,setName]=useState(unit?.customName ?? '');
  return <section className="unit-detail-panel" aria-labelledby="unit-detail-heading">
    <h5 id="unit-detail-heading">Unit details</h5>
    {unit ? <>
      <div className="unit-detail-heading"><h6>{unitLabel(unit)}</h6>
        <button type="button" disabled={busy} onClick={onDuplicate}>Duplicate unit</button></div>
      <form className="unit-name-form" onSubmit={event => {event.preventDefault();if(!busy) onRename(name);}}>
        <label className="account-field">Unit name<input type="text" value={name} maxLength={120} placeholder={unit.name} disabled={busy}
          onChange={event => setName(event.target.value)} /></label>
        <button type="submit" disabled={busy || name === (unit.customName ?? '')}>Save name</button>
      </form>
      {unit.name === 'Yeoman' && unit.trenchMoleAvailable !== false && <label className="unit-feedback">
        <input type="checkbox" checked={Boolean(unit.trenchMole)} disabled={busy}
          onChange={event => onTrenchMole(event.target.checked)} /> Trench Mole (+10 ducats)
      </label>}
      {unit.upgrades?.length > 0 && <div className="unit-upgrades">{unit.upgrades.map(upgrade => <label key={upgrade.code}
        title={upgrade.compatible ? upgrade.summary : upgrade.reason}>
        <input type="checkbox" checked={upgrade.selected} disabled={busy || !upgrade.compatible}
          onChange={event => onUpgrade(upgrade.code,event.target.checked)} /> {upgrade.name}{upgrade.cost > 0 ? ` (+${upgrade.cost} ducats)` : ''}
      </label>)}</div>}
      {unit.trenchMole && <p className="unit-feedback">INFILTRATOR</p>}
      <dl className="unit-metadata">
        <div><dt>Role</dt><dd>{unit.type}</dd></div>
        <div><dt>Recruitment</dt><dd>{unit.costs?.recruitmentCost ?? recruitmentPrice(unit)} ducats</dd></div>
        {unit.costs && <>
          <div><dt>Equipment</dt><dd>{unit.costs.equipmentCost} ducats{unit.costs.glorySpent > 0 && ` · ${unit.costs.glorySpent} Glory`}</dd></div>
          <div><dt>Total</dt><dd>{unit.costs.totalCost} ducats{unit.costs.glorySpent > 0 && ` · ${unit.costs.glorySpent} Glory`}</dd></div>
        </>}
      </dl>
      <ProfileStats profile={unit.profile} />
      {unit.profile && <ProfileDetails kind="units" id={unit.unitId} name={unit.name} showStats={false} path={variantCode && variantCode !== "standard" ? `/api/rosters/${rosterId}/units/${unit.id}/profile` : undefined} />}
      {unit.costs && <EquipmentPanel variantCode={variantCode} rosterId={rosterId} unitId={unit.id} onUpdated={onUpdated}
        onBusyChange={onBusyChange} onSessionExpired={onSessionExpired} />}
    </> : <p className="unit-empty">Select a unit to view its details.</p>}
  </section>;
}
