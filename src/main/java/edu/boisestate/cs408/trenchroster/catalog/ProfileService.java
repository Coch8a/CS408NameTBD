package edu.boisestate.cs408.trenchroster.catalog;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

@Service
public class ProfileService {
    private final JdbcTemplate jdbc;
    private final edu.boisestate.cs408.trenchroster.roster.WarbandService warbands;

    public ProfileService(JdbcTemplate jdbc,edu.boisestate.cs408.trenchroster.roster.WarbandService warbands) { this.jdbc = jdbc; this.warbands=warbands; }

    public Optional<Profile<UnitStats>> unit(long id) {
        var rows = jdbc.query("""
                SELECT p.*,s.title,s.version,s.url,
                       COALESCE(SUM(ep.armour_modifier),0) AS armour,
                       COALESCE(MAX(ep.minimum_base_mm),0) AS minimum_base_mm,
                       MIN(ep.charge_bonus) AS charge_bonus,FALSE AS heavy,FALSE AS strong
                FROM unit_profiles p JOIN rule_sources s ON s.code=p.source_code
                LEFT JOIN unit_equipment_rules ur ON ur.unit_id=p.unit_id AND ur.default_selected=TRUE
                LEFT JOIN equipment_profiles ep ON ep.equipment_id=ur.equipment_id
                WHERE p.unit_id=?
                GROUP BY p.unit_id,p.movement_inches,p.movement_type,p.ranged_dice,p.melee_dice,
                         p.innate_armour,p.base_mm,p.source_code,p.source_page,s.title,s.version,s.url
                """, (row, index) -> new Profile<>(unitStats(row), List.of(), source(row)), id);
        return rows.stream().findFirst().map(profile -> new Profile<>(profile.stats(), rules("""
                SELECT r.*,s.title,s.version,s.url FROM unit_profile_rules link
                JOIN profile_rules r ON r.code=link.rule_code JOIN rule_sources s ON s.code=r.source_code
                WHERE link.unit_id=? ORDER BY r.kind,r.name,r.code
                """, id), profile.source()));
    }

    public Optional<Profile<EquipmentStats>> equipment(long id) {
        var rows = jdbc.query("""
                SELECT p.*,e.hands,s.title,s.version,s.url FROM equipment_profiles p
                JOIN equipment e ON e.id=p.equipment_id JOIN rule_sources s ON s.code=p.source_code
                WHERE p.equipment_id=?
                """, (row, index) -> new Profile<>(new EquipmentStats(row.getObject("range_inches", Integer.class),
                row.getBoolean("melee"), row.getInt("hands"), row.getInt("ranged_dice"), row.getInt("melee_dice"),
                row.getInt("armour_modifier")), List.of(), source(row)), id);
        return rows.stream().findFirst().map(profile -> new Profile<>(profile.stats(), rules("""
                SELECT r.*,s.title,s.version,s.url FROM equipment_profile_rules link
                JOIN profile_rules r ON r.code=link.rule_code JOIN rule_sources s ON s.code=r.source_code
                WHERE link.equipment_id=? ORDER BY r.kind,r.name,r.code
                """, id), profile.source()));
    }

    public Map<Long, UnitStats> rosterStats(long ownerId, long rosterId, long entryId) {
        Map<Long, UnitStats> result = new HashMap<>();
        jdbc.query("""
                SELECT ru.id,p.movement_inches,p.movement_type,COALESCE(v.ranged_dice,p.ranged_dice) AS ranged_dice,
                       COALESCE(v.melee_dice,p.melee_dice)+COALESCE(SUM(CASE WHEN e.name='Anfarro (Warriors Crown)' THEN 1 ELSE 0 END),0) AS melee_dice,p.innate_armour,p.base_mm,
                       COALESCE(SUM(ep.armour_modifier*re.quantity),0) AS armour,
                       COALESCE(MAX(ep.minimum_base_mm),0) AS minimum_base_mm,MIN(CASE WHEN r.variant_code='alba' AND e.name='Machine Armour' THEN 'D6' ELSE ep.charge_bonus END) AS charge_bonus,
                       MAX(CASE WHEN e.heavy AND NOT (
                           (e.equipment_type='Melee weapon' AND drill.rule_code IS NOT NULL AND r.variant_code<>'prussia')
                           OR (e.name='Satchel Charge' AND demolition.rule_code IS NOT NULL)
                       ) THEN 1 ELSE 0 END)>0 AS heavy,
                       EXISTS (SELECT 1 FROM unit_profile_rules link
                               WHERE link.unit_id=ru.unit_id AND link.rule_code='strong') OR (r.variant_code='alba' AND u.name IN ('Lieutenant','Shock Trooper')) AS strong
                FROM roster_units ru JOIN rosters r ON r.id=ru.roster_id JOIN unit_profiles p ON p.unit_id=ru.unit_id
                JOIN units u ON u.id=ru.unit_id LEFT JOIN unit_variant_rules v ON v.unit_id=u.id AND v.variant_code=r.variant_code
                LEFT JOIN roster_equipment re ON re.roster_unit_id=ru.id
                LEFT JOIN equipment e ON e.id=re.equipment_id
                LEFT JOIN equipment_profiles ep ON ep.equipment_id=re.equipment_id
                LEFT JOIN unit_profile_rules drill ON drill.unit_id=ru.unit_id AND drill.rule_code='assault-drill'
                LEFT JOIN unit_profile_rules demolition ON demolition.unit_id=ru.unit_id AND demolition.rule_code='battlefield-demolition'
                WHERE ru.roster_id=? AND r.user_id=? AND (?=0 OR ru.id=?)
                GROUP BY ru.id,ru.unit_id,r.variant_code,u.name,v.ranged_dice,v.melee_dice,p.movement_inches,p.movement_type,p.ranged_dice,p.melee_dice,p.innate_armour,p.base_mm
                """, (RowCallbackHandler) row -> result.put(row.getLong("id"), unitStats(row)), rosterId, ownerId, entryId, entryId);
        return result;
    }

