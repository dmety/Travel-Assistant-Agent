package com.travelassistant.server.service.itinerary;

import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** 同一行程的写操作先取得分片锁，再开始数据库事务；提交或回滚后才释放锁。 复合操作中的服务调用复用同一把锁和同一个事务。JSON 存储仅提供进程内互斥。 */
@Component
public final class ItineraryWrites {
    private final Object[] locks = new Object[64];
    private final TransactionTemplate transactions;

    public ItineraryWrites(
            @Qualifier("mysqlTransactions") Optional<TransactionTemplate> transactions) {
        this.transactions = transactions.orElse(null);
        java.util.Arrays.setAll(locks, index -> new Object());
    }

    public <T> T execute(String itineraryId, Supplier<T> action) {
        synchronized (locks[Math.floorMod(itineraryId.hashCode(), locks.length)]) {
            if (transactions == null) {
                return action.get();
            }
            return transactions.execute(status -> action.get());
        }
    }
}
