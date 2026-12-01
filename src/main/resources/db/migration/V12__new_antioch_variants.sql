CREATE TABLE warband_variants (
    code VARCHAR(30) PRIMARY KEY, name VARCHAR(120) NOT NULL, default_ducats INTEGER NOT NULL,
    default_glory INTEGER NOT NULL, source_page INTEGER NOT NULL
);
INSERT INTO warband_variants VALUES
('standard','Standard New Antioch',700,0,23),
('papal','Papal States Intervention Force',500,11,35),
('eire','Éire Rangers',700,0,37),
('alba','Kingdom of Alba Assault Detachment',700,0,39),
('prussia','Stoßtruppen of the Free State of Prussia',700,0,41),
('abyssinia','Expeditionary Forces of Abyssinia',700,0,43);
ALTER TABLE rosters ADD COLUMN variant_code VARCHAR(30) NOT NULL DEFAULT 'standard' REFERENCES warband_variants(code);
ALTER TABLE units ADD COLUMN variant_code VARCHAR(30) REFERENCES warband_variants(code);
ALTER TABLE equipment ADD COLUMN variant_code VARCHAR(30) REFERENCES warband_variants(code);
CREATE TABLE warband_rules (
    variant_code VARCHAR(30) NOT NULL REFERENCES warband_variants(code),
    code VARCHAR(40) NOT NULL, name VARCHAR(100) NOT NULL, summary VARCHAR(700) NOT NULL,
    source_page INTEGER NOT NULL, PRIMARY KEY (variant_code,code)
);
INSERT INTO warband_rules VALUES
('standard','fireteams','Fireteams','Two pairs; each pair activates together.',23),
('standard','concentrated-attack','Concentrated Attack','Spend 3 Blood Markers after both partners hit one target to roll Bloodbath.',23),
('papal','far-from-home','Far from Home','Trench Moles unavailable.',35),
('papal','lector','Lector','A Trench Cleric leads; Lieutenant optional.',35),
('papal','specialist-force','Specialist Force','Campaign start: 500 ducats and 11 Glory. Reinforcements: +4 Glory; threshold −200 ducats. One-off budgets: −200 ducats, +11 Glory.',35),
('papal','supreme-blessing','Supreme Blessing','One starting Crucifix is required and free; replacements cost 3 Glory.',35),
('papal','swiss-guard','Swiss Guard','Free NEGATE FEAR: Lieutenant and four others.',35),
('eire','anointed-ammunition','Anointed Ammunition','Armour-Piercing Bullets: 5 ducats, limit 2.',37),
('eire','berserker','Berserker','One Lieutenant or Fianna: +15 ducats; no armour, no Blood Markers; NEGATE FEAR.',37),
('eire','carnyx','Carnyx','One instrument gains FEAR free.',37),
('eire','fianna','Fianna','Shock Trooper: +10 ducats; INFILTRATOR and SKIRMISHER.',37),
('eire','saint-patrick','Followers of Saint Patrick','Patron: Learned Saint.',37),
('eire','hit-run','Hit & Run Tactics','Retreating models: −1 enemy melee attack die.',37),
('eire','light-infantry','Light Infantry','Heavy Infantry limit 1, Engineers 4, Satchel Charges 4, Great Swords/Axes 3. Restricted heavy weapons and armour.',38),
('eire','loose-formation','Loose Formation','Lieutenant replaces Hold Your Fire! with SKIRMISHER.',38),
('eire','strong-faith','Strong in Faith','Clerics limit 2; replace Onward Christian Soldiers! with healing and Away Serpents!',38),
('alba','bagpipes','Bagpipes','One instrument gains an 8-inch NEGATE FEAR aura free.',39),
('alba','brave','Brave','Morale: +1 die.',39),
('alba','celtic-armour','Celtic Machine Armour','Machine Armour charge bonus: D6.',39),
('alba','claymore-smiths','Claymore Smiths','Great Sword/Axe: 7 ducats.',39),
('alba','cold-steel','Cold Steel','First purchase of each melee weapon is half price, rounded up.',39),
('alba','dum-dum','Dum-Dum Ammunition','Dum-Dum Bullets: 5 ducats, limit 3.',39),
('alba','highland-strength','Highland Strength','Lieutenant and Shock Troopers gain STRONG.',39),
('alba','light-armour','Lightly-armoured','Reinforced and Machine Armour: Lieutenant or Heavy Infantry.',40),
('alba','melee-focus','Melee-focused','Heavy Infantry: ranged +0, melee +1.',40),
('alba','rampant-charge','Rampant Charge','Ignore Defended Obstacle.',40),
('alba','strained-supply','Strained Supply','Automatic Shotguns, Grenade Launchers, Machine Guns, Sniper Rifles and SMGs: limit 1 each.',40),
('prussia','athleticism','Athleticism','Lieutenant and Shock Troopers: +5 ducats for +1 die on risky Dash.',41),
('prussia','fireteams','Expert Fireteams','Three Fireteams permitted.',41),
('prussia','feldkaplane','Feldkaplane','Clerics can buy Holy Smoke.',41),
('prussia','forward-positions','Forward Positions','Two Shock Troopers: +10 ducats each for INFILTRATOR.',41),
('prussia','light-armour','Lightly-armoured','Reinforced and Machine Armour: Lieutenant or Heavy Infantry.',41),
('prussia','light-melee','Light Melee','Shock Troopers lose Assault Drill.',41),
('prussia','masters-grenade','Masters of the Grenade','Grenade range: +4 inches.',41),
('prussia','specialised-equipment','Specialised Equipment','SMG limit 4, Machine Gun limit 1; Automatic Pistols unrestricted by Elite. Grenade Launchers and Martyrdom Pills unavailable.',41),
('prussia','troop-selection','Troop Selection','Shock Troopers 2–8; Priest and Heavy Infantry limit 1; no Trench Moles.',42),
('abyssinia','healers','Abyssinian Healers','Medics and Misericordia: limit 2.',43),
('abyssinia','chieftain-panoply','Chieftain Panoply','Heavy Infantry cannot take Machine Armour.',43),
('abyssinia','faith-ethiopia','Faith of Ethiopia','Sniper Priests unavailable.',43),
('abyssinia','holy-warriors','Holy Warriors','Two Holy Warriors, plus one Cleric permitted.',43),
('abyssinia','short-range','Short-Range Marksmanship','Lieutenant and Yeomen: +1 ranged die at short range, excluding grenades and HEAVY.',44),
('abyssinia','vanguard-forces','Vanguard Forces','No Trench Moles. Four Yeomen can buy Flanking for +5 each.',44),
('abyssinia','warrior-nobles','Warrior Nobles','Shock Troopers and Elite can buy Chewa for +5.',44),
('abyssinia','mobile-warfare','Weapons of Mobile Warfare','Maximum three HEAVY ranged weapons.',44);
CREATE TABLE unit_variant_rules (
    variant_code VARCHAR(30) NOT NULL REFERENCES warband_variants(code),
    unit_id BIGINT NOT NULL REFERENCES units(id),
    minimum_count INTEGER, maximum_count INTEGER, role VARCHAR(50), ranged_dice INTEGER, melee_dice INTEGER,
    PRIMARY KEY (variant_code,unit_id)
);
INSERT INTO units (faction_id,name,base_cost,unit_type,unit_limit,variant_code)
SELECT id,'Holy Warrior',60,'Elite',2,'abyssinia' FROM factions WHERE slug='new-antioch';
INSERT INTO unit_profiles
SELECT u.id,6,'Infantry',1,1,0,32,'warbands',43 FROM units u WHERE u.name='Holy Warrior';
INSERT INTO unit_profile_rules SELECT u.id,r.rule_code FROM units u CROSS JOIN unit_profile_rules r
JOIN units cleric ON cleric.id=r.unit_id
WHERE u.name='Holy Warrior' AND cleric.name='Trench Cleric';

