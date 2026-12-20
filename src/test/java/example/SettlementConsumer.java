package example;

import com.goshopping.api.Economy;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Independent addon contract fixture. The host supplies the facade and advances server time. */
public final class SettlementConsumer {
    public record Pending(Economy.Key expiring, Economy.Key recovery, UUID request) {}

    public static Pending run(Economy api, UUID buyer, UUID seller, long deadline) {
        UUID id=UUID.randomUUID();
        var receipt=api.hold(id,"auction",buyer,120,"bid",Map.of(),0);
        assertTrue(receipt.ok());
        var key=receipt.holds().getFirst().key();
        assertEquals(receipt,api.hold(id,"auction",buyer,120,"bid",Map.of(),0));
        assertEquals(Economy.Code.CONFLICT,api.hold(id,"auction",buyer,121,"bid",Map.of(),0).code());
        assertEquals(Economy.Code.FORBIDDEN,api.release(UUID.randomUUID(),"foreign",key,1).code());
        assertTrue(api.capture(UUID.randomUUID(),"auction",key,30,Map.of(seller,27L),3).ok());
        assertTrue(api.release(UUID.randomUUID(),"auction",key,20).ok());
        assertEquals(70,api.find(key).orElseThrow().remaining());
        var second=api.hold(UUID.randomUUID(),"auction",buyer,25,"deposit",Map.of(),0).holds().getFirst().key();
        var take=Economy.Leg.capture(key,50,Map.of(seller,49L),1);
        assertFalse(api.settle(UUID.randomUUID(),"auction",List.of(take,Economy.Leg.release(second,26))).ok());
        assertEquals(70,api.find(key).orElseThrow().remaining());
        assertEquals(27,api.balance(seller).orElseThrow());
        var batch=List.of(take,Economy.Leg.release(key,20),Economy.Leg.release(second,25));
        var batchId=UUID.randomUUID();
        var result=api.settle(batchId,"auction",batch);
        assertTrue(result.ok());
        assertEquals(result,api.settle(batchId,"auction",batch));
        assertEquals(Economy.Code.CONFLICT,api.settle(batchId,"auction",batch.reversed()).code());
        assertEquals(0,api.find(key).orElseThrow().remaining());
        var expiring=api.hold(UUID.randomUUID(),"auction",buyer,7,"timeout",Map.of(),deadline);
        var recovery=api.hold(UUID.randomUUID(),"auction",buyer,9,"recovery",Map.of(),0);
        return new Pending(expiring.holds().getFirst().key(),recovery.holds().getFirst().key(),id);
    }

    public static void verify(Economy api, Pending pending, UUID buyer, UUID seller) {
        assertEquals(Economy.Status.EXPIRED,api.find(pending.expiring()).orElseThrow().status());
        assertEquals(Economy.Status.RECOVERED,api.find(pending.recovery()).orElseThrow().status());
        assertEquals(Economy.Code.CONFLICT,api.hold(pending.request(),"auction",buyer,120,"bid",Map.of(),0).code());
        assertEquals(920,api.balance(buyer).orElseThrow());
        assertEquals(76,api.balance(seller).orElseThrow());
    }
}
