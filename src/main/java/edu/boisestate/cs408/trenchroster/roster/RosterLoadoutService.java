package edu.boisestate.cs408.trenchroster.roster;

import java.util.*;
import java.util.function.Predicate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;

@Service
public class RosterLoadoutService {
    private final JdbcTemplate jdbc;
    private final WarbandService warbands;
    private final RosterValidation validation;

    public RosterLoadoutService(JdbcTemplate jdbc,WarbandService warbands,RosterValidation validation) {
        this.jdbc=jdbc;
        this.warbands=warbands;
        this.validation=validation;
    }

    void checkRoster(long roster,long faction) {
        String variant=warbands.code(roster);
        var available=warbands.units(variant,faction).stream().collect(java.util.stream.Collectors.toMap(WarbandService.UnitRule::id,u -> u));
        var counts=new HashMap<Long,Integer>();
        var entries=jdbc.query("SELECT ru.id,ru.unit_id,ru.custom_name,u.name FROM roster_units ru JOIN units u ON u.id=ru.unit_id WHERE ru.roster_id=? ORDER BY ru.id",
                (r,i) -> new Entry(r.getLong("id"),r.getLong("unit_id"),r.getString("custom_name"),r.getString("name")),roster);
        for(var entry:entries) {
            var rule=available.get(entry.unitId());
            if(rule==null || rule.maximum()!=null && rule.maximum()==0) invalid(entry.name()+" is unavailable to this warband.");
            int selected=counts.merge(rule.id(),1,Integer::sum);
            if(rule.maximum()!=null && selected>rule.maximum()) invalid(rule.name()+": maximum "+rule.maximum()+" per roster.");
            var unit=unit(roster,entry.id());
            String problem=warbands.upgradeIssue(variant,unit.name(),roster,entry.id(),unit.upgrades());
            if(problem.isEmpty()) problem=validate(unit,quantities(entry.id()),rules(unit),usage(roster,entry.id()));
            if(!problem.isEmpty()) invalid((entry.customName()==null ? unit.name() : entry.customName())+": "+problem);
        }
        validation.checkTrenchMoles(roster);
    }

    private static void invalid(String message) {
        throw new RosterService.InvalidRoster(message,Map.of("variantCode",message));
    }

    private record Entry(long id,long unitId,String customName,String name) {}

    int nextPrice(Unit unit,Rule rule) {
        if (!unit.variant().equals("alba") || !rule.type().equals("Melee weapon")) return rule.purchaseCost();
        int selected=jdbc.queryForObject("SELECT COUNT(*) FROM roster_equipment re JOIN roster_units ru ON ru.id=re.roster_unit_id WHERE ru.roster_id=? AND re.equipment_id=?",Integer.class,unit.rosterId(),rule.id());
        return selected==0 ? (rule.purchaseCost()+1)/2 : rule.purchaseCost();
    }

    Unit unit(long rosterId, long entryId) {
        var rows = jdbc.query("""
                SELECT ru.id,ru.unit_id,u.name,u.faction_id,u.requires_armour,r.variant_code,
                       EXISTS (SELECT 1 FROM unit_profile_rules p WHERE p.unit_id=u.id AND p.rule_code='strong') AS strong
                FROM roster_units ru JOIN units u ON u.id=ru.unit_id JOIN rosters r ON r.id=ru.roster_id WHERE ru.id=? AND ru.roster_id=?
                """, (row, index) -> new Unit(row.getLong("id"), row.getLong("unit_id"),
                row.getLong("faction_id"), row.getBoolean("requires_armour"), warbands.strong(row.getString("variant_code"),row.getString("name"),row.getBoolean("strong")),rosterId,row.getString("name"),row.getString("variant_code"),warbands.selected(entryId),
                jdbc.queryForObject("SELECT COALESCE(SUM(re.quantity),0) FROM roster_equipment re JOIN roster_units ru ON ru.id=re.roster_unit_id JOIN equipment e ON e.id=re.equipment_id WHERE ru.roster_id=? AND ru.id<>? AND e.heavy=TRUE AND e.equipment_type='Ranged weapon'",Integer.class,rosterId,entryId)), entryId, rosterId);
        if (rows.isEmpty()) throw new RosterUnitService.MissingRosterUnit();
        return rows.getFirst();
    }

