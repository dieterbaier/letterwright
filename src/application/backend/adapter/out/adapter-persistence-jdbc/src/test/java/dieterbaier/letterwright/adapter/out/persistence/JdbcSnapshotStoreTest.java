package dieterbaier.letterwright.adapter.out.persistence;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.DataContext;
import dieterbaier.letterwright.domain.model.UserId;
import dieterbaier.letterwright.domain.model.snapshot.Snapshot;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotId;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotState;
import dieterbaier.letterwright.domain.model.template.LetterTemplate;
import dieterbaier.letterwright.domain.model.template.Letterhead;
import dieterbaier.letterwright.domain.model.template.LetterheadType;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs against PostgreSQL and MariaDB (ADR-006). Each test stores its own templates under new IDs, because a snapshot
 * needs stored versions to refer to.
 */
class JdbcSnapshotStoreTest {

    private static final DataContext DATA = DataContext.from(Map.of(
            "customer", "Erika Mustermann GmbH",
            "positions", List.of(Map.of("text", "Ölwechsel 🚗", "amount", "89,90 €"))));
    private static final Instant NOW = Instant.parse("2026-12-14T09:15:30.123Z");

    private final TemplateId letterheadId = TemplateId.generate();
    private final TemplateId templateId = TemplateId.generate();
    private final VersionReference letterheadVersion = new VersionReference(letterheadId, new VersionNumber(1));
    private final VersionReference templateVersion = new VersionReference(templateId, new VersionNumber(1));
    private final Snapshot open = Snapshot.create(SnapshotId.generate(), new UserId("erika"),
            new BusinessReference("Customer", "4711"), letterheadVersion, templateVersion, DATA, NOW);

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void restoresAnOpenSnapshotWithItsDataContext(Database db) {
        JdbcSnapshotStore store = store(db);

        store.save(open);
        Snapshot restored = store.load(open.id()).orElseThrow();

        assertThat(restored.id()).isEqualTo(open.id());
        assertThat(restored.user()).isEqualTo(new UserId("erika"));
        assertThat(restored.reference()).isEqualTo(new BusinessReference("Customer", "4711"));
        assertThat(restored.letterhead()).isEqualTo(letterheadVersion);
        assertThat(restored.letterTemplate()).isEqualTo(templateVersion);
        assertThat(restored.expiry()).isEqualTo(Instant.parse("2026-12-14T09:45:30.123Z"));
        assertThat(restored.state()).isEqualTo(new SnapshotState.Open(DATA));
    }