    private record Context(long unitId,String name,String variant) {}

    private Context context(long owner,long roster,long entry) {
        var rows=jdbc.query("""
                SELECT u.id,u.name,r.variant_code FROM roster_units ru JOIN units u ON u.id=ru.unit_id
                JOIN rosters r ON r.id=ru.roster_id WHERE ru.id=? AND r.id=? AND r.user_id=?
                """,(r,i)->new Context(r.getLong("id"),r.getString("name"),r.getString("variant_code")),entry,roster,owner);
        if(rows.isEmpty()) throw new edu.boisestate.cs408.trenchroster.roster.RosterUnitService.MissingRosterUnit();
        return rows.getFirst();
    }

    public Profile<UnitStats> rosterUnit(long owner,long roster,long entry) {
        var context=context(owner,roster,entry);
        var original=unit(context.unitId()).orElseThrow();
        var rules=new java.util.ArrayList<>(original.rules());
        String variant=context.variant(),name=context.name();
        if(variant.equals("eire")) {
            if(name.equals("Lieutenant")) {
                rules.removeIf(r -> r.code().equals("hold-fire"));
                add(rules,"skirmisher","SKIRMISHER","When charged and not within 1 inch of an enemy, evade D3 inches, ending over 1 inch from enemies.",38);
            }
            if(name.equals("Trench Cleric")) {
                rules.removeIf(r -> r.code().equals("onward-christian-soldiers"));
                add(rules,"away-serpents","Away Serpents!","Risky action: choose an enemy within 12 inches; −1 die for a base of 40 mm or larger. Success takes it Down.",38);
            }
        }
        if((variant.equals("papal") || variant.equals("eire")) && name.equals("Trench Cleric") || name.equals("Holy Warrior"))
            add(rules,"arise-healed","Arise and be Healed!","Risky action: self or ally within 3 inches stands and removes up to D3 Blood/Infection Markers.",name.equals("Holy Warrior")?43:variant.equals("papal")?35:38);
        if(name.equals("Holy Warrior")) add(rules,"blessed-psalm","Blessed Psalm","Action: transfer one Blessing Marker to a friendly model; no roll.",43);
        if(!warbands.trenchMoles(variant)) rules.removeIf(r -> r.code().equals("trench-moles"));
        if(variant.equals("abyssinia") && name.equals("Mechanized Heavy Infantry")) {
            rules.removeIf(r -> r.code().equals("included-armour"));
            add(rules,"included-armour","Included armour","Reinforced Armour is included; Machine Armour is unavailable.",43);
        }
        if(variant.equals("papal") && name.equals("Trench Cleric")) add(rules,"leader","LEADER","The Trench Cleric leads this warband.",35);
        if(variant.equals("prussia")) rules.removeIf(r -> r.code().equals("assault-drill"));
        if(warbands.strong(variant,name,false)) add(rules,"strong","STRONG","Ignore HEAVY movement effects; one non-CUMBERSOME two-handed melee weapon uses one hand.",39);
        if(variant.equals("abyssinia") && java.util.Set.of("Lieutenant","Yeoman").contains(name))
            add(rules,"short-range","Short-Range Marksmanship","At short range, +1 ranged die unless the weapon is a grenade or HEAVY.",44);
        for(var option:warbands.options(variant,name,roster,entry)) if(option.selected()) add(rules,"upgrade-"+option.code(),option.name(),option.summary(),option.page());
        return new Profile<>(rosterStats(owner,roster,entry).get(entry),List.copyOf(rules),original.source());
    }

