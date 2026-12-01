package edu.boisestate.cs408.trenchroster.roster;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class WarbandService {
    public static final String SOURCE = "https://www.trenchcrusade.com/app/uploads/2026/09/Warbands-of-Trench-Crusade.pdf";
    private final JdbcTemplate jdbc;

    public WarbandService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<Variant> variants() {
        return jdbc.query("SELECT * FROM warband_variants ORDER BY source_page",
                (r,i) -> new Variant(r.getString("code"),r.getString("name"),
                        r.getInt("default_ducats"),r.getInt("default_glory"),r.getInt("source_page")));
    }

    public String code(long rosterId) {
        return jdbc.queryForObject("SELECT variant_code FROM rosters WHERE id=?",String.class,rosterId);
    }

    public void checkCode(String code) {
        if (code == null || jdbc.queryForObject("SELECT COUNT(*) FROM warband_variants WHERE code=?",Integer.class,code)!=1)
            invalid("Choose a valid New Antioch warband.");
    }

    public View view(String code) {
        return new View(code,variants(),jdbc.query("""
                SELECT b.name,b.summary,b.source_page FROM warband_rules b
                WHERE b.variant_code=? OR (b.variant_code='standard' AND NOT EXISTS
                    (SELECT 1 FROM warband_rules v WHERE v.variant_code=? AND v.code=b.code)) ORDER BY b.source_page,b.code
                """,(r,i) -> new Rule(r.getString("name"),r.getString("summary"),SOURCE,r.getInt("source_page")),code,code));
    }

    public List<UnitRule> units(String code, long factionId) {
        return jdbc.query("""
                SELECT u.id,u.name,COALESCE(v.role,u.unit_type) AS role,u.base_cost,
                       CASE WHEN ?='abyssinia' AND u.name='Mechanized Heavy Infantry' THEN 0 ELSE u.alternate_cost END AS alternate,
                       COALESCE(v.minimum_count,u.unit_minimum) AS minimum_count,
                       COALESCE(v.maximum_count,u.unit_limit) AS maximum_count
                FROM units u LEFT JOIN unit_variant_rules v ON v.unit_id=u.id AND v.variant_code=?
                WHERE u.faction_id=? AND (u.variant_code IS NULL OR u.variant_code=?) ORDER BY u.id
                """,(r,i) -> new UnitRule(r.getLong("id"),r.getString("name"),r.getString("role"),
                        r.getInt("base_cost"),r.getInt("alternate"),r.getInt("minimum_count"),
                        r.getObject("maximum_count",Integer.class)),code,code,factionId,code);
    }

    public String role(String code,String name,String base) {
        return code.equals("papal") && name.equals("Trench Cleric") ? "Leader" : base;
    }

    public boolean trenchMoles(String code) { return !Set.of("papal","prussia","abyssinia").contains(code); }

    public boolean strong(String code,String unit,boolean original) {
        return original || (code.equals("alba") && Set.of("Lieutenant","Shock Trooper").contains(unit));
    }

    public Set<String> selected(long entryId) {
        return new HashSet<>(jdbc.queryForList(
                "SELECT upgrade_code FROM roster_unit_upgrades WHERE roster_unit_id=?",String.class,entryId));
    }

    public List<Upgrade> upgrades(String code) {
        return jdbc.query("SELECT * FROM unit_upgrades WHERE variant_code=? ORDER BY source_page,code",
                (r,i) -> new Upgrade(r.getString("code"),r.getString("name"),r.getInt("cost"),
                        r.getObject("warband_limit",Integer.class),r.getString("summary"),r.getInt("source_page")),code);
    }

    public List<UpgradeOption> options(String code,String unit,long rosterId,long entryId) {
        var selected=selected(entryId);
        return upgrades(code).stream().filter(u -> eligible(u.code(),unit)).map(u -> {
            var next=new HashSet<>(selected);
            if (next.contains(u.code())) next.remove(u.code()); else next.add(u.code());
            String issue=upgradeIssue(code,unit,rosterId,entryId,next);
            return new UpgradeOption(u.code(),u.name(),u.cost(),selected.contains(u.code()),issue.isEmpty(),issue,u.summary(),SOURCE,u.page());
        }).toList();
    }

    public boolean eligible(String code,String unit) {
        return switch(code) {
            case "swiss-guard" -> !unit.equals("Holy Warrior");
            case "fianna","forward-positions" -> unit.equals("Shock Trooper");
            case "berserker","rapid-assault" -> Set.of("Lieutenant","Shock Trooper").contains(unit);
            case "vanguard" -> unit.equals("Yeoman");
            case "chewa" -> Set.of("Lieutenant","Sniper Priest","Trench Cleric","Holy Warrior","Shock Trooper").contains(unit);
            case "bagpipes","carnyx" -> true;
            default -> false;
        };
    }

    public String upgradeIssue(String variant,String unit,long roster,long entry,Set<String> selection) {
        var options=upgrades(variant).stream().collect(java.util.stream.Collectors.toMap(Upgrade::code,u->u));
        for (String code:selection) {
            var option=options.get(code);
            if (option==null || !eligible(code,unit)) return "This upgrade is not available for this unit.";
            if (code.equals("berserker") && unit.equals("Shock Trooper") && !selection.contains("fianna"))
                return "A Shock Trooper must be Fianna before becoming a Berserker.";
            if (code.equals("berserker") && hasGear(entry,"Armour")) return "Remove armour before choosing Berserker.";
            if (Set.of("bagpipes","carnyx").contains(code) && !hasGearName(entry,"Musical Instrument"))
                return "Equip a Musical Instrument first.";
            if (option.limit()!=null) {
                String exclude=code.equals("swiss-guard") ? " AND u.name<>'Lieutenant'" : "";
                int used=jdbc.queryForObject("""
                        SELECT COUNT(*) FROM roster_unit_upgrades s JOIN roster_units ru ON ru.id=s.roster_unit_id
                        JOIN units u ON u.id=ru.unit_id WHERE ru.roster_id=? AND ru.id<>? AND s.upgrade_code=?
                        """+exclude,Integer.class,roster,entry,code);
                if (!(code.equals("swiss-guard") && unit.equals("Lieutenant")) && used>=option.limit())
                    return option.name()+": maximum "+option.limit()+" per roster.";
            }
        }
        if (!selection.contains("chewa") && Set.of("Shock Trooper").contains(unit)
                && (hasGearName(entry,"Shotel") || hasGearName(entry,"Anfarro (Warriors Crown)")))
            return "Remove Chewa equipment before removing Chewa.";
        return "";
    }

    private boolean hasGear(long entry,String kind) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM roster_equipment re JOIN equipment e ON e.id=re.equipment_id
                WHERE re.roster_unit_id=? AND e.equipment_type=?
                """,Integer.class,entry,kind)>0;
    }

    private boolean hasGearName(long entry,String name) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM roster_equipment re JOIN equipment e ON e.id=re.equipment_id
                WHERE re.roster_unit_id=? AND e.name=?
                """,Integer.class,entry,name)>0;
    }

    public String equipmentIssue(String variant,String unit,Set<String> upgrades,String name,String type,
                                  boolean heavy,String exclusive,boolean baseAllowed) {
        if (exclusive!=null && !exclusive.equals(variant)) return "This item belongs to another warband.";
        if (!baseAllowed) return "This equipment is not available for this unit.";
        boolean elite=Set.of("Lieutenant","Trench Cleric","Sniper Priest","Holy Warrior").contains(unit);
        if (name.equals("Automatic Pistol") && !elite && !variant.equals("prussia")) return "Automatic Pistol is ELITE only.";
        if (name.equals("Holy Smoke") && !unit.equals("Trench Cleric")) return "Holy Smoke is for Trench Clerics.";
        if (name.equals("Tabot") && !unit.equals("Holy Warrior")) return "Tabot is for Holy Warriors.";
        if (Set.of("Shotel","Anfarro (Warriors Crown)").contains(name) && !elite && !upgrades.contains("chewa"))
            return "This item requires ELITE or Chewa.";
        if (type.equals("Armour") && upgrades.contains("berserker")) return "A Berserker cannot wear armour.";
        if (Set.of("Machine Armour","Reinforced Armour").contains(name)) {
            if (variant.equals("eire") && !unit.equals("Mechanized Heavy Infantry")) return "Only Heavy Infantry can wear this armour.";
            if (Set.of("alba","prussia").contains(variant) && !Set.of("Lieutenant","Mechanized Heavy Infantry").contains(unit))
                return "Only the Lieutenant and Heavy Infantry can wear this armour.";
            if (variant.equals("abyssinia") && name.equals("Machine Armour") && unit.equals("Mechanized Heavy Infantry"))
                return "Abyssinian Heavy Infantry cannot wear Machine Armour.";
        }
        if (variant.equals("eire")) {
            if (name.equals("Great Sword/Axe") && unit.equals("Mechanized Heavy Infantry")) return "Éire Heavy Infantry cannot take Great Swords/Axes.";
            if (heavy && (type.endsWith("weapon") || name.equals("Satchel Charge")) && !name.equals("Great Sword/Axe") && !unit.equals("Mechanized Heavy Infantry")
                    && !(unit.equals("Combat Engineer") && name.equals("Satchel Charge")))
                return "Only Heavy Infantry can take this HEAVY item.";
        }
        if (variant.equals("prussia") && Set.of("Grenade Launcher","Martyrdom Pills").contains(name))
            return "This item is unavailable to Prussia.";
        return "";
    }

    static void invalid(String message) { throw new RosterService.InvalidRoster(message,Map.of("variantCode",message)); }

    public record Variant(String code,String name,int defaultDucats,int defaultGlory,int page) {}
    public record Rule(String name,String summary,String url,int page) {}
    public record View(String code,List<Variant> variants,List<Rule> rules) {}
    public record UnitRule(long id,String name,String type,int cost,int alternateCost,int minimum,Integer maximum) {}
    public record Upgrade(String code,String name,int cost,Integer limit,String summary,int page) {}
    public record UpgradeOption(String code,String name,int cost,boolean selected,boolean compatible,String reason,
                                String summary,String url,int page) {}
}