INSERT INTO unit_variant_rules (variant_code,unit_id,minimum_count,maximum_count,role,ranged_dice,melee_dice)
SELECT v.variant,u.id,v.minimum,v.maximum,v.role,v.ranged,v.melee FROM units u JOIN (VALUES
    ('papal','Lieutenant',0,1,CAST(NULL AS VARCHAR),CAST(NULL AS INTEGER),CAST(NULL AS INTEGER)),
    ('papal','Trench Cleric',1,1,'Leader',NULL,NULL),
    ('eire','Trench Cleric',0,2,NULL,NULL,NULL),
    ('eire','Combat Engineer',0,4,NULL,NULL,NULL),
    ('eire','Mechanized Heavy Infantry',0,1,NULL,NULL,NULL),
    ('alba','Mechanized Heavy Infantry',0,3,NULL,0,1),
    ('prussia','Shock Trooper',2,8,NULL,NULL,NULL),
    ('prussia','Sniper Priest',0,1,NULL,NULL,NULL),
    ('prussia','Mechanized Heavy Infantry',0,1,NULL,NULL,NULL),
    ('abyssinia','Sniper Priest',0,0,NULL,NULL,NULL),
    ('abyssinia','Combat Medic',0,2,NULL,NULL,NULL)
) v(variant,name,minimum,maximum,role,ranged,melee) ON v.name=u.name
JOIN factions f ON f.id=u.faction_id WHERE f.slug='new-antioch';

