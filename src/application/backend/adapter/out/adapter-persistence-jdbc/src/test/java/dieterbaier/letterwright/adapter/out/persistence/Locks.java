package dieterbaier.letterwright.adapter.out.persistence;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;

/** Helpers for tests in which two transactions contend for the same rows. */
final class Locks {

    private Locks() {
    }

    /**
     * Waits until the database reports a statement starting with {@code statement} as waiting for a lock: in
     * {@code pg_stat_activity} on PostgreSQL, in {@code information_schema.innodb_trx} on MariaDB.
     *
     * <p>InnoDB serves {@code innodb_trx} from a cache that it refreshes only when it was last read more than 100 ms ago.
     * Polling more often keeps the cache stale for good, so the interval is above that.
     */
    static void awaitLockWait(Database db, String statement) throws InterruptedException {
        String sql = switch (db.engine()) {
            case "PostgreSQL" -> "SELECT COUNT(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query LIKE ?";
            case "MariaDB" -> "SELECT COUNT(*) FROM information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'"
                    + " AND trx_query LIKE ?";
            default -> throw new IllegalArgumentException("No lock view for " + db.engine());
        };
        long deadline = System.nanoTime() + SECONDS.toNanos(30);
        while (db.jdbc().sql(sql).param(statement + "%").query(Integer.class).single() == 0) {
            assertThat(System.nanoTime()).as("%s reports the lock wait", db.engine()).isLessThan(deadline);
            MILLISECONDS.sleep(200);
        }
    }

    static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
