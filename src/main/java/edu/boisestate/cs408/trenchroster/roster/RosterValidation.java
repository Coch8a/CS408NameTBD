package edu.boisestate.cs408.trenchroster.roster;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RosterValidation {
    private static final String TRENCH_MOLE_ISSUE =
            "A third Trench Mole requires at least 1,000 ducats in other models and equipment.";
    private final JdbcTemplate jdbc;
    private final WarbandService warbands;

    public RosterValidation(JdbcTemplate jdbc, WarbandService warbands) { this.jdbc = jdbc; this.warbands=warbands; }

    List<String> unitIssues(long rosterId, long factionId) {
        var issues = new ArrayList<String>();
        for (var rule : warbands.units(warbands.code(rosterId),factionId)) {
            long selected=jdbc.queryForObject("SELECT COUNT(*) FROM roster_units WHERE roster_id=? AND unit_id=?",Long.class,rosterId,rule.id());
            long missing = rule.minimum() - selected;
            if (missing > 0) {
                issues.add("Add " + (missing == 1 ? "a " : missing + " more ") + rule.name() + ".");
            }
            if (rule.maximum() != null && selected > rule.maximum()) {
                issues.add(rule.name() + ": " + selected + " selected (maximum " + rule.maximum() + ").");
            }
        }
        if (warbands.code(rosterId).equals("papal") && jdbc.queryForObject("""
                SELECT COUNT(*) FROM roster_equipment re JOIN roster_units ru ON ru.id=re.roster_unit_id
                JOIN equipment e ON e.id=re.equipment_id WHERE ru.roster_id=? AND e.name='Supreme Pontiff’s Crucifix'
                """,Integer.class,rosterId)==0) issues.add("Assign the free starting Supreme Pontiff’s Crucifix.");
        String upgradeIssue = trenchMoleIssue(rosterId);
        if (!upgradeIssue.isEmpty()) issues.add(upgradeIssue);
        return List.copyOf(issues);
    }

    void checkTrenchMoles(long rosterId) {
        String issue = trenchMoleIssue(rosterId);
        if (!issue.isEmpty()) throw new RosterService.InvalidRoster(issue, Map.of("trenchMole", issue));
    }

    private String trenchMoleIssue(long rosterId) {
        long count = jdbc.queryForObject("SELECT COUNT(*) FROM roster_units WHERE roster_id=? AND trench_mole=TRUE",
                Long.class, rosterId);
        if (count>0 && !warbands.trenchMoles(warbands.code(rosterId))) return "Trench Moles are unavailable to this warband.";
        if (count <= 2) return "";
        if (count > 3) return "A roster can have at most three Trench Moles.";
        long otherModels = jdbc.queryForObject("""
                SELECT SUM(c.recruitment_cost+c.equipment_cost) -
                       MIN(CASE WHEN ru.trench_mole THEN c.recruitment_cost+c.equipment_cost END) FROM (
                """ + RosterCostService.UNIT_COSTS + """
                ) c JOIN roster_units ru ON ru.id=c.id WHERE c.roster_id=?
                """, Long.class, rosterId);
        return otherModels < 1_000 ? TRENCH_MOLE_ISSUE : "";
    }

    void checkAdd(long rosterId, long factionId, long unitId) {
        var matches = warbands.units(warbands.code(rosterId),factionId).stream().filter(u->u.id()==unitId).toList();
        if (matches.isEmpty()) {
            throw new RosterService.InvalidRoster("Choose a unit from this roster's faction.",
                    Map.of("unitId", "This unit is not available for this faction."));
        }
        var rule = matches.getFirst();
        if (rule.maximum() != null && jdbc.queryForObject("SELECT COUNT(*) FROM roster_units WHERE roster_id=? AND unit_id=?",Long.class,rosterId,unitId) >= rule.maximum()) {
            String message = rule.name() + ": maximum " + rule.maximum() + " per roster.";
            throw new RosterService.InvalidRoster(message, Map.of("unitId", message));
        }
    }

}
