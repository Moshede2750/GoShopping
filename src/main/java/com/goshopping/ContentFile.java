package com.goshopping;

import com.google.gson.*;
import com.google.gson.stream.*;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.goshopping.GameData.*;
import static com.goshopping.SettingsService.JSON;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

record ContentFile(int version, long revision, List<Definition> entries,List<Category> categories) {
    static String read(InputStream input) throws IOException {
        try (input) {
            byte[] bytes = input.readNBytes(8_388_609);
            check(bytes.length <= 8_388_608,LIMIT);
            return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        }
    }

    static String read(Path path) {
        try { return read(Files.newInputStream(path)); }
        catch (IOException ex) { throw new Failure(IO); }
    }

    void write(Path path) {
        String value = JSON.toJson(this);
        check(value.getBytes(StandardCharsets.UTF_8).length <= 8_388_608,LIMIT);
        try { Files.writeString(path,value,StandardOpenOption.CREATE_NEW); }
        catch (IOException ex) { throw new Failure(IO); }
    }

    static <T> T parse(String data, Class<T> type) {
        try (var reader = new JsonReader(new StringReader(data))) {
            JsonElement tree = element(reader,0);
            check(reader.peek() == JsonToken.END_DOCUMENT,CONTENT);
            T result = JSON.fromJson(tree,type);
            check(result != null && Engine.sorted(tree).toString().equals(Engine.sorted(JSON.toJsonTree(result)).toString()),CONTENT);
            return result;
        } catch (Failure ex) { throw ex; }
        catch (IOException | RuntimeException ex) { throw new Failure(CONTENT); }
    }

    private static JsonElement element(JsonReader in, int depth) throws IOException {
        check(depth <= 8,CONTENT);
        return switch (in.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject obj = new JsonObject();
                in.beginObject();
                while (in.hasNext()) {
                    String name = in.nextName();
                    check(obj.size() < 16 && !obj.has(name),CONTENT);
                    obj.add(name,element(in,depth+1));
                }
                in.endObject();
                yield obj;
            }
            case BEGIN_ARRAY -> {
                JsonArray array = new JsonArray();
                in.beginArray();
                while (in.hasNext()) {
                    check(array.size() < Categories.MAX,LIMIT);
                    array.add(element(in,depth+1));
                }
                in.endArray();
                yield array;
            }
            case NUMBER -> new JsonPrimitive(Long.parseLong(in.nextString()));
            case BOOLEAN -> new JsonPrimitive(in.nextBoolean());
            case STRING -> new JsonPrimitive(in.nextString());
            default -> throw new Failure(CONTENT);
        };
    }
}
