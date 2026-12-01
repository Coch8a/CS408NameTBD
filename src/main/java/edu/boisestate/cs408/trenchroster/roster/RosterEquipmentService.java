package edu.boisestate.cs408.trenchroster.roster;

import edu.boisestate.cs408.trenchroster.catalog.ProfileService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RosterEquipmentService {
    private final JdbcTemplate jdbc;
    private final RosterService rosters;
    private final RosterCostService costs;
    private final ProfileService profiles;
    private final WarbandService warbands;

    public RosterEquipmentService(JdbcTemplate jdbc, RosterService rosters, RosterCostService costs, ProfileService profiles, WarbandService warbands) {
        this.jdbc = jdbc;
        this.rosters = rosters;
        this.costs = costs;
        this.profiles = profiles;
        this.warbands = warbands;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EquipmentView view(long ownerId, long rosterId, long entryId) {
        var roster = rosters.get(ownerId, rosterId);
        return snapshot(ownerId, roster, unit(rosterId, entryId));
    }

    @Transactional
    public EquipmentView set(long ownerId, long rosterId, long entryId, long equipmentId, int quantity) {
        rosters.lock(ownerId, rosterId);
        var unit = unit(rosterId, entryId);
        var rules = rules(unit);
        var current = quantities(entryId);
        if (!rules.containsKey(equipmentId) && !current.containsKey(equipmentId)) invalid("Choose available equipment.");
        if (quantity < 0 || quantity > 100) invalid("Enter a valid quantity.");
        var next = changed(current, rules, equipmentId, quantity);
        String problem = validate(unit, next, rules, usage(rosterId, entryId));
        if (!problem.isEmpty()) invalid(problem);
        for (long id : current.keySet()) {
            if (!next.containsKey(id)) jdbc.update("DELETE FROM roster_equipment WHERE roster_unit_id=? AND equipment_id=?", entryId, id);
        }
        if (quantity > 0) {
            int updated = jdbc.update("UPDATE roster_equipment SET quantity=? WHERE roster_unit_id=? AND equipment_id=?",
                    quantity, entryId, equipmentId);
            if (updated == 0) jdbc.update("INSERT INTO roster_equipment (roster_unit_id,equipment_id,quantity) VALUES (?,?,?)",
                    entryId, equipmentId, quantity);
        }
        jdbc.update("UPDATE rosters SET updated_at=CURRENT_TIMESTAMP WHERE id=? AND user_id=?", rosterId, ownerId);
        return snapshot(ownerId, rosters.get(ownerId, rosterId), unit);
    }

    void replaceImported(long rosterId, long entryId, Map<Long, Integer> loadout) {
        var unit = unit(rosterId, entryId);
        String problem = validate(unit, loadout, rules(unit), usage(rosterId, entryId));
        if (!problem.isEmpty()) invalid(problem);
        for (var item : loadout.entrySet()) {
            jdbc.update("INSERT INTO roster_equipment (roster_unit_id,equipment_id,quantity) VALUES (?,?,?)",
                    entryId, item.getKey(), item.getValue());
        }
    }

    private EquipmentView snapshot(long ownerId, RosterService.Roster roster, Unit unit) {
        var rules = rules(unit);
        var selected = quantities(unit.entryId());
        var usage = usage(roster.id(), unit.entryId());
        var equipped = jdbc.query("""
                SELECT e.id,e.name,e.equipment_type,re.quantity,e.cost,e.currency,
                       kp.base_price AS purchase_cost,
                       COALESCE(ur.included_in_recruitment,FALSE) AS included
                FROM roster_equipment re JOIN equipment e ON e.id=re.equipment_id
                JOIN roster_kit_prices kp ON kp.id=re.id
                LEFT JOIN unit_equipment_rules ur ON ur.unit_id=? AND ur.equipment_id=e.id
                WHERE re.roster_unit_id=? ORDER BY e.equipment_type,e.name,e.id
                """, (row, index) -> new Equipped(row.getLong("id"), row.getString("name"),
                row.getString("equipment_type"), row.getInt("quantity"), row.getInt("cost"),
                row.getInt("purchase_cost"), row.getString("currency"), row.getBoolean("included")), unit.unitId(), unit.entryId());
        var available = rules.values().stream().map(rule -> {
            int quantity = selected.getOrDefault(rule.id(), 0);
            int desired = rule.slot().equals("armour") ? 1 : quantity + 1;
            String reason = rule.problem().isEmpty() ? validate(unit, changed(selected, rules, rule.id(), desired), rules, usage) : rule.problem();
            String decreaseReason = quantity == 0 ? "Not equipped." : validate(unit,
                    changed(selected, rules, rule.id(), quantity - 1), rules, usage);
            return new Option(rule.id(), rule.name(), rule.type(), rule.catalogueCost(), nextPrice(unit,rule),
                    quantity, rule.max(), rule.currency(), rule.included(), rule.fixed(), reason.isEmpty(), reason, decreaseReason.isEmpty(), decreaseReason);
        }).toList();
        return new EquipmentView(roster, unit.entryId(), unit.requiresArmour(),
                costs.units(ownerId, roster.id()).get(unit.entryId()), equipped, available,
                profiles.rosterStats(ownerId, roster.id(), unit.entryId()).get(unit.entryId()),warbands.options(unit.variant(),unit.name(),roster.id(),unit.entryId()));
    }

    private int nextPrice(Unit unit,Rule rule) {
        if (!unit.variant().equals("alba") || !rule.type().equals("Melee weapon")) return rule.purchaseCost();
        int selected=jdbc.queryForObject("SELECT COUNT(*) FROM roster_equipment re JOIN roster_units ru ON ru.id=re.roster_unit_id WHERE ru.roster_id=? AND re.equipment_id=?",Integer.class,unit.rosterId(),rule.id());
        return selected==0 ? (rule.purchaseCost()+1)/2 : rule.purchaseCost();
    }

    private Unit unit(long rosterId, long entryId) {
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

    private Map<Long, Rule> rules(Unit unit) {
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
                warbands.equipmentIssue(unit.variant(),unit.name(),unit.upgrades(),row.getString("name"),row.getString("equipment_type"),row.getBoolean("heavy"),row.getString("variant_code"),row.getObject("allowed_unit")!=null), row.getBoolean("included"), row.getBoolean("limit_exempt"), row.getBoolean("fixed_loadout")),
                unit.unitId(),unit.variant(),unit.factionId(),unit.variant());
        var result = new LinkedHashMap<Long, Rule>();
        rows.forEach(rule -> result.put(rule.id(), rule));
        return result;
    }

    private Map<Long, Integer> quantities(long entryId) {
        var result = new LinkedHashMap<Long, Integer>();
        jdbc.query("SELECT equipment_id,quantity FROM roster_equipment WHERE roster_unit_id=? ORDER BY equipment_id",
                (RowCallbackHandler) row -> result.put(row.getLong("equipment_id"), row.getInt("quantity")), entryId);
        return result;
    }

    private Map<Long, Integer> usage(long rosterId, long entryId) {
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

    private Map<Long, Integer> changed(Map<Long, Integer> current, Map<Long, Rule> rules, long id, int quantity) {
        var next = new LinkedHashMap<>(current);
        var rule = rules.get(id);
        if (quantity > 0 && rule != null && rule.slot().equals("armour")) {
            next.keySet().removeIf(key -> rules.containsKey(key) && rules.get(key).slot().equals("armour"));
        }
        if (quantity == 0) next.remove(id); else next.put(id, quantity);
        return next;
    }

    private String validate(Unit unit, Map<Long, Integer> selected, Map<Long, Rule> rules, Map<Long, Integer> usage) {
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

    private void invalid(String message) { throw new RosterService.InvalidRoster(message, Map.of("equipment", message)); }

    private record Unit(long entryId, long unitId, long factionId, boolean requiresArmour, boolean strong,long rosterId,String name,String variant,java.util.Set<String> upgrades,int otherHeavy) {}
    private record Rule(long id, String name, String type, int catalogueCost, int purchaseCost, int max,
                        int limit, int hands, String slot, String currency, boolean lug, boolean requiresLug, boolean combo,
                        boolean heavy, boolean blocksTrenchShield, boolean requiresMachineArmour, boolean cumbersome,boolean ammunitionTarget, String problem, boolean included, boolean limitExempt, boolean fixed) {}
    public record Equipped(long id, String name, String type, int quantity, int catalogueCost,
                           int purchaseCost, String currency, boolean includedInRecruitment) {}
    public record Option(long id, String name, String type, int catalogueCost, int purchaseCost, int quantity,
                         int maxQuantity, String currency, boolean includedInRecruitment, boolean fixedLoadout, boolean compatible, String reason, boolean canDecrease, String decreaseReason) {}
    public record EquipmentView(RosterService.Roster roster, long rosterUnitId, boolean requiresArmour, RosterCostService.UnitCost unitCost,
                                List<Equipped> equipment, List<Option> availableEquipment, ProfileService.UnitStats unitProfile,List<WarbandService.UpgradeOption> upgrades) {}
}
