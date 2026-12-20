package com.goshopping;

import java.text.Normalizer;
import java.util.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

// Serialized inside the single versioned settings record. Lists use comma-separated literals.
record Policy(int buyerBps, int marketBps, int requestBps, long listingFee, long minPrice, long maxPrice,
              int shops, int listings, int perShop, int requests, int maxQuantity, int tradeUnits,
              int listingSeconds, int requestSeconds, int sweepTicks, int salesHistory, int notifications,
              boolean checkIn, int claimHistory, boolean antiAlt, int ageSeconds, int playSeconds, String trusted,
              boolean filter, int nameLength, int descriptionLength, int commentLength, String blocked,
              String categories, int reportSeconds, int reporterLimit, int targetLimit, int reports) {
    static Policy defaults() {
        return new Policy(0,250,250,0,1,1_000_000_000L,3,64,32,16,1024,64,
            604800,604800,200,512,64,true,120,false,86400,3600,"",
            true,48,256,256,"","spam,abuse,other",60,16,128,4096);
    }

    void validate() {
        for (int b : new int[]{buyerBps,marketBps,requestBps}) check(b >= 0 && b <= 10000,SETTING);
        check(listingFee >= 0 && minPrice > 0 && maxPrice >= minPrice,SETTING);
        bound(shops,64);
        for (int n : new int[]{listings,perShop,requests}) bound(n,1024);
        bound(maxQuantity,6336);
        bound(tradeUnits,6336);
        for (int n : new int[]{listingSeconds,requestSeconds,ageSeconds,playSeconds,reportSeconds})
            check(n >= 0 && n <= 315360000,SETTING);
        bound(sweepTicks,72000);
        bound(salesHistory,8192);
        bound(notifications,256);
        bound(claimHistory,730);
        check(claimHistory >= 62,SETTING);
        bound(nameLength,96);
        bound(descriptionLength,512);
        bound(commentLength,512);
        bound(reporterLimit,1024);
        bound(targetLimit,1024);
        bound(reports,16384);
        for (String id : csv(trusted,128)) check(UUID.fromString(id).toString().equals(id),SETTING);
        for (String term : csv(blocked,64)) {
            text(term,48);
            check(!matchKey(term).isBlank(),SETTING);
        }
        check(!categories.isEmpty(),SETTING);
        for (String category : csv(categories,16)) check(category.matches("[a-z0-9_-]{1,24}"),SETTING);
    }

    private static void bound(int n, int max) { check(n >= 1 && n <= max,SETTING); }

    static List<String> csv(String value, int max) {
        if (value.isEmpty()) return List.of();
        var values = List.of(value.split(",",-1));
        check(values.size() <= max && new HashSet<>(values).size() == values.size(),SETTING);
        return values;
    }

    static String fold(String value) {
        return Normalizer.normalize(value,Normalizer.Form.NFKC).toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT)
            .replaceAll("[\\p{Z}\\s\\p{Cf}\\p{Cc}\\p{Mn}]","");
    }

    // Matching only. Never rewrite stored text, search results or category identities.
    private static String matchKey(String value) {
        return Normalizer.normalize(fold(value),Normalizer.Form.NFD).replaceAll("\\p{Mn}","")
            .replace('а','a').replace('е','e').replace('о','o').replace('р','p').replace('с','c')
            .replace('х','x').replace('і','i').replace('у','y');
    }

    String plain(String input, int max, boolean required, boolean player) {
        check(input != null,CHARACTERS);
        check(input.length() <= max*4,LONG_TEXT);
        String value = Normalizer.normalize(input,Normalizer.Form.NFKC)
            .replaceAll("\\p{Cf}","").replaceAll("\\p{Z}+"," ").strip();
        check(input.codePoints().noneMatch(Character::isISOControl) && !value.contains("§")
            && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(value),CHARACTERS);
        check(!required || !value.isBlank(),EMPTY_TEXT);
        check(value.length() <= max,LONG_TEXT);
        if (player && filter) {
            String key = matchKey(value);
            for (String term : csv(blocked,64)) check(!key.contains(matchKey(term)),BLOCKED);
        }
        return value;
    }
}
