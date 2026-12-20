package com.goshopping;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.StringReader;
import com.goshopping.api.Economy.*;
import com.goshopping.api.Economy.Currency;
import java.nio.file.*;
import java.io.IOException;
import java.time.ZoneId;
import java.util.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

final class SettingsService {
    static final Gson JSON = new GsonBuilder().disableHtmlEscaping().create();
    record Settings(String singular, String plural, String chinese, String symbol,
                    long startingBalance, long maxBalance, long minTransfer, long maxTransfer,
                    int ledgerSize, int auditSize, int inboxSize, int cacheSize, int cacheSeconds,
                    String timezone, int holdSeconds, int namespaceHolds, int playerHolds,
                    int closedHolds, int sweepSize, int requestsPerSecond, Policy policy) {
        Settings { if (policy == null) policy = Policy.defaults(); }
        static Settings defaults() {
            return new Settings("Coin", "Coins", "金币", "¤", 0, 1_000_000_000_000L, 1, 1_000_000,
                4096, 1024, 64, 1024, 600, "UTC", 86400, 1024, 32, 512, 32, 20, Policy.defaults());
        }

        Currency currency() { return new Currency(singular, plural, chinese, symbol); }

        void validate() {
            policy.validate();
            text(singular,32);
            text(plural,32);
            text(chinese,32);
            text(symbol,8);
            text(timezone,64);
            ZoneId.of(timezone);
            check(startingBalance >= 0 && startingBalance <= maxBalance
                && minTransfer >= 1 && maxTransfer >= minTransfer && maxTransfer <= maxBalance, SETTING);
            bound(ledgerSize, 20000);
            bound(auditSize, 10000);
            bound(inboxSize, 256);
            bound(cacheSize, 4096);
            bound(cacheSeconds, 86400);
            bound(holdSeconds, 31536000);
            bound(namespaceHolds, 8192);
            bound(playerHolds, 1024);
            bound(closedHolds, 4096);
            bound(sweepSize, 256);
            bound(requestsPerSecond, 1000);
        }

        private void bound(int n, int max) { check(n >= 1 && n <= max, SETTING); }
    }

    private final Engine engine;
    private final Path file;

    SettingsService(Engine engine, Path directory) {
        this.engine = engine;
        this.file = directory.resolve("goshopping-settings.json");
    }

    Settings current() { engine.thread(); return engine.state.settings; }

    Periods.Window window(Periods period) {
        return period.at(engine.clock, ZoneId.of(current().timezone()));
    }

    private JsonObject values() {
        return values(current());
    }

    static JsonObject values(Settings settings) {
        JsonObject data = JSON.toJsonTree(settings).getAsJsonObject();
        data.remove("policy").getAsJsonObject().entrySet().forEach(e -> data.add(e.getKey(),e.getValue()));
        return data;
    }

    Result trust(Admin admin, UUID request, long revision, UUID id, boolean add) {
        return engine.adminRun(admin,request,"settings.trust",() -> {
            check(id != null,INVALID);
            return List.of(revision,id,add);
        },p -> {
            var list = new LinkedHashSet<>(Policy.csv(current().policy().trusted(),128));
            check(add ? list.add(id.toString()) : list.remove(id.toString()),add ? DUPLICATE : NOT_FOUND);
            var data = values();
            data.addProperty("trusted",String.join(",",list));
            update(p,revision,data);
            p.audit(admin,id.toString(),Boolean.toString(!add),Boolean.toString(add));
        });
    }

    private String summary(String value) {
        return value.length() <= 128 ? value : "length="+value.length();
    }

    Set<String> keys() { return Set.copyOf(values().keySet()); }

    String get(Admin admin, String key) {
        engine.require(admin);
        JsonElement value = values().get(key);
        check(value != null, SETTING);
        return value.getAsString();
    }

    Result set(Admin admin, UUID request, long revision, String key, String value) {
        return engine.adminRun(admin, request, "settings.set", () -> {
            text(key,32);
            check(value != null && value.length() <= 5000,SETTING);
            return List.of(revision,key,value);
        }, plan -> {
            String old = get(admin,key);
            JsonObject data = edited(admin,key,value);
            update(plan, revision, data.deepCopy());
            plan.audit(admin, key, summary(old), summary(data.get(key).getAsString()));
        });
    }

    private JsonObject edited(Admin admin, String key, String value) {
        get(admin,key);
        check(value != null && value.length() <= 5000,SETTING);
        JsonObject data = values();
        try {
            if (data.getAsJsonPrimitive(key).isString()) data.addProperty(key,value);
            else if (data.getAsJsonPrimitive(key).isBoolean()) {
                check(value.equals("true") || value.equals("false"),SETTING);
                data.addProperty(key,Boolean.valueOf(value));
            } else {
                check(value.matches("[0-9]+"), SETTING);
                data.addProperty(key,Long.parseLong(value));
            }
        } catch (NumberFormatException ex) { throw new Failure(SETTING); }
        return data;
    }

