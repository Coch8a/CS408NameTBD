export const unitLabel = unit => unit.customName || (unit.trenchMole ? 'Trench Mole' : unit.name);
export const unitIdentity = unit => unit.trenchMole ? 'Trench Mole (Yeoman)' : unit.name;
