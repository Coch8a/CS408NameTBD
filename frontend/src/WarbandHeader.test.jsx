import React from 'react';
import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import RosterUnits from './RosterUnits.jsx';
import * as api from './rosterApi.js';

vi.mock('./rosterApi.js', () => ({getRosterUnits:vi.fn(),setWarband:vi.fn(),setUnitUpgrade:vi.fn(),renameRosterUnit:vi.fn(),duplicateRosterUnit:vi.fn()}));
vi.mock('./EquipmentPanel.jsx', () => ({default:()=>null}));
const warband={code:'standard',variants:[{code:'standard',name:'Standard New Antioch'},{code:'abyssinia',name:'Expeditionary Forces of Abyssinia'}],rules:[{name:'Fireteams',summary:'Two pairs.',url:'https://example.invalid/rules',page:23}]};
const snapshot={roster:{id:1,variantCode:'standard'},units:[],availableUnits:[],warband};
const ready=async view=>{
  api.getRosterUnits.mockResolvedValue(view);
  render(<RosterUnits rosterId={1} onRosterUpdated={vi.fn()} onBusyChange={vi.fn()} onSessionExpired={vi.fn()}/>);
  await waitFor(()=>expect(screen.getByLabelText('Warband').disabled).toBe(false));
};
beforeEach(()=>vi.resetAllMocks());
it('shows collapsed faction rules and refreshes recruitment after a warband change',async()=>{
  const changed={...snapshot,roster:{id:1,variantCode:'abyssinia'},warband:{...warband,code:'abyssinia'},availableUnits:[{id:9,name:'Holy Warrior',type:'Elite',cost:60,alternateCost:0}]};
  api.setWarband.mockResolvedValue(changed);
  await ready(snapshot);
  expect(screen.getByText('Faction rules').closest('details').open).toBe(false);
  fireEvent.change(screen.getByLabelText('Warband'),{target:{value:'abyssinia'}});
  await screen.findByRole('button',{name:'Add Holy Warrior'});
  expect(api.setWarband).toHaveBeenCalledWith(1,'abyssinia',expect.any(AbortSignal));
});
it('allows faction selection for a populated roster and saves a selected unit upgrade',async()=>{
  const saved={id:4,unitId:5,name:'Yeoman',type:'Infantry',cost:30,alternateCost:0,trenchMoleAvailable:false,
    upgrades:[{code:'vanguard',name:'Vanguard',cost:5,selected:false,compatible:true,summary:'Flanking.'}]};
  const view={...snapshot,roster:{id:1,variantCode:'abyssinia'},units:[saved],warband:{...warband,code:'abyssinia'}};
  api.setUnitUpgrade.mockResolvedValue({...view,units:[{...saved,upgrades:[{...saved.upgrades[0],selected:true}]}]});
  await ready(view);
  fireEvent.click(screen.getByRole('button',{name:'Select Yeoman 1'}));
  expect(screen.queryByLabelText(/Trench Mole/)).toBeNull();
  fireEvent.click(screen.getByLabelText('Vanguard (+5 ducats)'));
  await waitFor(()=>expect(screen.getByLabelText('Vanguard (+5 ducats)').checked).toBe(true));
  expect(api.setUnitUpgrade).toHaveBeenCalledWith(1,4,'vanguard',true,expect.any(AbortSignal));
});

it('keeps the saved faction and units when a switch is rejected',async()=>{
  const saved={id:4,unitId:5,name:'Yeoman',type:'Infantry',cost:30,alternateCost:0};
  api.setWarband.mockRejectedValue(new Error('Yeoman: remove incompatible gear.'));
  await ready({...snapshot,units:[saved]});
  fireEvent.change(screen.getByLabelText('Warband'),{target:{value:'abyssinia'}});
  await screen.findByRole('alert');
  expect(screen.getByLabelText('Warband').value).toBe('standard');
  expect(screen.getByRole('button',{name:'Select Yeoman 1'})).toBeTruthy();
});
it('saves a custom name, clears it and selects a fresh duplicated unit',async()=>{
  const saved={id:4,unitId:5,name:'Yeoman',type:'Infantry',cost:30,alternateCost:0};
  const view={...snapshot,units:[saved]};
  api.renameRosterUnit.mockResolvedValueOnce({...view,units:[{...saved,customName:'Scout'}]}).mockResolvedValueOnce(view);
  await ready(view);
  fireEvent.click(screen.getByRole('button',{name:'Select Yeoman 1'}));
  fireEvent.change(screen.getByLabelText('Unit name'),{target:{value:'Scout'}});
  fireEvent.click(screen.getByRole('button',{name:'Save name'}));
  await screen.findByRole('button',{name:'Select Scout 1'});
  expect(api.renameRosterUnit).toHaveBeenCalledWith(1,4,'Scout',expect.any(AbortSignal));
  fireEvent.change(screen.getByLabelText('Unit name'),{target:{value:''}});
  fireEvent.click(screen.getByRole('button',{name:'Save name'}));
  await screen.findByRole('button',{name:'Select Yeoman 1'});
  api.duplicateRosterUnit.mockResolvedValue({...view,units:[saved,{...saved,id:8}]});
  fireEvent.click(screen.getByRole('button',{name:'Duplicate unit'}));
  await screen.findByRole('button',{name:'Select Yeoman 2'});
  expect(screen.getByRole('button',{name:'Select Yeoman 2'}).getAttribute('aria-pressed')).toBe('true');
  expect(api.duplicateRosterUnit).toHaveBeenCalledWith(1,4,expect.any(AbortSignal));
});