    Map<Long, Rule> rules(Unit unit) {
        var rows = jdbc.query("""
                SELECT e.*,ur.unit_id AS allowed_unit,COALESCE(v.cost_override,ur.cost_override,e.cost) AS purchase_cost,
                       COALESCE(v.warband_limit,e.warband_limit) AS effective_limit,
                       COALESCE(ur.included_in_recruitment,FALSE) AS included,
                       COALESCE(ur.limit_exempt,FALSE) AS limit_exempt,
                       COALESCE(ur.fixed_loadout,FALSE) AS fixed_loadout,
                       NOT EXISTS(SELECT 1 FROM equipment_profile_rules ep WHERE ep.equipment_id=e.id
                         AND (ep.rule_code IN ('fire','gas','shrapnel') OR ep.rule_code LIKE 'blast-%')) AS ammunition_target
                FROM equipment e LEFT JOIN unit_equipment_rules ur ON ur.equipment_id=e.id AND ur.unit_id=?
                LEFT JOIN variant_equipment_rules v ON v.equipment_id=e.id AND v.variant_code=?
                WHERE e.faction_id=? AND (e.variant_code IS NULL OR e.variant_code=?) ORDER BY e.equipment_type,e.name,e.id
                """, (row, index) -> new Rule(row.getLong("id"), row.getString("name"),
                row.getString("equipment_type"), row.getInt("cost"), row.getInt("purchase_cost"),
                row.getInt("max_per_model"), row.getInt("effective_limit"), row.getInt("hands"),
                row.getString("slot"), row.getString("currency"), row.getBoolean("bayonet_lug"), row.getBoolean("requires_lug"),
                row.getBoolean("shield_combo"), row.getBoolean("heavy"), row.getBoolean("blocks_trench_shield"),
                row.getBoolean("requires_machine_armour"), row.getBoolean("cumbersome"),row.getBoolean("ammunition_target"),
                warbands.equipmentIssue(unit.variant(),unit.name(),unit.upgrades(),row.getString("name"),row.getString("equipment_type"),row.getBoolean("heavy"),row.getString("variant_code"),row.getObject("allowed_unit")!=null), row.getBoolean("included"), row.getBoolean("limit_exempt"), row.getBoolean("fixed_loadout"),row.getString("variant_code")),
                unit.unitId(),unit.variant(),unit.factionId(),unit.variant());
        var result = new LinkedHashMap<Long, Rule>();
        rows.forEach(rule -> result.put(rule.id(), rule));
        return result;
    }

    Map<Long, Integer> quantities(long entryId) {
        var result = new LinkedHashMap<Long, Integer>();
        jdbc.query("SELECT equipment_id,quantity FROM roster_equipment WHERE roster_unit_id=? ORDER BY equipment_id",
                (RowCallbackHandler) row -> result.put(row.getLong("equipment_id"), row.getInt("quantity")), entryId);
        return result;
    }

    Map<Long, Integer> usage(long rosterId, long entryId) {
        var result = new LinkedHashMap<Long, Integer>();
        jdbc.query("""
                SELECT re.equipment_id,SUM(re.quantity) AS used FROM roster_equipment re
                JOIN roster_units ru ON ru.id=re.roster_unit_id
                LEFT JOIN unit_equipment_rules ur ON ur.unit_id=ru.unit_id AND ur.equipment_id=re.equipment_id
                WHERE ru.roster_id=? AND ru.id<>? AND COALESCE(ur.limit_exempt,FALSE)=FALSE
                GROUP BY re.equipment_id
                """, (RowCallbackHandler) row -> result.put(row.getLong("equipment_id"), row.getInt("used")), rosterId, entryId);
        return result;
    }

    Map<Long, Integer> changed(Map<Long, Integer> current, Map<Long, Rule> rules, long id, int quantity) {
        var next = new LinkedHashMap<>(current);
        var rule = rules.get(id);
        if (quantity > 0 && rule != null && rule.slot().equals("armour")) {
            next.keySet().removeIf(key -> rules.containsKey(key) && rules.get(key).slot().equals("armour"));
        }
        if (quantity == 0) next.remove(id); else next.put(id, quantity);
        return next;
    }