    void validate(Admin admin, long revision, String key, String value) {
        candidate(revision,edited(admin,key,value));
    }

    private void update(Engine.Plan plan, long revision, JsonObject data) {
        plan.settings = candidate(revision,data);
        plan.revision = Math.incrementExact(revision);
    }

    private Settings candidate(long revision, JsonObject data) {
        check(revision == engine.state.revision, CONFLICT);
        Settings validated;
        try {
            check(exchange(data,Long.MAX_VALUE).getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 16384,SETTING);
            JsonObject policy = new JsonObject();
            for (String key : JSON.toJsonTree(Policy.defaults()).getAsJsonObject().keySet()) {
                check(data.has(key),SETTING);
                policy.add(key,data.remove(key));
            }
            check(!data.has("policy"),SETTING);
            data.add("policy",policy);
            Settings candidate = JSON.fromJson(data, Settings.class);
            candidate.validate();
            JsonObject normalized = JSON.toJsonTree(candidate).getAsJsonObject();
            check(normalized.keySet().equals(data.keySet()), SETTING);
            for (var entry : data.entrySet()) {
                check(entry.getValue().toString().equals(normalized.get(entry.getKey()).toString()), SETTING);
            }
            validated = candidate;
        } catch (RuntimeException ex) { throw new Failure(SETTING); }
        engine.checkCapacity(validated);
        engine.state.game.checkLimits(validated.policy());
        return validated;
    }

    private String exchange(JsonObject values, long revision) {
        JsonObject root = new JsonObject();
        root.addProperty("revision",revision);
        root.add("settings",values);
        return new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create().toJson(root);
    }

    Result exportFile(Admin admin, UUID request) {
        return engine.adminRun(admin, request, "settings.export", List::of, plan -> {
            plan.audit(admin, file.getFileName().toString(), "", Long.toString(engine.state.revision));
            try {
                // Never overwrite an operator's pending edits.
                Files.writeString(file, exchange(values(),engine.state.revision),
                    StandardOpenOption.CREATE_NEW);
            } catch (IOException ex) {
                Engine.LOG.warn("Settings export failed", ex);
                throw new Failure(IO);
            }
        });
    }

    // Restrict the exchange file to a flat typed settings object and one integer revision.
    private JsonObject parse(String content) {
        try (var reader = new JsonReader(new StringReader(content))) {
            JsonObject root = new JsonObject();
            reader.beginObject();
            while (reader.hasNext()) {
                String name = reader.nextName();
                check(!root.has(name),SETTING);
                if (name.equals("revision")) root.addProperty(name,integer(reader));
                else {
                    check(name.equals("settings"),SETTING);
                    JsonObject values = new JsonObject();
                    reader.beginObject();
                    while (reader.hasNext()) {
                        String key = reader.nextName();
                        check(!values.has(key),SETTING);
                        if (reader.peek() == JsonToken.STRING) values.addProperty(key,reader.nextString());
                        else if (reader.peek() == JsonToken.BOOLEAN) values.addProperty(key,reader.nextBoolean());
                        else values.addProperty(key,integer(reader));
                    }
                    reader.endObject();
                    root.add(name,values);
                }
            }
            reader.endObject();
            check(reader.peek() == JsonToken.END_DOCUMENT && root.size() == 2, SETTING);
            return root;
        } catch (IOException | RuntimeException ex) { throw new Failure(SETTING); }
    }

    private long integer(JsonReader reader) throws IOException {
        check(reader.peek() == JsonToken.NUMBER,SETTING);
        return Long.parseLong(reader.nextString());
    }

    Result importFile(Admin admin, UUID request) {
        return engine.adminRun(admin, request, "settings.import", () -> {
            try (var input = Files.newInputStream(file)) {
                byte[] bytes = input.readNBytes(16385);
                check(bytes.length <= 16384, SETTING);
                return List.of(java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                    .decode(java.nio.ByteBuffer.wrap(bytes)).toString());
            } catch (IOException ex) {
                Engine.LOG.warn("Settings import failed", ex);
                throw new Failure(IO);
            }
        }, plan -> {
            try {
                JsonObject root = parse((String)plan.parameters.getFirst());
                long revision = Long.parseLong(root.get("revision").toString());
                update(plan, revision, root.getAsJsonObject("settings"));
                plan.audit(admin,"revision",Long.toString(revision),Long.toString(plan.revision));
            } catch (Failure ex) { throw ex; }
            catch (RuntimeException ex) { throw new Failure(SETTING); }
        });
    }
}