    public Profile<EquipmentStats> rosterEquipment(long owner,long roster,long entry,long equipmentId) {
        var context=context(owner,roster,entry);
        var original=equipment(equipmentId).orElseThrow(() -> new edu.boisestate.cs408.trenchroster.roster.RosterUnitService.MissingRosterUnit());
        var stats=original.stats();
        String type=jdbc.queryForObject("SELECT equipment_type FROM equipment WHERE id=?",String.class,equipmentId);
        if(context.variant().equals("prussia") && type.equals("Grenade") && stats.rangeInches()!=null)
            stats=new EquipmentStats(stats.rangeInches()+4,stats.melee(),stats.hands(),stats.rangedDice(),stats.meleeDice(),stats.armourModifier());
        var rules=new java.util.ArrayList<>(original.rules());
        String name=jdbc.queryForObject("SELECT name FROM equipment WHERE id=?",String.class,equipmentId);
        if(!context.variant().equals("standard")) {
            var limits=jdbc.queryForList("SELECT warband_limit FROM variant_equipment_rules WHERE variant_code=? AND equipment_id=?",Integer.class,context.variant(),equipmentId);
            if(!limits.isEmpty() && limits.getFirst()!=null) {
                rules.removeIf(r -> r.code().startsWith("limit-"));
                add(rules,"variant-limit","Warband limit "+limits.getFirst(),"Maximum "+limits.getFirst()+" per warband.",warbands.variants().stream().filter(v -> v.code().equals(context.variant())).findFirst().orElseThrow().page());
            }
            if(context.variant().equals("prussia") && name.equals("Automatic Pistol")) rules.removeIf(r -> r.code().equals("elite-only"));
            if(java.util.Set.of("Reinforced Armour","Machine Armour").contains(name)) {
                String access=switch(context.variant()) {
                    case "eire" -> "Mechanized Heavy Infantry only.";
                    case "alba","prussia" -> "Lieutenant or Mechanized Heavy Infantry only.";
                    case "abyssinia" -> name.equals("Machine Armour") ? "ELITE only; unavailable to Mechanized Heavy Infantry." : "";
                    default -> "";
                };
                if(!access.isEmpty()) {
                    rules.removeIf(r -> r.code().equals("armour-access"));
                    add(rules,"armour-access","Armour access",access,warbands.variants().stream().filter(v -> v.code().equals(context.variant())).findFirst().orElseThrow().page());
                }
            }
        }
        if(context.variant().equals("alba") && name.equals("Machine Armour")) {
            rules.removeIf(r -> r.code().equals("bulky"));
            add(rules,"bulky","Bulky","Minimum 40 mm base; D6 charge bonus; cannot use a Trench Shield.",39);
            add(rules,"celtic-armour","Celtic Machine Armour","Charge bonus: D6.",39);
        }
        return new Profile<>(stats,List.copyOf(rules),original.source());
    }

    private void add(java.util.List<Rule> rules,String code,String name,String summary,int page) {
        if(rules.stream().noneMatch(r -> r.code().equals(code))) rules.add(new Rule(code,name,"ability",summary,
                new Source("Warbands of Trench Crusade","1.0.2",edu.boisestate.cs408.trenchroster.roster.WarbandService.SOURCE,page)));
    }

    private List<Rule> rules(String sql, long id) {
        return jdbc.query(sql, (row, index) -> new Rule(row.getString("code"), row.getString("name"),
                row.getString("kind"), row.getString("summary"), source(row)), id);
    }

    private static UnitStats unitStats(ResultSet row) throws SQLException {
        String charge = row.getString("charge_bonus");
        if (row.getBoolean("heavy") && !row.getBoolean("strong")) charge = "0";
        return new UnitStats(row.getInt("movement_inches"), row.getString("movement_type"),
                row.getInt("ranged_dice"), row.getInt("melee_dice"), row.getInt("innate_armour") + row.getInt("armour"),
                Math.max(row.getInt("base_mm"), row.getInt("minimum_base_mm")), charge == null ? "D6" : charge);
    }

    private static Source source(ResultSet row) throws SQLException {
        return new Source(row.getString("title"), row.getString("version"), row.getString("url"), row.getInt("source_page"));
    }

    public record Source(String title, String version, String url, int page) {}
    public record Rule(String code, String name, String kind, String summary, Source source) {}
    public record Profile<T>(T stats, List<Rule> rules, Source source) {}
    public record UnitStats(int movementInches, String movementType, int rangedDice, int meleeDice,
                            int armourModifier, int baseMm, String chargeBonus) {}
    public record EquipmentStats(Integer rangeInches, boolean melee, int hands, int rangedDice, int meleeDice,
                                 int armourModifier) {}
}
