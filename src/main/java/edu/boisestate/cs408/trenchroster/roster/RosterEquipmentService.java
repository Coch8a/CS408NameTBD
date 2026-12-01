package edu.boisestate.cs408.trenchroster.roster;

import edu.boisestate.cs408.trenchroster.catalog.ProfileService;
import edu.boisestate.cs408.trenchroster.roster.RosterLoadoutService.Unit;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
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
    private final RosterLoadoutService loadouts;

    public RosterEquipmentService(JdbcTemplate jdbc, RosterService rosters, RosterCostService costs, ProfileService profiles, WarbandService warbands,RosterLoadoutService loadouts) {
        this.jdbc = jdbc;
        this.rosters = rosters;
        this.costs = costs;
        this.profiles = profiles;
        this.warbands = warbands;
        this.loadouts=loadouts;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public EquipmentView view(long ownerId, long rosterId, long entryId) {
        var roster = rosters.get(ownerId, rosterId);
        return snapshot(ownerId, roster, loadouts.unit(rosterId, entryId));
    }

    @Transactional
    public EquipmentView set(long ownerId, long rosterId, long entryId, long equipmentId, int quantity) {
        rosters.lock(ownerId, rosterId);
        var unit = loadouts.unit(rosterId, entryId);
        var rules = loadouts.rules(unit);
        var current = loadouts.quantities(entryId);
        if (!rules.containsKey(equipmentId) && !current.containsKey(equipmentId)) invalid("Choose available equipment.");
        if (quantity < 0 || quantity > 100) invalid("Enter a valid quantity.");
        var next = loadouts.changed(current, rules, equipmentId, quantity);
        String problem = loadouts.validate(unit, next, rules, loadouts.usage(rosterId, entryId));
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
        var unit = loadouts.unit(rosterId, entryId);
        String problem = loadouts.validate(unit, loadout, loadouts.rules(unit), loadouts.usage(rosterId, entryId));
        if (!problem.isEmpty()) invalid(problem);
        for (var item : loadout.entrySet()) {
            jdbc.update("INSERT INTO roster_equipment (roster_unit_id,equipment_id,quantity) VALUES (?,?,?)",
                    entryId, item.getKey(), item.getValue());
        }
    }

    private EquipmentView snapshot(long ownerId, RosterService.Roster roster, Unit unit) {
        var rules = loadouts.rules(unit);
        var selected = loadouts.quantities(unit.entryId());
        var usage = loadouts.usage(roster.id(), unit.entryId());
        var equipped = jdbc.query("""
                SELECT e.id,e.name,e.equipment_type,re.quantity,e.cost,e.currency,e.variant_code,
                       kp.base_price AS purchase_cost,
                       COALESCE(ur.included_in_recruitment,FALSE) AS included
                FROM roster_equipment re JOIN equipment e ON e.id=re.equipment_id
                JOIN roster_kit_prices kp ON kp.id=re.id
                LEFT JOIN unit_equipment_rules ur ON ur.unit_id=? AND ur.equipment_id=e.id
                WHERE re.roster_unit_id=? ORDER BY e.equipment_type,e.name,e.id
                """, (row, index) -> new Equipped(row.getLong("id"), row.getString("name"),
                row.getString("equipment_type"), row.getInt("quantity"), row.getInt("cost"),
                row.getInt("purchase_cost"), row.getString("currency"), row.getBoolean("included"),row.getString("variant_code")), unit.unitId(), unit.entryId());
        var available = rules.values().stream().map(rule -> {
            int quantity = selected.getOrDefault(rule.id(), 0);
            int desired = rule.slot().equals("armour") ? 1 : quantity + 1;
            String reason = rule.problem().isEmpty() ? loadouts.validate(unit, loadouts.changed(selected, rules, rule.id(), desired), rules, usage) : rule.problem();
            String decreaseReason = quantity == 0 ? "Not equipped." : loadouts.validate(unit,
                    loadouts.changed(selected, rules, rule.id(), quantity - 1), rules, usage);
            return new Option(rule.id(), rule.name(), rule.type(), rule.catalogueCost(), loadouts.nextPrice(unit,rule),
                    quantity, rule.max(), rule.currency(), rule.included(), rule.fixed(), reason.isEmpty(), reason, decreaseReason.isEmpty(), decreaseReason,rule.variantCode());
        }).toList();
        return new EquipmentView(roster, unit.entryId(), unit.requiresArmour(),
                costs.units(ownerId, roster.id()).get(unit.entryId()), equipped, available,
                profiles.rosterStats(ownerId, roster.id(), unit.entryId()).get(unit.entryId()),warbands.options(unit.variant(),unit.name(),roster.id(),unit.entryId()));
    }

    private void invalid(String message) { throw new RosterService.InvalidRoster(message, Map.of("equipment", message)); }

    public record Equipped(long id, String name, String type, int quantity, int catalogueCost,
                           int purchaseCost, String currency, boolean includedInRecruitment,String variantCode) {}
    public record Option(long id, String name, String type, int catalogueCost, int purchaseCost, int quantity,
                         int maxQuantity, String currency, boolean includedInRecruitment, boolean fixedLoadout, boolean compatible, String reason, boolean canDecrease, String decreaseReason,String variantCode) {}
    public record EquipmentView(RosterService.Roster roster, long rosterUnitId, boolean requiresArmour, RosterCostService.UnitCost unitCost,
                                List<Equipped> equipment, List<Option> availableEquipment, ProfileService.UnitStats unitProfile,List<WarbandService.UpgradeOption> upgrades) {}
}
