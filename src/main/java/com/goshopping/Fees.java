package com.goshopping;

import java.math.BigInteger;
import java.util.Map;
import static java.lang.Math.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;

record Fees(long gross, long buyerFee, long sellerTax, long debit, long net, long burn) {
    static Fees quote(long price, int quantity, int buyer, int seller) {
        check(price > 0 && quantity > 0,AMOUNT);
        long gross = multiplyExact(price,quantity);
        long fee = portion(gross,buyer), tax = portion(gross,seller);
        return new Fees(gross,fee,tax,addExact(gross,fee),gross-tax,addExact(fee,tax));
    }

    private static long portion(long amount, int bps) {
        check(bps >= 0 && bps <= 10000,RANGE);
        return BigInteger.valueOf(amount).multiply(BigInteger.valueOf(bps)).divide(BigInteger.valueOf(10000)).longValueExact();
    }

    Map<String,String> receipt(Object id, int quantity) {
        return Map.of("id",id.toString(),"quantity",""+quantity,"gross",""+gross,"buyer",""+buyerFee,
            "tax",""+sellerTax,"net",""+net);
    }
}