    String validate(Unit unit, Map<Long, Integer> selected, Map<Long, Rule> rules, Map<Long, Integer> usage) {
        for (var rule : rules.values()) {
            if (rule.fixed() && selected.getOrDefault(rule.id(), 0) != 1) {
                return rule.name() + " is part of this unit's fixed loadout.";
            }
        }
        for (var entry : selected.entrySet()) {
            var rule = rules.get(entry.getKey());
            if (rule == null) return "This equipment is not available for this unit.";
            if (!rule.problem().isEmpty()) return rule.problem();
            if (entry.getValue() < 1 || entry.getValue() > rule.max()) return rule.name() + ": maximum " + rule.max() + " per unit.";
            if (rule.limit() > 0 && !rule.limitExempt()
                    && usage.getOrDefault(rule.id(), 0) + entry.getValue() > rule.limit()) {
                return rule.name() + ": warband limit " + rule.limit() + ".";
            }
        }
        for (String slot : List.of("armour", "shield", "headgear", "grenade", "ammunition")) {
            int count = count(selected, rules, rule -> rule.slot().equals(slot));
            if (count > 1) return slot.equals("grenade") ? "Choose one type of grenade." : "Choose one " + slot + " item.";
            if (slot.equals("armour") && unit.requiresArmour() && count != 1) return "This unit requires its included armour.";
        }
        if (count(selected, rules, Rule::requiresLug) > 0 && count(selected, rules, Rule::lug) == 0) {
            return "A Bayonet requires a weapon with a bayonet lug.";
        }
        boolean shield = count(selected, rules, rule -> rule.slot().equals("shield")) > 0;
        boolean machineArmour = count(selected, rules, Rule::blocksTrenchShield) > 0;
        if (machineArmour && count(selected, rules, rule -> rule.name().equals("Trench Shield")) > 0) {
            return "Machine Armour cannot be combined with a Trench Shield.";
        }
        if (!machineArmour && count(selected, rules, Rule::requiresMachineArmour) > 0) {
            return "Heavy Ballistic Shield requires Machine Armour.";
        }
        int held = count(selected, rules, rule -> rule.slot().equals("held"));
        int heldCapacity = 2 - held - (shield ? 1 : 0);
        if (held > 0 && heldCapacity < 0) return "HELD gear and shields need a free hand.";
        int handsWithHeld = 0;
        for (String type : List.of("Ranged weapon", "Melee weapon")) {
            int hands = 0;
            int weapons = 0;
            boolean canUseStrong = unit.strong() && type.equals("Melee weapon");
            for (var entry : selected.entrySet()) {
                var rule = rules.get(entry.getKey());
                if (!rule.type().equals(type)) continue;
                int weaponHands = rule.hands();
                int totalHands = weaponHands * entry.getValue();
                if (canUseStrong && weaponHands == 2 && !rule.cumbersome()) {
                    weaponHands = 1;
                    totalHands--;
                    canUseStrong = false;
                }
                hands += totalHands;
                weapons += entry.getValue();
                if (shield && weaponHands == 2 && (!rule.combo()
                        || count(selected, rules, r -> r.slot().equals("shield") && r.combo()) == 0)) {
                    return "This two-handed weapon cannot be combined with the shield.";
                }
            }
            handsWithHeld += hands;
            if (hands > 2 || (shield && weapons > 1)) return "Too many " + type.toLowerCase() + "s for this unit.";
        }
        if (held > 0 && handsWithHeld > heldCapacity) return "HELD gear leaves room for one one-handed weapon or a shield.";
        if (count(selected, rules, Rule::heavy) > 1) return "Choose one HEAVY item.";
        if ((unit.upgrades().contains("bagpipes") || unit.upgrades().contains("carnyx"))
                && count(selected,rules,r -> r.name().equals("Musical Instrument"))==0) return "Remove the instrument upgrade first.";
        if (count(selected,rules,r -> r.slot().equals("ammunition"))>0
                && count(selected,rules,r -> r.type().equals("Ranged weapon") && r.ammunitionTarget())==0)
            return "Ammunition requires a compatible firearm.";
        if (unit.variant().equals("abyssinia") && unit.otherHeavy()+count(selected,rules,r -> r.heavy() && r.type().equals("Ranged weapon"))>3)
            return "Abyssinia permits three HEAVY ranged weapons.";
        return "";
    }

    private int count(Map<Long, Integer> selected, Map<Long, Rule> rules, Predicate<Rule> filter) {
        return selected.entrySet().stream().filter(entry -> filter.test(rules.get(entry.getKey())))
                .mapToInt(Map.Entry::getValue).sum();
    }

    record Unit(long entryId, long unitId, long factionId, boolean requiresArmour, boolean strong,long rosterId,String name,String variant,java.util.Set<String> upgrades,int otherHeavy) {}
    record Rule(long id, String name, String type, int catalogueCost, int purchaseCost, int max,
                        int limit, int hands, String slot, String currency, boolean lug, boolean requiresLug, boolean combo,
                        boolean heavy, boolean blocksTrenchShield, boolean requiresMachineArmour, boolean cumbersome,boolean ammunitionTarget, String problem, boolean included, boolean limitExempt, boolean fixed,String variantCode) {}
}