    /**
     * The host contract sets no maximum length for user ID and business reference and allows composite keys
     * ({@code spi.BusinessReference}), so a value beyond the usual 255 characters must survive unchanged.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void storesLongValuesOfTheHostWithoutLoss(Database db) {
        JdbcSnapshotStore store = store(db);
        String user = "u".repeat(256);
        BusinessReference reference = new BusinessReference("T".repeat(256), "4711|" + "k".repeat(10_000) + "|ä🚗");
        Snapshot longValues = Snapshot.create(SnapshotId.generate(), new UserId(user), reference, letterheadVersion,
                templateVersion, DATA, NOW);

        store.save(longValues);
        Snapshot restored = store.load(longValues.id()).orElseThrow();

        assertThat(restored.user().value()).hasSize(256).isEqualTo(user);
        assertThat(restored.reference().type()).hasSize(256);
        assertThat(restored.reference()).isEqualTo(reference);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void anUnknownIdHasNoSnapshot(Database db) {
        JdbcSnapshotStore store = store(db);
        store.save(open);

        assertThat(store.load(SnapshotId.generate())).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void theExpiryKeepsMillisecondsAndCutsOffFinerParts(Database db) {
        JdbcSnapshotStore store = store(db);
        Snapshot finer = Snapshot.create(SnapshotId.generate(), new UserId("erika"),
                new BusinessReference("Customer", "4711"), letterheadVersion, templateVersion, DATA,
                Instant.parse("2026-12-14T09:15:30.123456789Z"));

        store.save(finer);

        assertThat(store.load(finer.id()).orElseThrow().expiry()).isEqualTo(Instant.parse("2026-12-14T09:45:30.123Z"));
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void consumingKeepsEverythingButTheDataContext(Database db) {
        JdbcSnapshotStore store = store(db);
        store.save(open);

        assertThat(store.consumeIfOpen(open.id())).isTrue();

        Snapshot consumed = store.load(open.id()).orElseThrow();
        assertThat(consumed.state()).isEqualTo(new SnapshotState.Consumed());
        assertThat(consumed.user()).isEqualTo(new UserId("erika"));
        assertThat(consumed.reference()).isEqualTo(new BusinessReference("Customer", "4711"));
        assertThat(consumed.letterhead()).isEqualTo(letterheadVersion);
        assertThat(consumed.letterTemplate()).isEqualTo(templateVersion);
        assertThat(consumed.expiry()).isEqualTo(Instant.parse("2026-12-14T09:45:30.123Z"));
        assertThat(dataContextColumnIsEmpty(db, open.id())).as("the data context is removed").isTrue();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aSnapshotIsConsumedOnlyOnce(Database db) {
        JdbcSnapshotStore store = store(db);
        store.save(open);
        store.consumeIfOpen(open.id());

        assertThat(store.consumeIfOpen(open.id())).isFalse();
        assertThat(store.consumeIfOpen(SnapshotId.generate())).as("an unknown one").isFalse();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void savesAConsumedSnapshotWithoutDataContext(Database db) {
        JdbcSnapshotStore store = store(db);

        store.save(open.consumed());

        assertThat(store.load(open.id()).orElseThrow().state()).isEqualTo(new SnapshotState.Consumed());
        assertThat(dataContextColumnIsEmpty(db, open.id())).isTrue();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void deleteIfOpenDeletesAnOpenSnapshot(Database db) {
        JdbcSnapshotStore store = store(db);
        store.save(open);

        store.deleteIfOpen(open.id());

        assertThat(store.load(open.id())).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void deleteIfOpenLeavesAConsumedSnapshot(Database db) {
        JdbcSnapshotStore store = store(db);
        store.save(open);
        store.consumeIfOpen(open.id());

        store.deleteIfOpen(open.id());

        assertThat(store.load(open.id()).orElseThrow().state()).isEqualTo(new SnapshotState.Consumed());
    }

    /**
     * A save consumes the snapshot and holds its transaction open; the deletion waits for its lock and then sees the
     * committed consumption. A check read before the deletion would still have seen an open snapshot.
     *
     * <p>The database itself reports that the deletion waits for a lock, before the save commits. Without that proof the
     * deletion could start only after the commit, and an implementation that reads and deletes separately would pass.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aSnapshotConsumedByAConcurrentSaveIsNotDeleted(Database db) throws Exception {
        JdbcSnapshotStore store = store(db);
        store.save(open);
        TransactionTemplate save = new TransactionTemplate(db.transactions());
        CountDownLatch consumed = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> saving = threads.submit(() -> save.execute(status -> {
                boolean result = store.consumeIfOpen(open.id());
                consumed.countDown();
                await(commit);
                return result;
            }));
            assertThat(consumed.await(30, SECONDS)).isTrue();
            Future<?> deleting = threads.submit(() -> store.deleteIfOpen(open.id()));

            awaitLockWait(db, "DELETE FROM lw_snapshot");
            assertThat(deleting).as("still blocked before the commit").isNotDone();
            commit.countDown();

            assertThat(saving.get(30, SECONDS)).isTrue();
            deleting.get(30, SECONDS);
        } finally {
            commit.countDown();
            threads.shutdownNow();
        }
        assertThat(store.load(open.id()).orElseThrow().state()).isEqualTo(new SnapshotState.Consumed());
    }

    /** Stored snapshots protect their versions from the cleanup of ADR-028, so they may only refer to stored ones. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aSnapshotRefersOnlyToStoredVersions(Database db) {
        JdbcSnapshotStore store = store(db);
        Snapshot unknownVersion = Snapshot.create(SnapshotId.generate(), new UserId("erika"),
                new BusinessReference("Customer", "4711"), letterheadVersion,
                new VersionReference(templateId, new VersionNumber(2)), DATA, NOW);

        assertThatThrownBy(() -> store.save(unknownVersion)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void theSchemaRejectsAnOpenSnapshotWithoutDataContext(Database db) {
        JdbcSnapshotStore store = store(db);
        store.save(open);

        assertThatThrownBy(() -> db.jdbc().sql("UPDATE lw_snapshot SET data_context = NULL WHERE id = ?")
                .param(open.id().value().toString()).update())
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> db.jdbc().sql("UPDATE lw_snapshot SET state = 'CONSUMED' WHERE id = ?")
                .param(open.id().value().toString()).update())
                .as("a consumed one with data context").isInstanceOf(DataIntegrityViolationException.class);
    }

    private JdbcSnapshotStore store(Database db) {
        StoredTemplates.insert(db, TablePrefix.DEFAULT, Letterhead.create(letterheadId, "Company",
                LetterheadType.BUSINESS_FORM_A, "<p>Letterhead</p>").publishDraft());
        StoredTemplates.insert(db, TablePrefix.DEFAULT, LetterTemplate.create(templateId, "Payment reminder",
                letterheadId, "Customer", "<p>Dear {{customer}}</p>").publishDraft());
        return new JdbcSnapshotStore(db.dataSource(), TablePrefix.DEFAULT);
    }

    private static boolean dataContextColumnIsEmpty(Database db, SnapshotId id) {
        return db.jdbc().sql("SELECT COUNT(*) FROM lw_snapshot WHERE id = ? AND data_context IS NULL")
                .param(id.value().toString())
                .query(Integer.class)
                .single() == 1;
    }

    /**
     * Waits until the database reports a statement starting with {@code statement} as waiting for a lock: in
     * {@code pg_stat_activity} on PostgreSQL, in {@code information_schema.innodb_trx} on MariaDB.
     *
     * <p>InnoDB serves {@code innodb_trx} from a cache that it refreshes only when it was last read more than 100 ms ago.
     * Polling more often keeps the cache stale for good, so the interval is above that.
     */
    private static void awaitLockWait(Database db, String statement) throws InterruptedException {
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

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