CREATE TABLE variant_equipment_rules (
    variant_code VARCHAR(30) NOT NULL REFERENCES warband_variants(code),
    equipment_id BIGINT NOT NULL REFERENCES equipment(id),
    cost_override INTEGER, warband_limit INTEGER, PRIMARY KEY (variant_code,equipment_id)
);
CREATE TABLE unit_upgrades (
    code VARCHAR(40) PRIMARY KEY, variant_code VARCHAR(30) NOT NULL REFERENCES warband_variants(code),
    name VARCHAR(100) NOT NULL, cost INTEGER NOT NULL CHECK (cost>=0), warband_limit INTEGER,
    summary VARCHAR(500) NOT NULL, source_page INTEGER NOT NULL
);
INSERT INTO unit_upgrades VALUES
('swiss-guard','papal','Swiss Guard',0,4,'NEGATE FEAR.',35),
('fianna','eire','Fianna',10,NULL,'INFILTRATOR, SKIRMISHER.',37),
('berserker','eire','Berserker',15,1,'NEGATE FEAR; no Blood Markers or armour.',37),
('carnyx','eire','Carnyx',0,1,'Instrument gains FEAR.',37),
('bagpipes','alba','Bagpipes',0,1,'Allies within 8 inches gain NEGATE FEAR.',39),
('rapid-assault','prussia','Rapid Assault',5,NULL,'+1 die on risky Dash.',41),
('forward-positions','prussia','Forward Positions',10,2,'INFILTRATOR.',41),
('vanguard','abyssinia','Vanguard',5,4,'Flanking: deploy at an edge, 8 inches from enemies, before infiltrators.',44),
('chewa','abyssinia','Chewa',5,NULL,'Melee: +1 die per ally within 1 inch of target, maximum +2.',44);
CREATE TABLE roster_unit_upgrades (
    roster_unit_id BIGINT NOT NULL REFERENCES roster_units(id) ON DELETE CASCADE,
    upgrade_code VARCHAR(40) NOT NULL REFERENCES unit_upgrades(code),
    PRIMARY KEY (roster_unit_id,upgrade_code)
);

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Supreme Pontiff’s Crucifix',3,'Equipment','glory',0,1,FALSE,FALSE,'','papal',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'warbands',36 FROM equipment WHERE name='Supreme Pontiff’s Crucifix' AND variant_code='papal';
INSERT INTO profile_rules VALUES ('variant-supreme-pontiffs-crucifix','Inspiring Relic','ability','Failed risky rolls do not end the bearer’s activation.','warbands',36);
INSERT INTO equipment_profile_rules SELECT id,'variant-supreme-pontiffs-crucifix' FROM equipment WHERE name='Supreme Pontiff’s Crucifix' AND variant_code='papal';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Armour-Piercing Bullets',5,'Equipment','ducats',0,2,FALSE,FALSE,'ammunition','eire',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'core',81 FROM equipment WHERE name='Armour-Piercing Bullets' AND variant_code='eire';
INSERT INTO profile_rules VALUES ('variant-armour-piercing-bullets','Armour-Piercing Ammunition','ability','Consumable: one ranged weapon without BLAST, FIRE, GAS or SHRAPNEL reduces enemy armour by one.','core',81);
INSERT INTO equipment_profile_rules SELECT id,'variant-armour-piercing-bullets' FROM equipment WHERE name='Armour-Piercing Bullets' AND variant_code='eire';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Dum-Dum Bullets',5,'Equipment','ducats',0,3,FALSE,FALSE,'ammunition','alba',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'core',82 FROM equipment WHERE name='Dum-Dum Bullets' AND variant_code='alba';
INSERT INTO profile_rules VALUES ('variant-dum-dum-bullets','Dum-Dum Ammunition','ability','Consumable: one ranged weapon without BLAST, FIRE, GAS or SHRAPNEL gains CRITICAL.','core',82);
INSERT INTO equipment_profile_rules SELECT id,'variant-dum-dum-bullets' FROM equipment WHERE name='Dum-Dum Bullets' AND variant_code='alba';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Lochaber Axe',20,'Melee weapon','ducats',2,NULL,TRUE,TRUE,'','alba',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,TRUE,'warbands',40 FROM equipment WHERE name='Lochaber Axe' AND variant_code='alba';
INSERT INTO profile_rules VALUES ('variant-lochaber-axe','Lochaber Axe','ability','+2 injury dice; BLOCK, CRITICAL, CUMBERSOME, HEAVY.','warbands',40);
INSERT INTO equipment_profile_rules SELECT id,'variant-lochaber-axe' FROM equipment WHERE name='Lochaber Axe' AND variant_code='alba';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Tank-Splitter Sword',15,'Melee weapon','ducats',2,2,FALSE,TRUE,'','prussia',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,TRUE,'warbands',42 FROM equipment WHERE name='Tank-Splitter Sword' AND variant_code='prussia';
INSERT INTO profile_rules VALUES ('variant-tank-splitter-sword','Melt Armour','ability','+1 injury die; CRITICAL, CUMBERSOME. Against armour or shields, set one attack die to 6. Ignores Dragonslayer.','warbands',42);
INSERT INTO equipment_profile_rules SELECT id,'variant-tank-splitter-sword' FROM equipment WHERE name='Tank-Splitter Sword' AND variant_code='prussia';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Holy Smoke',15,'Equipment','ducats',0,NULL,FALSE,FALSE,'','prussia',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'warbands',42 FROM equipment WHERE name='Holy Smoke' AND variant_code='prussia';
INSERT INTO profile_rules VALUES ('variant-holy-smoke','Chemical Incense','ability','Consumable: grants NEGATE FEAR and −1 incoming injury die for the game.','warbands',42);
INSERT INTO equipment_profile_rules SELECT id,'variant-holy-smoke' FROM equipment WHERE name='Holy Smoke' AND variant_code='prussia';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Shotel',5,'Melee weapon','ducats',1,NULL,FALSE,FALSE,'','abyssinia',2
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,TRUE,'warbands',45 FROM equipment WHERE name='Shotel' AND variant_code='abyssinia';
INSERT INTO profile_rules VALUES ('variant-shotel','Bypass Shield','ability','CRITICAL; ignores injury dice and modifiers from shields.','warbands',45);
INSERT INTO equipment_profile_rules SELECT id,'variant-shotel' FROM equipment WHERE name='Shotel' AND variant_code='abyssinia';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Anfarro (Warriors Crown)',10,'Equipment','ducats',0,6,FALSE,FALSE,'headgear','abyssinia',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'warbands',46 FROM equipment WHERE name='Anfarro (Warriors Crown)' AND variant_code='abyssinia';
INSERT INTO profile_rules VALUES ('variant-anfarro-warriors-crown','Token of Honour','ability','NEGATE FEAR; +1 melee die.','warbands',46);
INSERT INTO equipment_profile_rules SELECT id,'variant-anfarro-warriors-crown' FROM equipment WHERE name='Anfarro (Warriors Crown)' AND variant_code='abyssinia';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Tabot',4,'Equipment','glory',0,1,FALSE,FALSE,'','abyssinia',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'warbands',46 FROM equipment WHERE name='Tabot' AND variant_code='abyssinia';
INSERT INTO profile_rules VALUES ('variant-tabot','Virtuous Rewards','ability','Gain a Blessing Marker when an ally removes Blood or Infection Markers.','warbands',46);
INSERT INTO equipment_profile_rules SELECT id,'variant-tabot' FROM equipment WHERE name='Tabot' AND variant_code='abyssinia';

