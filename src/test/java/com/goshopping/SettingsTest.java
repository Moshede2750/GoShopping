package com.goshopping;

import java.nio.file.*;
import java.util.*;
import com.google.gson.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static com.goshopping.api.Economy.Code.*;
import static org.junit.jupiter.api.Assertions.*;

class SettingsTest extends Fixture {
    @Test void liveValidationAndDisplay() {
        var original = e.settings.current();
        code(SETTING,set("missing","3"));
        code(SETTING,set("maxBalance","1"));
        code(SETTING,set("minTransfer","1000001"));
        code(SETTING,set("cacheSeconds","0"));
        code(SETTING,set("holdSeconds","31536001"));
        code(SETTING,set("singular","x".repeat(33)));
        code(SETTING,set("timezone","Unknown/Nowhere"));
        code(SETTING,set("startingBalance","1.5"));
        assertEquals(original,e.settings.current());
        assertEquals(0,e.state.revision);
        ok(set("minTransfer","10"));
        code(RANGE,pay(id(),9));
        ok(set("maxTransfer","11"));
        code(RANGE,pay(id(),12));
        ok(set("startingBalance","177"));
        UUID third = id();
        ok(e.join(third,"Third"));
        assertEquals(177,balance(third));
        ok(set("singular","Shell"));
        ok(set("plural","Shells"));
        ok(set("symbol","S"));
        assertEquals("1,234,567",e.currency().number(1234567));
        assertEquals("Shell",e.currency().name(1,false));
        assertEquals("Shells",e.currency().name(0,false));
        assertEquals("金币",e.currency().name(2,true));
        assertEquals("S",e.currency().symbol());
        conserved();
    }

    @Test void linkedSettingsAndPeriodChanges() {
        long utcReset = e.settings.window(Periods.DAY).next();
        ok(set("timezone","Asia/Shanghai"));
        assertEquals(utcReset-8*3600000L,e.settings.window(Periods.DAY).next());
        hold(500);
        ok(set("maxTransfer","100"));
        code(CAP,set("maxBalance","999"));
        ok(set("maxBalance","1000"));
        reload();
        assertEquals(utcReset-8*3600000L,e.settings.window(Periods.DAY).next());
    }

    @Test void revisionAndAdminChecks() {
        UUID request = id();
        var result = ok(e.settings.set(OP,request,0,"timezone","Asia/Shanghai"));
        code(FORBIDDEN,e.settings.set(USER,request,0,"timezone","Asia/Shanghai"));
        assertThrows(Rules.Failure.class,() -> e.settings.get(USER,"timezone"));
        code(FORBIDDEN,e.settings.exportFile(USER,id()));
        code(FORBIDDEN,e.settings.importFile(USER,id()));
        code(CONFLICT,e.settings.set(OP,id(),0,"timezone","UTC"));
        reload();
        assertEquals(result,e.settings.set(OP,request,0,"timezone","Asia/Shanghai"));
        assertEquals(1,e.state.revision);
        assertEquals("Asia/Shanghai",e.settings.get(OP,"timezone"));
        assertEquals("UTC",e.audits(OP,0,1).getFirst().before());
    }

    @Test void settingsCannotOverwriteStateOrStaleEdits() throws Exception {
        var key = hold(50);
        ok(e.settings.exportFile(OP,id()));
        Path file = dir.resolve("goshopping-settings.json");
        var root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        root.getAsJsonObject("settings").addProperty("startingBalance",50);
        Files.writeString(file,root.toString());
        code(IO,e.settings.exportFile(OP,id()));
        reload();
        assertEquals(0,e.settings.current().startingBalance());
        ok(e.settings.importFile(OP,id()));
        assertEquals(50,e.settings.current().startingBalance());
        code(CONFLICT,e.settings.importFile(OP,id()));
        root.addProperty("revision",1);
        root.getAsJsonObject("settings").addProperty("inboxSize","5");
        Files.writeString(file,root.toString());
        code(SETTING,e.settings.importFile(OP,id()));
        reload();
        assertEquals(50,e.find(key).orElseThrow().remaining());
        assertEquals(950,balance(A));
        assertEquals(50,e.settings.current().startingBalance());
        conserved();
    }

    @Test void malformedSettingsAndDuplicateKeysDoNotApply() throws Exception {
        ok(e.settings.exportFile(OP,id()));
        Path file = dir.resolve("goshopping-settings.json");
        String content = Files.readString(file);
        Files.writeString(file,content.replace("\"revision\": 0","\"revision\": 1, \"revision\": 0"));
        code(SETTING,e.settings.importFile(OP,id()));
        Files.writeString(file,"x".repeat(16385));
        code(SETTING,e.settings.importFile(OP,id()));
        assertEquals(0,e.state.revision);
    }

    @Test void unknownAndDamagedSavesArePreserved() {
        var tag = new WorldData(e.state).save(new CompoundTag(),null);
        tag.putInt("schema",999);
        var locked = WorldData.load(tag,null);
        assertNull(locked.state);
        assertFalse(locked.isDirty());
        assertEquals(tag,locked.save(new CompoundTag(),null));
        tag.putInt("schema",2);
        tag.putLong("minted",2);
        assertNull(WorldData.load(tag,null).state);
        tag.putLong("minted",1000);
        tag.remove("players");
        assertNull(WorldData.load(tag,null).state);
    }

    @Test void migrationRetainsExtraSectionsAndUnknownTypes() {
        ok(e.transfer(id(),A,B,1,"addon:future",Map.of()));
        var tag = new WorldData(e.state).save(new CompoundTag(),null);
        tag.putInt("schema",1);
        tag.remove("holds");
        tag.putString("additional","kept");
        var rows = tag.getList("players",Tag.TAG_BYTE_ARRAY);
        var utf = java.nio.charset.StandardCharsets.UTF_8;
        var row = JsonParser.parseString(new String(((ByteArrayTag)rows.get(0)).getAsByteArray(),utf)).getAsJsonObject();
        row.getAsJsonObject("account").remove("firstSeen");
        rows.set(0,new ByteArrayTag(row.toString().getBytes(utf)));
        var data = WorldData.load(tag,null);
        assertNotNull(data.state);
        assertTrue(data.isDirty());
        assertEquals(clock.millis(),data.state.accounts.get(A).firstSeen());
        assertEquals("addon:future",data.state.ledger.getLast().type());
        var saved = data.save(new CompoundTag(),null);
        assertEquals(2,saved.getInt("schema"));
        assertEquals("kept",saved.getString("additional"));
    }

    @Test void boundsOnRateAndRetentionApplyImmediately() {
        ok(set("auditSize","1"));
        assertEquals(1,e.state.audit.size());
        ok(set("requestsPerSecond","1"));
        UUID id = id();
        ok(pay(id,10));
        ok(pay(id,10));
        code(RATE,pay(id(),10));
        now = now.plusSeconds(1);
        ok(pay(id(),10));
    }
}
