package com.goshopping;

import java.time.*;
import java.util.*;
import com.goshopping.api.Economy.*;
import static com.goshopping.GameData.*;
import static com.goshopping.Rules.*;
import static com.goshopping.api.Economy.Code.*;
import static java.lang.Math.*;

final class CheckIn {
    record Eligibility(long ageLeft, long playLeft, boolean trusted) {
        boolean eligible() { return ageLeft == 0 && playLeft == 0; }
    }
    record View(long day, String zone, long reset, boolean claimed, long streak, long nextStreak,
                int position, Definition next, Stamp today, Eligibility eligibility, Code status) {}
    record DateCell(LocalDate date, long day, Stamp claim) {}
    private final Gameplay game;
    private final Engine e;
    private final GameData g;

    CheckIn(Gameplay game) { this.game = game; e = game.e; g = game.g; }

    private Eligibility eligibility(UUID id, long now) {
        Policy rules = game.policy();
        State.Account account = e.state.accounts.get(id);
        check(account != null,NOT_FOUND);
        boolean trusted = Policy.csv(rules.trusted(),128).contains(id.toString());
        if (!rules.antiAlt() || trusted) return new Eligibility(0,0,trusted);
        long age = max(0,now-account.firstSeen())/1000;
        return new Eligibility(max(0,rules.ageSeconds()-age),max(0,rules.playSeconds()-account.playtimeSeconds()),false);
    }

    View view(UUID player) {
        e.thread();
        return view(player,e.clock.millis());
    }

    private View view(UUID player, long now) {
        Eligibility eligibility = eligibility(player,now);
        ZoneId zone = ZoneId.of(e.settings.current().timezone());
        Clock clock = Clock.fixed(Instant.ofEpochMilli(now),zone);
        long day = LocalDate.now(clock).toEpochDay();
        long reset = Periods.DAY.at(clock,zone).next();
        Daily state = g.daily.get(player);
        boolean claimed = state != null && state.last() == day;
        long streak = state == null ? 0 : state.streak();
        long next = claimed || state != null && state.last() == day-1 ? incrementExact(streak) : 1;
        var cycle = game.catalog.cycle();
        int position = cycle.isEmpty() ? 0 : (int)((next-1)%cycle.size())+1;
        Definition reward = position == 0 ? null : cycle.get(position-1);
        Code status = !game.policy().checkIn() ? DISABLED : reward == null ? SCHEDULE
            : claimed ? CLAIMED : state != null && state.last() > day ? CLOCK
            : !eligibility.eligible() ? INELIGIBLE : OK;
        if (reward != null) {
            try { reward.stacks().forEach(s -> game.items.storage.validate(s.spec())); }
            catch (Failure ex) { status = SCHEDULE; }
        }
        return new View(day,zone.getId(),reset,claimed,streak,next,position,reward,
            claimed ? state.history().getLast() : null,eligibility,status);
    }

    List<DateCell> calendar(UUID player, YearMonth month) {
        e.thread();
        check(month != null && e.exists(player),INVALID);
        var current = YearMonth.from(Instant.ofEpochMilli(e.clock.millis()).atZone(ZoneId.of(e.settings.current().timezone())));
        check(!month.isBefore(current.minusMonths(24)) && !month.isAfter(current.plusMonths(1)),RANGE);
        Map<Long,Stamp> days = new HashMap<>();
        Daily state = g.daily.get(player);
        if (state != null) for (Stamp stamp : state.history()) days.put(stamp.day(),stamp);
        return month.atDay(1).datesUntil(month.plusMonths(1).atDay(1))
            .map(d -> new DateCell(d,d.toEpochDay(),days.get(d.toEpochDay()))).toList();
    }

    Result claim(UUID request, UUID player) {
        Result result = game.run(request,player,"daily.claim",p -> {
            View view = view(player,p.now);
            check(view.status() == OK,view.status());
            Definition d = view.next();
            if (!d.stacks().isEmpty()) p.items = game.items.prepare(player,d.stacks(),p.type,d.id(),p.now);
            p.mint = d.price();
            p.post(player,p.mint,0,null,null);
            List<Stamp> history = new ArrayList<>();
            if (g.daily.containsKey(player)) history.addAll(g.daily.get(player).history());
            history.add(new Stamp(view.day(),p.now,d.id(),view.position()));
            while (history.size() > game.policy().claimHistory()) history.removeFirst();
            Daily next = new Daily(view.day(),view.nextStreak(),history);
            p.writes.add(() -> g.daily.put(player,next));
            p.meta = Map.of("id",d.id(),"day",""+view.day(),"position",""+view.position(),"streak",""+next.streak(),"coins",""+p.mint);
            game.notice(p,player,p.type,p.meta);
            p.signal(player,d.id());
        });
        if (result.code() != INELIGIBLE) return result;
        Eligibility missing = eligibility(player,e.clock.millis());
        return new Result(INELIGIBLE,null,List.of(),""+missing.ageLeft(),""+missing.playLeft(),0);
    }
}
