package edu.boisestate.cs408.trenchroster.roster;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Persists roster settings, scoping every roster lookup and mutation to its owner. */
@Service
public class RosterService {
    private final JdbcTemplate jdbc;
    private final RosterValidation validation;
    private final WarbandService warbands;
    private static final String SELECT = """
            SELECT r.id, r.variant_code, v.name AS variant_name, r.roster_name, r.faction_id, f.name AS faction_name,
                   r.ducat_limit, r.glory_limit, COALESCE(costs.glory_spent,0) AS glory_spent, r.created_at, r.updated_at, COALESCE(costs.total_cost,0) AS total_cost,
                   (SELECT COUNT(*) FROM roster_units ru WHERE ru.roster_id=r.id) AS unit_count
            FROM rosters r JOIN factions f ON f.id=r.faction_id
            JOIN warband_variants v ON v.code=r.variant_code
            LEFT JOIN (SELECT roster_id,SUM(recruitment_cost+equipment_cost) AS total_cost,
                              SUM(glory_spent) AS glory_spent FROM (
            """ + RosterCostService.UNIT_COSTS + """
            ) unit_costs GROUP BY roster_id) costs ON costs.roster_id=r.id
            """;
    private static final RowMapper<Roster> MAPPER = (row, index) -> new Roster(
            row.getLong("id"), row.getString("roster_name"), row.getLong("faction_id"),
            row.getString("faction_name"), row.getInt("ducat_limit"), row.getLong("unit_count"),
            row.getObject("created_at", OffsetDateTime.class).toInstant().toString(),
            row.getObject("updated_at", OffsetDateTime.class).toInstant().toString(), row.getLong("total_cost"),
            row.getLong("ducat_limit") - row.getLong("total_cost"),
            Math.max(0, row.getLong("total_cost") - row.getLong("ducat_limit")),
            row.getInt("glory_limit"), row.getLong("glory_spent"),
            row.getLong("glory_limit") - row.getLong("glory_spent"),
            Math.max(0, row.getLong("glory_spent") - row.getLong("glory_limit")), row.getString("variant_code"),row.getString("variant_name"),List.of());

    public RosterService(JdbcTemplate jdbc, RosterValidation validation, WarbandService warbands) {
        this.jdbc = jdbc;
        this.validation = validation;
        this.warbands = warbands;
    }

    public List<Faction> factions() {
        // Match the currently supported catalogue; exclude the legacy demo faction.
        return jdbc.query("SELECT id, name FROM factions WHERE slug='new-antioch' ORDER BY name",
                (row, index) -> new Faction(row.getLong("id"), row.getString("name"),warbands.variants()));
    }

    public List<Roster> list(long ownerId) {
        return jdbc.query(SELECT + " WHERE r.user_id=? ORDER BY r.updated_at DESC, r.id DESC", MAPPER, ownerId);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Roster get(long ownerId, long id) {
        var rows = jdbc.query(SELECT + " WHERE r.user_id=? AND r.id=?", MAPPER, ownerId, id);
        if (rows.isEmpty()) throw new MissingRoster();
        var roster = rows.getFirst();
        return roster.withUnitIssues(validation.unitIssues(id, roster.factionId()));
    }

    @Transactional
    public Roster create(long ownerId, RosterRequest request) {
        checkFaction(request.factionId());
        String variant=request.variantCode()==null ? "standard" : request.variantCode();
        warbands.checkCode(variant);
        var key = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement("""
                    INSERT INTO rosters (user_id, faction_id, roster_name, ducat_limit, glory_limit, variant_code) VALUES (?, ?, ?, ?, ?, ?)
                    """, new String[]{"id"});
            statement.setLong(1, ownerId);
            statement.setLong(2, request.factionId());
            statement.setString(3, request.rosterName());
            statement.setInt(4, request.ducatLimit());
            statement.setInt(5, request.gloryLimit() == null ? 0 : request.gloryLimit());
            statement.setString(6,variant);
            return statement;
        }, key);
        return get(ownerId, key.getKey().longValue());
    }

    @Transactional
    public Roster update(long ownerId, long id, RosterRequest request) {
        long factionId = lock(ownerId, id);
        if (factionId != request.factionId().longValue()) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM roster_units WHERE roster_id=?", Long.class, id) > 0) {
                throw new InvalidRoster("Remove the roster's units before changing its faction.",
                        Map.of("factionId", "The faction cannot change while this roster contains units."));
            }
        }
        checkFaction(request.factionId());
        if (request.variantCode()!=null && !request.variantCode().equals(warbands.code(id))) {
            warbands.checkCode(request.variantCode());
            if (jdbc.queryForObject("SELECT COUNT(*) FROM roster_units WHERE roster_id=?",Integer.class,id)>0)
                WarbandService.invalid("Remove all units before changing warband.");
        }
        jdbc.update("""
                UPDATE rosters SET roster_name=?, faction_id=?, ducat_limit=?, glory_limit=COALESCE(?,glory_limit), variant_code=COALESCE(?,variant_code), updated_at=CURRENT_TIMESTAMP
                WHERE user_id=? AND id=?
                """, request.rosterName(), request.factionId(), request.ducatLimit(), request.gloryLimit(), request.variantCode(), ownerId, id);
        return get(ownerId, id);
    }

    @Transactional
    public void delete(long ownerId, long id) {
        // Existing foreign keys cascade only this roster's unit and equipment rows.
        if (jdbc.update("DELETE FROM rosters WHERE user_id=? AND id=?", ownerId, id) == 0) {
            throw new MissingRoster();
        }
    }

    long lock(long ownerId, long id) {
        var rows = jdbc.query("SELECT faction_id FROM rosters WHERE user_id=? AND id=? FOR UPDATE",
                (row, index) -> row.getLong("faction_id"), ownerId, id);
        if (rows.isEmpty()) throw new MissingRoster();
        return rows.getFirst();
    }

    private void checkFaction(long factionId) {
        if (jdbc.queryForObject("SELECT COUNT(*) FROM factions WHERE id=? AND slug='new-antioch'",
                Long.class, factionId) == 0) {
            throw new InvalidRoster("Choose an available faction.", Map.of("factionId", "Choose an available faction."));
        }
    }

    public record Faction(long id, String name,List<WarbandService.Variant> variants) {}
    public record Roster(long id, String rosterName, long factionId, String factionName,
                         int ducatLimit, long unitCount, String createdAt, String updatedAt,
                         long totalCost, long remainingDucats, long overBudget,
                         int gloryLimit, long glorySpent, long remainingGlory, long overGloryBudget, String variantCode,String variantName,List<String> unitIssues) {
        Roster withUnitIssues(List<String> issues) {
            return new Roster(id, rosterName, factionId, factionName, ducatLimit, unitCount,
                    createdAt, updatedAt, totalCost, remainingDucats, overBudget, gloryLimit, glorySpent, remainingGlory, overGloryBudget, variantCode,variantName,issues);
        }
    }
    public static class MissingRoster extends RuntimeException {}
    public static class InvalidRoster extends RuntimeException {
        private final Map<String, String> fields;
        public InvalidRoster(String message, Map<String, String> fields) { super(message); this.fields = fields; }
        public Map<String, String> fields() { return fields; }
    }
}
