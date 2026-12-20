package com.goshopping;

import java.util.*;
import static com.goshopping.Protocol.*;
import static com.goshopping.Protocol.Op.*;

/** Pure route, editor and request state shared by the screen and headless tests. */
final class Presentation {
    enum Phase { LOADING, DATA, EMPTY, PENDING, ERROR, STALE }
    record Route(Op op, String target, Query query, int scroll) {
        Route(Op op) { this(op,"",Query.FIRST,0); }
        Route page(int page) { return new Route(op,target,new Query(page,query.sort(),query.search(),query.filter()),0); }
        Route filter(String search,String filter,int sort) {
            return new Route(op,target,new Query(0,sort,search,filter),0);
        }
    }

    static final List<Op> ADMIN=List.of(OVERVIEW,HOLDS,OFFERS,RECYCLING,REWARDS,CATEGORIES,REPORTS,STORES,LOTS,
        SETTINGS,TRUSTED,BLOCKED,AUDIT);
    static List<Op> sections(boolean admin) {
        List<Op> all=List.of(HOME,SYSTEM,BUYBACK,MARKET,REQUESTS,MINE,DAILY,INBOX,HISTORY,OVERVIEW);
        return admin?all:all.subList(0,9);
    }
    static final List<String> GROUPS=List.of("currency","commerce","eligibility","safety","storage");
    static String group(String key) {
        return switch(key) {
            case "singular","plural","chinese","symbol","startingBalance","maxBalance","minTransfer","maxTransfer","timezone" -> "currency";
            case "checkIn","antiAlt","playSeconds","ageSeconds","claimHistory","trusted" -> "eligibility";
            case "categories","reports","reportSeconds","reporterLimit","targetLimit","filter","blocked",
                 "commentLength","descriptionLength","nameLength" -> "safety";
            case "buyerBps","marketBps","requestBps","listingFee","minPrice","maxPrice","shops","listings",
                 "perShop","requests","listingSeconds","requestSeconds","tradeUnits","maxQuantity" -> "commerce";
            default -> "storage";
        };
    }

    static Fees quote(ServerEconomyInfo info,Op op,long price,int n) {
        return Fees.quote(price,n,op==PURCHASE?info.buyer():0,op==PURCHASE?info.seller():op==FULFILL?info.fulfill():0);
    }
    static int affordable(ServerEconomyInfo info,Op op,long price,int maximum) {
        int low=0, high=maximum;
        while(low<high) {
            int n=low+(high-low+1)/2;
            try {
                if (quote(info,op,price,n).debit()<=info.balance()) { low=n; continue; }
            } catch (ArithmeticException overflow) { high=n-1; continue; }
            high=n-1;
        }
        return low;
    }
    static long number(String raw,long min,long max) {
        if (!raw.matches("[0-9]{1,19}")) throw new Rules.Failure(com.goshopping.api.Economy.Code.AMOUNT);
        long value;
        try { value=Long.parseLong(raw); }
        catch(NumberFormatException ex) { throw new Rules.Failure(com.goshopping.api.Economy.Code.OVERFLOW); }
        Rules.check(value>=min && value<=max,com.goshopping.api.Economy.Code.RANGE);
        return value;
    }
    static String notice(String type) { return "goshopping.notice."+type; }

    Request pending;
    Phase phase=Phase.LOADING;
    long deadline;
    boolean begin(Request next,long now) {
        if(pending!=null && pending.op().write) return false;
        pending=next;
        phase=next.op().write?Phase.PENDING:Phase.LOADING;
        deadline=now+12000;
        return true;
    }
    boolean accept(Response reply) {
        if(pending==null || !pending.id().equals(reply.id()) || pending.op()!=reply.op()) return false;
        pending=null;
        phase=switch(reply.code()) {
            case OK -> Phase.DATA;
            case CONFLICT -> Phase.STALE;
            default -> Phase.ERROR;
        };
        return true;
    }
    void cancel() { pending=null; }
    boolean expired(long now) {
        if (pending==null || now<deadline) return false;
        cancel();
        phase=Phase.ERROR;
        return true;
    }
}
