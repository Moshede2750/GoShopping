package com.goshopping;

import com.goshopping.api.Economy.*;
import java.util.*;
import static com.goshopping.api.Economy.Code.*;

final class Rules {
    static final class Failure extends RuntimeException {
        final Code code;
        Failure(Code code) { super(code.name()); this.code = code; }
    }

    static void check(boolean condition, Code code) {
        if (!condition) throw new Failure(code);
    }

    static Result error(Code code) { return new Result(code, null, List.of(), "", "", 0); }

    static void text(String value, int length) {
        check(value != null && value.length() <= length && !value.isBlank()
            && value.chars().noneMatch(c -> Character.isISOControl(c) || c == 167)
            && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(value), INVALID);
    }

    static void namespace(String value) {
        text(value, 48);
        check(value.matches("[a-z0-9_.-]+"), INVALID);
    }

    static void key(Key key) {
        check(key != null && key.id() != null, INVALID);
        namespace(key.namespace());
    }

    static void metadata(Map<String,String> data) {
        check(data != null && data.size() <= 6, INVALID);
        data.forEach((k,v) -> { namespace(k); text(v, 96); });
    }

    static int page(int limit) { return Math.clamp(limit, 1, 50); }
}