INSERT INTO equipment (faction_id,name,cost,equipment_type,currency,hands,warband_limit,heavy,cumbersome,slot,variant_code,max_per_model)
SELECT id,'Holy Water of Lalibela',3,'Equipment','ducats',0,5,FALSE,FALSE,'','abyssinia',1
FROM factions WHERE slug='new-antioch';
INSERT INTO equipment_profiles (equipment_id,melee,source_code,source_page)
SELECT id,FALSE,'warbands',46 FROM equipment WHERE name='Holy Water of Lalibela' AND variant_code='abyssinia';
INSERT INTO profile_rules VALUES ('variant-holy-water-of-lalibela','Healing Waters','ability','Consumable; +1 die for actions removing Blood or Infection Markers.','warbands',46);
INSERT INTO equipment_profile_rules SELECT id,'variant-holy-water-of-lalibela' FROM equipment WHERE name='Holy Water of Lalibela' AND variant_code='abyssinia';

INSERT INTO variant_equipment_rules
SELECT v.variant,e.id,v.cost,v.cap FROM equipment e JOIN (VALUES
('papal','Supreme Pontiff’s Crucifix',0,1),
('eire','Satchel Charge',NULL,4),
('eire','Great Sword/Axe',NULL,3),
('alba','Great Sword/Axe',7,NULL),
('alba','Automatic Shotgun',NULL,1),
('alba','Grenade Launcher',NULL,1),
('alba','Machine Gun',NULL,1),
('alba','Sniper Rifle',NULL,1),
('alba','Submachine Gun',NULL,1),
('prussia','Submachine Gun',NULL,4),
('prussia','Machine Gun',NULL,1),
('abyssinia','Misericordia',NULL,2)) v(variant,name,cost,cap) ON v.name=e.name JOIN factions f ON f.id=e.faction_id
WHERE f.slug='new-antioch';
INSERT INTO unit_equipment_rules (unit_id,equipment_id,cost_override,included_in_recruitment,default_selected,limit_exempt,fixed_loadout)
SELECT holy.id,r.equipment_id,r.cost_override,r.included_in_recruitment,r.default_selected,r.limit_exempt,r.fixed_loadout
FROM units holy CROSS JOIN unit_equipment_rules r JOIN units cleric ON cleric.id=r.unit_id
WHERE holy.name='Holy Warrior' AND cleric.name='Trench Cleric';
INSERT INTO unit_equipment_rules (unit_id,equipment_id)
SELECT u.id,e.id FROM units u JOIN equipment e ON e.faction_id=u.faction_id
JOIN factions f ON f.id=u.faction_id WHERE f.slug='new-antioch'
AND (e.variant_code IS NOT NULL OR (e.name='Automatic Pistol' AND u.unit_type NOT IN ('Elite','Leader')))
AND NOT EXISTS (SELECT 1 FROM unit_equipment_rules r WHERE r.unit_id=u.id AND r.equipment_id=e.id);
CREATE VIEW roster_kit_prices AS
SELECT b.*,
       b.base_price*b.quantity - CASE WHEN b.variant_code='alba' AND b.equipment_type='Melee weapon'
           AND b.purchase_order=1 THEN CAST(FLOOR(b.base_price/2.0) AS INTEGER) ELSE 0 END AS line_price
FROM (
    SELECT re.id,ru.roster_id,ru.id AS roster_unit_id,re.equipment_id,re.quantity,e.name,e.currency,e.equipment_type,
           COALESCE(v.cost_override,r.cost_override,e.cost) AS base_price,roster.variant_code,
           ROW_NUMBER() OVER (PARTITION BY ru.roster_id,re.equipment_id ORDER BY ru.id,re.id) AS purchase_order
    FROM roster_equipment re JOIN roster_units ru ON ru.id=re.roster_unit_id JOIN rosters roster ON roster.id=ru.roster_id
    JOIN equipment e ON e.id=re.equipment_id
    LEFT JOIN unit_equipment_rules r ON r.unit_id=ru.unit_id AND r.equipment_id=e.id
    LEFT JOIN variant_equipment_rules v ON v.variant_code=roster.variant_code AND v.equipment_id=e.id
) b;
