package edu.boisestate.cs408.trenchroster;

import edu.boisestate.cs408.trenchroster.roster.*;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class RosterEditingTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RosterService rosters;
    @Autowired RosterUnitService units;
    @Autowired RosterEquipmentService gear;
    @Autowired RosterTransferService transfer;
    @Autowired ObjectMapper json;
    @Autowired PasswordEncoder passwords;
    @Value("${local.server.port}") int port;
    long owner,roster,faction;
    String username;
    static final String PASSWORD="Local editing test password 123!";

    @BeforeEach void setup() {
        username="edit_"+UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO users(username,email,password_hash,username_normalized,email_normalized) VALUES (?,?,?,?,?)",username,username+"@example.invalid",passwords.encode(PASSWORD),username,username+"@example.invalid");
        owner=jdbc.queryForObject("SELECT id FROM users WHERE username=?",Long.class,username);
        faction=jdbc.queryForObject("SELECT id FROM factions WHERE slug='new-antioch'",Long.class);
        roster=rosters.create(owner,new RosterRequest("Guard",faction,700)).id();
    }
    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM rosters WHERE user_id=?",owner);
        jdbc.update("DELETE FROM users WHERE id=?",owner);
    }
    long add(String name) {
        long id=jdbc.queryForObject("SELECT id FROM units WHERE name=?",Long.class,name);
        return units.add(owner,roster,id).units().getLast().id();
    }
    void set(long entry,String name,int quantity) {
        long id=jdbc.queryForObject("SELECT id FROM equipment WHERE name=?",Long.class,name);
        gear.set(owner,roster,entry,id,quantity);
    }
    Object snapshot() { return json.valueToTree(transfer.snapshot(owner,roster)); }
    void rejected(Runnable operation) {
        var before=snapshot();
        var metadata=rosters.get(owner,roster);
        assertThrows(RosterService.InvalidRoster.class,operation::run);
        assertEquals(before,snapshot());
        assertEquals(metadata,rosters.get(owner,roster));
    }
    @Test void customNamesPreserveTypeCostsAndLimitsAndCanBeCleared() {
        long leader=add("Lieutenant");
        var renamed=units.rename(owner,roster,leader,"  Captain Thomas  ").units().getFirst();
        assertEquals("Captain Thomas",renamed.customName());
        assertEquals("Lieutenant",renamed.name());
        assertEquals(70,renamed.costs().totalCost());
        rejected(()->add("Lieutenant"));
        assertNull(units.rename(owner,roster,leader," ").units().getFirst().customName());
        assertFalse(json.valueToTree(transfer.snapshot(owner,roster).file()).path("units").get(0).has("customName"));
    }
    @Test void copiedUnitHasIndependentRowsAndKeepsNameLoadoutAndUpgrades() {
        long first=add("Yeoman");
        units.rename(owner,roster,first,"Scout");units.setTrenchMole(owner,roster,first,true);set(first,"Bolt-Action Rifle",1);
        var copied=units.duplicate(owner,roster,first);
        var second=copied.units().getLast();
        assertNotEquals(first,second.id());
        assertEquals("Scout",second.customName());assertTrue(second.trenchMole());
        assertEquals(90,copied.roster().totalCost());
        rejected(()->units.duplicate(owner,roster,first));
        set(first,"Bolt-Action Rifle",0);
        assertEquals(1,gear.view(owner,roster,second.id()).equipment().size());
        units.rename(owner,roster,second.id(),"Second Scout");
        assertEquals("Scout",units.view(owner,roster).units().getFirst().customName());
        units.remove(owner,roster,second.id());
        assertEquals(1,units.view(owner,roster).units().size());
    }
    @Test void duplicateRejectsUnitEquipmentAndUpgradeLimitsWithoutPartialRows() {
        long leader=add("Lieutenant");rejected(()->units.duplicate(owner,roster,leader));
        long shock=add("Shock Trooper");set(shock,"Automatic Rifle",1);
        rejected(()->units.duplicate(owner,roster,shock));
        set(shock,"Automatic Rifle",0);units.setVariant(owner,roster,"eire");
        units.setUpgrade(owner,roster,shock,"fianna",true);units.setUpgrade(owner,roster,shock,"berserker",true);
        rejected(()->units.duplicate(owner,roster,shock));
    }
    @Test void copiedRosterPreservesVariantsGloryNamesAndFreshIds() {
        units.setVariant(owner,roster,"abyssinia");
        long holy=add("Holy Warrior");units.rename(owner,roster,holy,"Brother Thomas");
        units.setUpgrade(owner,roster,holy,"chewa",true);set(holy,"Anfarro (Warriors Crown)",1);set(holy,"Tabot",1);
        var original=transfer.snapshot(owner,roster);
        var copy=transfer.duplicate(owner,roster);
        assertNotEquals(roster,copy.id());assertEquals("Guard (copy)",copy.rosterName());
        assertEquals(original.file().units(),transfer.snapshot(owner,copy.id()).file().units());
        assertEquals("abyssinia",copy.variantCode());assertEquals(original.totalCost(),copy.totalCost());
        assertEquals(4,copy.glorySpent());
        long other=units.view(owner,copy.id()).units().getFirst().id();assertNotEquals(holy,other);
        units.rename(owner,copy.id(),other,"Brother James");
        assertEquals("Brother Thomas",units.view(owner,roster).units().getFirst().customName());
        rosters.delete(owner,copy.id());assertEquals(original,transfer.snapshot(owner,roster));
    }
    @Test void rosterCopiesUseValidNamesAtTheMaximumLength() {
        rosters.update(owner,roster,new RosterRequest("x".repeat(120),faction,700));
        var copy=transfer.duplicate(owner,roster);
        assertEquals(120,copy.rosterName().length());assertTrue(copy.rosterName().endsWith(" (copy)"));
    }
    @Test void compatibleSwitchKeepsIdsNamesAndGearAndRecalculatesDiscounts() {
        long entry=add("Yeoman");set(entry,"Great Sword/Axe",1);units.rename(owner,roster,entry,"North Guard");
        assertEquals(42,rosters.get(owner,roster).totalCost());
        var changed=rosters.update(owner,roster,new RosterRequest("Guard",faction,700,0,"alba"));
        assertEquals(34,changed.totalCost());
        var saved=units.view(owner,roster).units().getFirst();
        assertEquals(entry,saved.id());assertEquals("North Guard",saved.customName());
        assertEquals("Great Sword/Axe",gear.view(owner,roster,entry).equipment().getFirst().name());
        assertEquals(42,units.setVariant(owner,roster,"standard").roster().totalCost());
    }
    @Test void rejectedSwitchRestoresTheVariantBudgetTimestampAndLoadout() {
        long leader=add("Lieutenant");set(leader,"Reinforced Armour",1);
        rejected(()->units.setVariant(owner,roster,"eire"));
        rejected(()->rosters.update(owner,roster,new RosterRequest("Changed",faction,900,12,"eire")));
        set(leader,"Standard Armour",1);
        assertEquals("eire",units.setVariant(owner,roster,"eire").roster().variantCode());
    }
    @Test void exclusiveUnitsUpgradesAndTrenchMolesBlockIncompatibleSwitches() {
        units.setVariant(owner,roster,"abyssinia");long holy=add("Holy Warrior");
        rejected(()->units.setVariant(owner,roster,"standard"));
        units.remove(owner,roster,holy);long yeoman=add("Yeoman");
        units.setUpgrade(owner,roster,yeoman,"vanguard",true);
        rejected(()->units.setVariant(owner,roster,"standard"));
        units.setUpgrade(owner,roster,yeoman,"vanguard",false);units.setVariant(owner,roster,"standard");
        units.setTrenchMole(owner,roster,yeoman,true);
        rejected(()->units.setVariant(owner,roster,"prussia"));
        units.setTrenchMole(owner,roster,yeoman,false);
        var changed=units.setVariant(owner,roster,"prussia").roster();
        assertTrue(changed.unitIssues().stream().anyMatch(issue->issue.contains("2 more Shock Trooper")));
    }
    @Test void targetWarbandLimitsAreCheckedAcrossTheWholeRoster() {
        long a=add("Mechanized Heavy Infantry"),b=add("Mechanized Heavy Infantry");
        rejected(()->units.setVariant(owner,roster,"eire"));
        units.remove(owner,roster,a);units.remove(owner,roster,b);
        units.setVariant(owner,roster,"prussia");
        long[] entries={add("Yeoman"),add("Yeoman"),add("Yeoman")};
        for(long entry:entries) set(entry,"Submachine Gun",1);
        rejected(()->units.setVariant(owner,roster,"standard"));
        set(entries[0],"Submachine Gun",0);
        assertEquals("standard",units.setVariant(owner,roster,"standard").roster().variantCode());
    }
    @Test void customNamesRoundTripAndBadNamesRejectTheWholeImport() {
        long entry=add("Yeoman");units.rename(owner,roster,entry,"Saint Éloi");
        var source=transfer.snapshot(owner,roster);
        var copy=transfer.importFile(owner,json.valueToTree(source.file()));
        assertEquals(source,transfer.snapshot(owner,copy.id()));
        int before=rosters.list(owner).size();
        for(String value:new String[]{"123","null","[]","true","\"x\\ny\"","\""+"x".repeat(121)+"\""}) {
            var file=json.readTree("{\"version\":1,\"name\":\"Bad\",\"faction\":\"new-antioch\",\"ducatLimit\":700,\"units\":[{\"name\":\"Yeoman\",\"customName\":"+value+",\"equipment\":[]}]}");
            assertThrows(RosterService.InvalidRoster.class,()->transfer.importFile(owner,file));
        }
        assertEquals(before,rosters.list(owner).size());
    }
    HttpRequest rename(long target,long entry,String body,String token) {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/api/rosters/"+target+"/units/"+entry+"/name")).header("Content-Type","application/json").PUT(HttpRequest.BodyPublishers.ofString(body));
        if(token!=null) request.header("X-CSRF-TOKEN",token);
        return request.build();
    }
    @Test void namingAndCopyEndpointsEnforceSessionsOwnershipCsrfAndStrictText() throws Exception {
        long entry=add("Yeoman");
        try(var client=new AuthTestClient(port);var anonymous=new AuthTestClient(port)) {
            assertEquals(401,anonymous.send(rename(roster,entry,"{\"customName\":\"Scout\"}",anonymous.csrf())).statusCode());
            assertEquals(200,client.login(username,PASSWORD).statusCode());
            assertEquals(403,client.send(rename(roster,entry,"{\"customName\":\"Scout\"}",null)).statusCode());
            assertEquals(400,client.send(rename(roster,entry,"{\"customName\":123}",client.csrf())).statusCode());
            var response=client.send(rename(roster,entry,"{\"customName\":\"Scout\"}",client.csrf()));
            assertEquals(200,response.statusCode(),response.body());assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
            assertEquals(404,client.send(rename(roster,entry+999,"{\"customName\":\"Other\"}",client.csrf())).statusCode());
            var duplicate=client.postJson("/api/rosters/"+roster+"/duplicate",Map.of());
            assertEquals(201,duplicate.statusCode(),duplicate.body());
            assertTrue(duplicate.headers().firstValue("Location").isPresent());
            var unitCopy=client.postJson("/api/rosters/"+roster+"/units/"+entry+"/duplicate",Map.of());
            assertEquals(201,unitCopy.statusCode(),unitCopy.body());
            assertEquals(403,client.send(client.postRequest("/api/rosters/"+roster+"/duplicate","","application/json",null)).statusCode());
            assertEquals(401,anonymous.postJson("/api/rosters/"+roster+"/duplicate",Map.of()).statusCode());
        }
        String other="other_"+UUID.randomUUID().toString().replace("-", "");
        String hash=jdbc.queryForObject("SELECT password_hash FROM users WHERE id=?",String.class,owner);
        jdbc.update("INSERT INTO users(username,email,password_hash,username_normalized,email_normalized) VALUES (?,?,?,?,?)",other,other+"@example.invalid",hash,other,other+"@example.invalid");
        try(var stranger=new AuthTestClient(port)) {
            assertEquals(200,stranger.login(other,PASSWORD).statusCode());
            assertEquals(404,stranger.send(rename(roster,entry,"{\"customName\":\"Hidden\"}",stranger.csrf())).statusCode());
            assertEquals(404,stranger.postJson("/api/rosters/"+roster+"/duplicate",Map.of()).statusCode());
            assertEquals(404,stranger.postJson("/api/rosters/"+roster+"/units/"+entry+"/duplicate",Map.of()).statusCode());
        } finally {jdbc.update("DELETE FROM users WHERE username=?",other);}
        assertThrows(RosterService.MissingRoster.class,()->units.rename(owner+999,roster,entry,"Hidden"));
        assertThrows(RosterService.MissingRoster.class,()->units.duplicate(owner+999,roster,entry));
        assertThrows(RosterService.MissingRoster.class,()->transfer.duplicate(owner+999,roster));
    }
}
