package edu.boisestate.cs408.trenchroster.roster;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class RosterCostService {
    static final String UNIT_COSTS = """
            SELECT ru.id,ru.roster_id,
                   (CAST(u.base_cost AS BIGINT) + CASE WHEN ru.trench_mole THEN 10 ELSE 0 END
                     + COALESCE(up.cost,0))*ru.quantity AS recruitment_cost,
                   COALESCE(kit.ducats,0)*ru.quantity AS equipment_cost,
                   COALESCE(kit.glory,0)*ru.quantity AS glory_spent
            FROM roster_units ru JOIN units u ON u.id=ru.unit_id
            LEFT JOIN (SELECT s.roster_unit_id,SUM(CAST(d.cost AS BIGINT)) AS cost
                       FROM roster_unit_upgrades s JOIN unit_upgrades d ON d.code=s.upgrade_code
                       GROUP BY s.roster_unit_id) up ON up.roster_unit_id=ru.id
            LEFT JOIN (SELECT roster_unit_id,
                       SUM(CASE WHEN currency='ducats' THEN line_price ELSE 0 END) AS ducats,
                       SUM(CASE WHEN currency='glory' THEN line_price ELSE 0 END) AS glory
                       FROM roster_kit_prices GROUP BY roster_unit_id) kit ON kit.roster_unit_id=ru.id
            """;
    private final JdbcTemplate jdbc;

    public RosterCostService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    Map<Long, UnitCost> units(long ownerId, long rosterId) {
        var rows = jdbc.query("SELECT c.* FROM (" + UNIT_COSTS + """
                ) c JOIN rosters r ON r.id=c.roster_id WHERE r.user_id=? AND r.id=? ORDER BY c.id
                """, (row, index) -> new UnitCost(row.getLong("id"), row.getLong("recruitment_cost"),
                row.getLong("equipment_cost"), Math.addExact(row.getLong("recruitment_cost"), row.getLong("equipment_cost")),
                row.getLong("glory_spent")),
                ownerId, rosterId);
        var result = new LinkedHashMap<Long, UnitCost>();
        rows.forEach(cost -> result.put(cost.rosterUnitId(), cost));
        return result;
    }

    public record UnitCost(long rosterUnitId, long recruitmentCost, long equipmentCost, long totalCost, long glorySpent) {}
}
