package edu.boisestate.cs408.trenchroster;

import edu.boisestate.cs408.trenchroster.roster.*;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class WarbandVariantTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired RosterService rosters;
    @Autowired RosterUnitService units;
    @Autowired RosterEquipmentService gear;
    @Autowired RosterTransferService transfer;
    @Autowired WarbandService warbands;
    @Autowired ObjectMapper json;
    long owner,faction,roster;

    @BeforeEach void setup() {
        String name="variant_"+UUID.randomUUID().toString().replace("-", "");
        jdbc.update("INSERT INTO users(username,email,password_hash,username_normalized,email_normalized) VALUES (?,?,?,?,?)",name,name+"@example.invalid","unused",name,name+"@example.invalid");
        owner=jdbc.queryForObject("SELECT id FROM users WHERE username=?",Long.class,name);
        faction=jdbc.queryForObject("SELECT id FROM factions WHERE slug='new-antioch'",Long.class);
    }
    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM rosters WHERE user_id=?",owner);
        jdbc.update("DELETE FROM users WHERE id=?",owner);
    }
    void variant(String code) { roster=rosters.create(owner,new RosterRequest("Warband",faction,700,11,code)).id(); }
    long add(String name) {
        long unit=jdbc.queryForObject("SELECT id FROM units WHERE name=?",Long.class,name);
        return units.add(owner,roster,unit).units().getLast().id();
    }
    RosterEquipmentService.EquipmentView set(long entry,String name,int qty) {
        long id=jdbc.queryForObject("SELECT id FROM equipment WHERE name=?",Long.class,name);
        return gear.set(owner,roster,entry,id,qty);
    }
    @Test void standardDefaultsAndVariantOwnershipArePreserved() {
        roster=rosters.create(owner,new RosterRequest("Old format",faction,700)).id();
        assertEquals("standard",rosters.get(owner,roster).variantCode());
        assertEquals(6,warbands.variants().size());
        assertEquals(8,units.view(owner,roster).availableUnits().size());
        assertThrows(RosterService.MissingRoster.class,()->units.setVariant(owner+999,roster,"alba"));
        units.setVariant(owner,roster,"papal");
        assertEquals(500,rosters.get(owner,roster).ducatLimit());
        assertEquals(11,rosters.get(owner,roster).gloryLimit());
        units.setVariant(owner,roster,"alba");
        add("Yeoman");
        units.setVariant(owner,roster,"eire");
        assertEquals("eire",rosters.get(owner,roster).variantCode());
    }
    @Test void papalLeadershipRelicAndSwissGuardLimits() {
        variant("papal");
        assertTrue(rosters.get(owner,roster).unitIssues().contains("Add a Trench Cleric."));
        long cleric=add("Trench Cleric"),lieutenant=add("Lieutenant");
        set(cleric,"Supreme Pontiff’s Crucifix",1);
        assertTrue(rosters.get(owner,roster).unitIssues().isEmpty());
        assertEquals(0,rosters.get(owner,roster).glorySpent());
        units.setUpgrade(owner,roster,lieutenant,"swiss-guard",true);
        units.setUpgrade(owner,roster,cleric,"swiss-guard",true);
        for(int i=0;i<3;i++) units.setUpgrade(owner,roster,add("Yeoman"),"swiss-guard",true);
        long extra=add("Yeoman");
        assertThrows(RosterService.InvalidRoster.class,()->units.setUpgrade(owner,roster,extra,"swiss-guard",true));
        assertThrows(RosterService.InvalidRoster.class,()->units.setTrenchMole(owner,roster,extra,true));
        assertEquals("Leader",units.view(owner,roster).units().getFirst().type());
    }
    @Test void eireUpgradesArmourAndWeaponRestrictions() {
        variant("eire");
        long shock=add("Shock Trooper");
        assertThrows(RosterService.InvalidRoster.class,()->units.setUpgrade(owner,roster,shock,"berserker",true));
        units.setUpgrade(owner,roster,shock,"fianna",true);
        units.setUpgrade(owner,roster,shock,"berserker",true);
        assertEquals(70,rosters.get(owner,roster).totalCost());
        assertThrows(RosterService.InvalidRoster.class,()->set(shock,"Standard Armour",1));
        assertThrows(RosterService.InvalidRoster.class,()->units.setUpgrade(owner,roster,shock,"fianna",false));
        assertThrows(RosterService.InvalidRoster.class,()->set(shock,"Machine Gun",1));
        long heavy=add("Mechanized Heavy Infantry");
        assertThrows(RosterService.InvalidRoster.class,()->set(heavy,"Great Sword/Axe",1));
        assertThrows(RosterService.InvalidRoster.class,()->add("Mechanized Heavy Infantry"));
        long lieutenant=add("Lieutenant");
        assertThrows(RosterService.InvalidRoster.class,()->set(lieutenant,"Reinforced Armour",1));
        assertFalse(units.profile(owner,roster,lieutenant).rules().stream().anyMatch(r->r.code().equals("hold-fire")));
    }
    @Test void albaDiscountMovesWithoutRoundingErrorsAndProfilesChange() {
        variant("alba");
        long a=add("Lieutenant"),b=add("Shock Trooper");
        set(b,"Great Sword/Axe",1);set(a,"Great Sword/Axe",1);
        var exported=transfer.snapshot(owner,roster);
        var imported=transfer.importFile(owner,json.valueToTree(exported.file()));
        assertEquals(exported.unitDetails(),transfer.snapshot(owner,imported.id()).unitDetails());
        assertEquals(70+45+4+7,rosters.get(owner,roster).totalCost());
        set(a,"Great Sword/Axe",0);
        assertEquals(70+45+4,rosters.get(owner,roster).totalCost());
        set(a,"Machine Armour",1);
        assertEquals("D6",units.profile(owner,roster,a).stats().chargeBonus());
        assertTrue(units.profile(owner,roster,b).rules().stream().anyMatch(r->r.code().equals("strong")));
        long heavy=add("Mechanized Heavy Infantry");
        assertEquals(0,units.profile(owner,roster,heavy).stats().rangedDice());
        assertEquals(1,units.profile(owner,roster,heavy).stats().meleeDice());
    }
    @Test void prussianMinimumsEquipmentAndGrenadeRange() {
        variant("prussia");
        assertFalse(warbands.view("prussia").rules().stream().anyMatch(r->r.summary().equals("Two pairs; each pair activates together.")));
        assertTrue(rosters.get(owner,roster).unitIssues().stream().anyMatch(s->s.contains("2 more Shock Trooper")));
        long shock=add("Shock Trooper");add("Shock Trooper");
        set(shock,"Automatic Pistol",1);
        assertThrows(RosterService.InvalidRoster.class,()->set(shock,"Grenade Launcher",1));
        assertThrows(RosterService.InvalidRoster.class,()->set(shock,"Martyrdom Pills",1));
        long grenade=jdbc.queryForObject("SELECT id FROM equipment WHERE name='Frag Grenades'",Long.class);
        assertEquals(12,units.equipmentProfile(owner,roster,shock,grenade).stats().rangeInches());
        units.setUpgrade(owner,roster,shock,"rapid-assault",true);
        assertFalse(units.profile(owner,roster,shock).rules().stream().anyMatch(r->r.code().equals("assault-drill")));
        assertThrows(RosterService.InvalidRoster.class,()->{add("Sniper Priest");add("Sniper Priest");});
    }
    @Test void abyssiniaHasHolyWarriorsChewaGearAndEffectiveCrownStats() {
        variant("abyssinia");
        assertFalse(units.view(owner,roster).availableUnits().stream().anyMatch(u->u.name().equals("Sniper Priest")));
        long holy=add("Holy Warrior");add("Holy Warrior");
        assertThrows(RosterService.InvalidRoster.class,()->add("Holy Warrior"));
        assertEquals(4,set(holy,"Tabot",1).roster().glorySpent());
        long shock=add("Shock Trooper");
        assertThrows(RosterService.InvalidRoster.class,()->set(shock,"Shotel",1));
        units.setUpgrade(owner,roster,shock,"chewa",true);
        set(shock,"Shotel",1);
        int before=units.profile(owner,roster,shock).stats().meleeDice();
        assertEquals(before+1,set(shock,"Anfarro (Warriors Crown)",1).unitProfile().meleeDice());
        assertThrows(RosterService.InvalidRoster.class,()->units.setUpgrade(owner,roster,shock,"chewa",false));
        long heavy=add("Mechanized Heavy Infantry");
        assertThrows(RosterService.InvalidRoster.class,()->set(heavy,"Machine Armour",1));
        assertTrue(units.profile(owner,roster,holy).rules().stream().anyMatch(r->r.code().equals("blessed-psalm")));
    }
    @Test void instrumentUpgradesCannotOutliveTheirEquipmentAndAmmoNeedsEligibleGun() {
        variant("eire");long a=add("Yeoman");
        assertThrows(RosterService.InvalidRoster.class,()->units.setUpgrade(owner,roster,a,"carnyx",true));
        set(a,"Musical Instrument",1);units.setUpgrade(owner,roster,a,"carnyx",true);
        assertThrows(RosterService.InvalidRoster.class,()->set(a,"Musical Instrument",0));
        long b=add("Yeoman");
        assertThrows(RosterService.InvalidRoster.class,()->set(b,"Armour-Piercing Bullets",1));
        set(b,"Bolt-Action Rifle",1);set(b,"Armour-Piercing Bullets",1);
        assertThrows(RosterService.InvalidRoster.class,()->set(b,"Bolt-Action Rifle",0));
    }
    @Test void variantJsonRoundTripKeepsUpgradesEquipmentAndCosts() {
        variant("abyssinia");long shock=add("Shock Trooper");
        units.setUpgrade(owner,roster,shock,"chewa",true);set(shock,"Shotel",1);
        var source=transfer.snapshot(owner,roster);
        var copy=transfer.importFile(owner,json.valueToTree(source.file()));
        assertEquals("abyssinia",copy.variantCode());
        assertEquals(source.totalCost(),copy.totalCost());
        assertEquals(source.file(),transfer.snapshot(owner,copy.id()).file());
    }
    @Test void equipmentMetadataIdentifiesExclusiveItemsWithoutDecoratingStoredNames() {
        variant("prussia");long shock=add("Shock Trooper");
        var available=gear.view(owner,roster,shock).availableEquipment();
        assertEquals("prussia",available.stream().filter(e->e.name().equals("Tank-Splitter Sword")).findFirst().orElseThrow().variantCode());
        assertNull(available.stream().filter(e->e.name().equals("Sword/Axe")).findFirst().orElseThrow().variantCode());
        var equipped=set(shock,"Tank-Splitter Sword",1).equipment().getFirst();
        assertEquals("Tank-Splitter Sword",equipped.name());
        assertEquals("prussia",equipped.variantCode());
        var exported=transfer.snapshot(owner,roster).file().units().getFirst().equipment().getFirst();
        assertEquals("Tank-Splitter Sword",exported.name());
    }

}
