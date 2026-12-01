package edu.boisestate.cs408.trenchroster.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class RosterTransferService {
    static final int MAX_FILE_BYTES = 1024 * 1024;
    private final JdbcTemplate jdbc;
    private final RosterService rosters;
    private final RosterUnitService units;
    private final RosterEquipmentService equipment;
    private final RosterValidation validation;
    private final WarbandService warbands;
    private final tools.jackson.databind.ObjectMapper json;

    public RosterTransferService(JdbcTemplate jdbc, RosterService rosters, RosterUnitService units,
                                 RosterEquipmentService equipment, RosterValidation validation, WarbandService warbands,tools.jackson.databind.ObjectMapper json) {
        this.jdbc = jdbc;
        this.rosters = rosters;
        this.units = units;
        this.equipment = equipment;
        this.validation = validation;
        this.warbands=warbands;
        this.json=json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Snapshot snapshot(long owner, long id) {
        var view = units.view(owner, id);
        var roster = view.roster();
        Map<Long, List<Gear>> gear = new HashMap<>();
        Map<Long, Map<String, Price>> gearPrices = new HashMap<>();
        jdbc.query("""
                SELECT ru.id, e.name, re.quantity, e.currency, kp.base_price AS price,kp.line_price FROM roster_units ru
                JOIN roster_equipment re ON re.roster_unit_id=ru.id JOIN roster_kit_prices kp ON kp.id=re.id JOIN equipment e ON e.id=re.equipment_id
                LEFT JOIN unit_equipment_rules ur ON ur.unit_id=ru.unit_id AND ur.equipment_id=e.id
                WHERE ru.roster_id=? ORDER BY ru.id, e.name, e.id
                """, (RowCallbackHandler) row -> {
            long entryId = row.getLong("id");
            String name = row.getString("name");
            gear.computeIfAbsent(entryId, key -> new ArrayList<>()).add(new Gear(name, row.getInt("quantity")));
            gearPrices.computeIfAbsent(entryId, key -> new HashMap<>()).put(name, new Price(row.getInt("price"), row.getString("currency"),
                    row.getInt("line_price")==row.getInt("price")*row.getInt("quantity") ? null : row.getInt("line_price")-row.getInt("price")*(row.getInt("quantity")-1)));
        }, id);
        for(var unit:view.units()) for(var upgrade:unit.upgrades()) if(upgrade.selected())
            gearPrices.computeIfAbsent(unit.id(),key -> new HashMap<>()).put(upgrade.code(),new Price(upgrade.cost(),"ducats"));
        String faction = jdbc.queryForObject("SELECT slug FROM factions WHERE id=?", String.class, roster.factionId());
        var entries = view.units().stream()
                .map(unit -> new Entry(unit.name(), List.copyOf(gear.getOrDefault(unit.id(), List.of())),
                        unit.trenchMole() ? Boolean.TRUE : null,unit.upgrades().stream().filter(WarbandService.UpgradeOption::selected).map(WarbandService.UpgradeOption::code).sorted().toList(),unit.customName())).toList();
        var file = new RosterFile(1, roster.rosterName(), faction, roster.ducatLimit(), roster.gloryLimit(), entries,roster.variantCode().equals("standard") ? null : roster.variantCode());
        return new Snapshot(file, roster.variantCode().equals("standard") ? roster.factionName() : roster.variantName(), roster.totalCost(), roster.overBudget(), roster.glorySpent(),
                roster.overGloryBudget(), roster.unitIssues(),
                view.units().stream().map(unit -> new UnitDetail(unit.type(), unit.costs().totalCost(), unit.costs().glorySpent(),
                        Map.copyOf(gearPrices.getOrDefault(unit.id(), Map.of())))).toList(),warbands.view(roster.variantCode()).rules());
    }

    @Transactional
    public RosterService.Roster duplicate(long owner,long id) {
        rosters.lock(owner,id);
        var file=snapshot(owner,id).file();
        int end=Math.min(file.name().length(),113);
        if(end>0 && Character.isHighSurrogate(file.name().charAt(end-1))) end--;
        var copy=new RosterFile(file.version(),file.name().substring(0,end)+" (copy)",file.faction(),file.ducatLimit(),file.gloryLimit(),file.units(),file.variantCode());
        return importFile(owner,json.valueToTree(copy));
    }

    @Transactional
    public RosterService.Roster importFile(long owner, JsonNode file) {
        if (!file.isObject() || !file.path("version").isIntegralNumber() || !file.path("version").canConvertToInt()
                || file.path("version").asInt() != 1) {
            throw invalid("Use a version 1 roster JSON file.");
        }
        String name = name(file.path("name"), "Roster name");
        String faction = name(file.path("faction"), "Faction");
        int limit = integer(file.path("ducatLimit"), "Ducat limit", 1, 1_000_000);
        var glory = file.path("gloryLimit");
        int gloryLimit = glory.isMissingNode() ? 0 : integer(glory, "Glory limit", 0, 1_000_000);
        var entries = array(file.path("units"), "Units", 500);

        var factions = jdbc.query("SELECT id FROM factions WHERE slug=?",
                (row, index) -> row.getLong("id"), faction);
        if (factions.isEmpty()) throw invalid("Unknown faction: " + faction + ".");
        long factionId = factions.getFirst();
        var unitIds = ids("SELECT id,name FROM units WHERE faction_id=?", factionId);
        var gearIds = ids("SELECT id,name FROM equipment WHERE faction_id=?", factionId);
        String variant=file.has("variantCode") ? name(file.path("variantCode"),"Warband") : "standard";
        warbands.checkCode(variant);
        var roster = rosters.create(owner, new RosterRequest(name, factionId, limit, gloryLimit,variant));

        int index = 0;
        for (var entry : entries) {
            String label = "Unit " + ++index;
            String unit = name(entry.path("name"), label + " name");
            if (!unitIds.containsKey(unit)) throw invalid(label + ": unknown unit " + unit + ".");
            var upgrade = entry.path("trenchMole");
            if (!upgrade.isMissingNode() && !upgrade.isBoolean()) {
                throw invalid(label + ": trenchMole must be true or false.");
            }
            var loadout = new LinkedHashMap<Long, Integer>();
            for (var item : array(entry.path("equipment"), label + " equipment", 100)) {
                String itemName = name(item.path("name"), label + " equipment name");
                Long itemId = gearIds.get(itemName);
                if (itemId == null) throw invalid(label + ": unknown equipment " + itemName + ".");
                int quantity = integer(item.path("quantity"), label + " equipment quantity", 1, 100);
                if (loadout.putIfAbsent(itemId, quantity) != null) {
                    throw invalid(label + ": list each equipment item once.");
                }
            }
            try {
                long entryId = units.insert(roster.id(), factionId, unitIds.get(unit));
                if(entry.has("customName")) {
                    var custom=entry.path("customName");
                    if(!custom.isString()) throw invalid(label+": customName must be text.");
                    jdbc.update("UPDATE roster_units SET custom_name=? WHERE id=?",RosterUnitNameRequest.normalize(custom.asString()),entryId);
                }
                var selected=new java.util.HashSet<String>();
                var upgrades=entry.path("upgrades");
                if(!upgrades.isMissingNode()) for(var item:array(upgrades,label+" upgrades",20)) {
                    if(!selected.add(name(item,label+" upgrade"))) throw invalid(label+": duplicate upgrade.");
                }
                for(String code:selected) jdbc.update("INSERT INTO roster_unit_upgrades(roster_unit_id,upgrade_code) SELECT ?,code FROM unit_upgrades WHERE code=?",entryId,code);
                if(jdbc.queryForObject("SELECT COUNT(*) FROM roster_unit_upgrades WHERE roster_unit_id=?",Integer.class,entryId)!=selected.size()) throw invalid(label+": unknown upgrade.");
                equipment.replaceImported(roster.id(), entryId, loadout);
                String issue=warbands.upgradeIssue(variant,unit,roster.id(),entryId,selected);
                if(!issue.isEmpty()) throw invalid(label+": "+issue);
                if (upgrade.asBoolean(false)) units.applyTrenchMole(roster.id(), factionId, entryId, true);
            } catch (RosterService.InvalidRoster problem) {
                throw invalid(label + " (" + unit + "): " + problem.getMessage());
            }
        }
        validation.checkTrenchMoles(roster.id());
        return rosters.get(owner, roster.id());
    }

    private Map<String, Long> ids(String sql, long faction) {
        Map<String, Long> result = new HashMap<>();
        jdbc.query(sql, (RowCallbackHandler) row -> result.put(row.getString("name"), row.getLong("id")), faction);
        return result;
    }

    private static String name(JsonNode value, String label) {
        if (!value.isString() || value.asString().isBlank() || value.asString().strip().length() > 120
                || value.asString().codePoints().anyMatch(Character::isISOControl)) {
            throw invalid(label + " must be text between 1 and 120 characters.");
        }
        return value.asString().strip();
    }

    private static int integer(JsonNode value, String label, int min, int max) {
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.asInt() < min || value.asInt() > max) {
            throw invalid(label + " must be a whole number from " + min + " to " + max + ".");
        }
        return value.asInt();
    }

    private static JsonNode array(JsonNode value, String label, int max) {
        if (!value.isArray() || value.size() > max) throw invalid(label + " must be an array with at most " + max + " entries.");
        return value;
    }

    static RosterService.InvalidRoster invalid(String message) {
        return new RosterService.InvalidRoster(message, Map.of());
    }

    public record Gear(String name, int quantity) {}
    public record Entry(String name, List<Gear> equipment,
                        @JsonInclude(JsonInclude.Include.NON_NULL) Boolean trenchMole,
                        @JsonInclude(JsonInclude.Include.NON_EMPTY) List<String> upgrades,
                        @JsonInclude(JsonInclude.Include.NON_NULL) String customName) {}
    public record RosterFile(int version, String name, String faction, int ducatLimit, int gloryLimit, List<Entry> units,@JsonInclude(JsonInclude.Include.NON_NULL) String variantCode) {}
    public record Price(int amount, String currency,@JsonInclude(JsonInclude.Include.NON_NULL) Integer firstAmount) {
        public Price(int amount,String currency) { this(amount,currency,null); }
    }
    public record UnitDetail(String type, long totalCost, long glorySpent, Map<String, Price> prices) {}
    public record Snapshot(RosterFile file, String factionName, long totalCost, long overBudget,
                           long glorySpent, long overGloryBudget, List<String> unitIssues, List<UnitDetail> unitDetails,List<WarbandService.Rule> factionRules) {}
}
