package com.goshopping;

import com.google.gson.*;
import com.goshopping.api.Economy.*;
import java.util.*;
import java.nio.file.*;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LocalizationTest {
    private JsonObject language(String code) throws Exception {
        try (var reader = Files.newBufferedReader(Path.of("src/main/resources/assets/goshopping/lang/"+code+".json"))) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    @Test void allMessagesAndArgumentsHaveTranslations() throws Exception {
        JsonObject en = language("en_us"), zh = language("zh_cn");
        assertEquals(en.keySet(),zh.keySet());
        for (Code code : Code.values()) if (code != Code.OK)
            assertTrue(en.has("goshopping.error."+code.name().toLowerCase(Locale.ROOT)),code.name());
        for (Status status : Status.values())
            assertTrue(en.has("goshopping.status."+status.name().toLowerCase(Locale.ROOT)));
        String source = Files.readString(Path.of("src/main/java/com/goshopping/EconomyCommands.java"));
        var calls = Pattern.compile("say\\(\"([a-z]+)\"").matcher(source);
        while (calls.find()) assertTrue(en.has("goshopping."+calls.group(1)),calls.group(1));
        for (String key : en.keySet()) {
            String left = en.get(key).getAsString(), right = zh.get(key).getAsString();
            assertFalse(left.isBlank() || right.isBlank());
            assertEquals(left.chars().filter(c -> c == '%').count(),right.chars().filter(c -> c == '%').count(),key);
        }
    }
}
