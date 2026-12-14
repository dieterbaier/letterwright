package dieterbaier.letterwright.adapter.out.persistence;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.adapter.out.persistence.FaultyDataSource.Fault;
import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.Checksum;
import dieterbaier.letterwright.domain.model.DataContext;
import dieterbaier.letterwright.domain.model.Page;
import dieterbaier.letterwright.domain.model.PageRequest;
import dieterbaier.letterwright.domain.model.Pdf;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.UserId;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.domain.model.letter.LetterFromSnapshot;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.letter.LetterState;
import dieterbaier.letterwright.domain.model.snapshot.Snapshot;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotId;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotState;
import dieterbaier.letterwright.domain.model.template.LetterTemplate;
import dieterbaier.letterwright.domain.model.template.Letterhead;
import dieterbaier.letterwright.domain.model.template.LetterheadType;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import dieterbaier.letterwright.usecases.out.SaveOutcome;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import javax.sql.DataSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs against PostgreSQL and MariaDB (ADR-006). Each test stores its own templates and snapshots under new IDs and
 * creates its letters from them, as the use case does.
 */
class JdbcLetterRepositoryTest {

    private static final DataContext DATA = DataContext.from(Map.of("customer", "Erika Mustermann GmbH"));
    private static final Instant NOW = Instant.parse("2026-12-14T09:15:30.123Z");
    private static final byte[] PDF = "%PDF-1.7 payment reminder".getBytes(StandardCharsets.UTF_8);

    private final TemplateId letterheadId = TemplateId.generate();
    private final TemplateId templateId = TemplateId.generate();
    private final VersionReference letterheadVersion = new VersionReference(letterheadId, new VersionNumber(1));
    private final VersionReference templateVersion = new VersionReference(templateId, new VersionNumber(1));
    /** Unique per test, so that one test does not see the document keys of another. */
    private final String dms = "dms/" + UUID.randomUUID() + "/";
    /** Unique per test, so that the lists of one test do not see the letters of another. */
    private final BusinessReference customer = new BusinessReference("Customer", "4711-" + UUID.randomUUID());

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void savesTheLetterAndConsumesTheSnapshot(Database db) {
        JdbcLetterRepository repository = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        LetterFromSnapshot creation = create(snapshot, dms + "1", NOW.plusSeconds(60));

        assertThat(repository.save(creation)).isEqualTo(new SaveOutcome.Saved());

        Letter restored = repository.load(creation.letter().id()).orElseThrow();
        assertThat(restored.snapshot()).isEqualTo(snapshot.id());
        assertThat(restored.reference()).isEqualTo(customer);
        assertThat(restored.letterhead()).isEqualTo(letterheadVersion);
        assertThat(restored.letterTemplate()).isEqualTo(templateVersion);
        assertThat(restored.document()).isEqualTo(new DocumentReference(dms + "1"));
        assertThat(restored.pdfChecksum()).isEqualTo(Checksum.of(PDF));
        assertThat(restored.pdfSize()).isEqualTo(new PdfSize(PDF.length));
        assertThat(restored.created()).isEqualTo(Instant.parse("2026-12-14T09:16:30.123Z"));
        assertThat(restored.state()).isEqualTo(new LetterState.Visible());
        assertThat(snapshots(db).load(snapshot.id()).orElseThrow().state()).isEqualTo(new SnapshotState.Consumed());
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aSecondSaveOfTheSameSnapshotReturnsTheExistingLetter(Database db) {
        JdbcLetterRepository repository = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        LetterFromSnapshot first = create(snapshot, dms + "1", NOW);
        repository.save(first);

        SaveOutcome repeated = repository.save(create(snapshot, dms + "2", NOW));

        assertThat(repeated).isInstanceOfSatisfying(SaveOutcome.SnapshotAlreadyConsumed.class,
                consumed -> assertThat(consumed.existing().id()).isEqualTo(first.letter().id()));
        assertThat(repository.refersTo(new DocumentReference(dms + "2"))).as("nothing saved").isFalse();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void theExistingLetterIsReturnedAlsoWhenItIsLogicallyDeleted(Database db) {
        JdbcLetterRepository repository = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        LetterFromSnapshot first = create(snapshot, dms + "1", NOW);
        repository.save(first);
        repository.replace(first.letter().logicallyDeleted(NOW.plusSeconds(5)));

        SaveOutcome repeated = repository.save(create(snapshot, dms + "2", NOW));

        assertThat(repeated).isInstanceOfSatisfying(SaveOutcome.SnapshotAlreadyConsumed.class,
                consumed -> assertThat(consumed.existing().isVisible()).isFalse());
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aSaveAfterTheLetterWasHardDeletedReportsItRemoved(Database db) {
        JdbcLetterRepository repository = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        LetterFromSnapshot first = create(snapshot, dms + "1", NOW);
        repository.save(first);
        repository.remove(first.letter().id());

        assertThat(repository.save(create(snapshot, dms + "2", NOW))).isEqualTo(new SaveOutcome.LetterRemoved());
        assertThat(repository.forSnapshot(snapshot.id())).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aSaveFromASnapshotThatNoLongerExistsSavesNothing(Database db) {
        JdbcLetterRepository repository = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        snapshots(db).deleteIfOpen(snapshot.id());
        LetterFromSnapshot creation = create(snapshot, dms + "1", NOW);

        assertThat(repository.save(creation)).isEqualTo(new SaveOutcome.SnapshotNoLongerExists());
        assertThat(repository.load(creation.letter().id())).isEmpty();
    }

    /** A failure after the consumption leaves the snapshot open: nothing is half saved. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aFailureWhileInsertingTheLetterLeavesTheSnapshotOpen(Database db) {
        JdbcLetterRepository stored = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        DataSource faulty = FaultyDataSource.failing(db.dataSource(), "INSERT INTO lw_letter", 1, Fault.THROWS);
        JdbcLetterRepository repository = new JdbcLetterRepository(faulty, new DataSourceTransactionManager(faulty),
                TablePrefix.DEFAULT);
        LetterFromSnapshot creation = create(snapshot, dms + "1", NOW);

        assertThatThrownBy(() -> repository.save(creation)).hasRootCauseInstanceOf(SQLException.class);

        assertThat(snapshots(db).load(snapshot.id()).orElseThrow().state()).isEqualTo(new SnapshotState.Open(DATA));
        assertThat(stored.forSnapshot(snapshot.id())).isEmpty();
    }

    /**
     * Two saves of the same snapshot: the second waits for the lock of the first and then reports the letter of the
     * first. It runs in a host transaction that has already read, so on MariaDB its read view is older than the first
     * save; only a locking read finds the letter there.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void ofTwoConcurrentSavesTheSecondWaitsAndReturnsTheLetterOfTheFirst(Database db) throws Exception {
        JdbcLetterRepository repository = repository(db);
        Snapshot snapshot = storedSnapshot(db, customer, NOW);
        LetterFromSnapshot first = create(snapshot, dms + "1", NOW);
        TransactionTemplate firstSave = new TransactionTemplate(db.transactions());
        TransactionTemplate host = new TransactionTemplate(db.transactions());
        CountDownLatch saved = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CountDownLatch hostHasRead = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<SaveOutcome> winner = threads.submit(() -> firstSave.execute(status -> {
                Locks.await(hostHasRead);
                SaveOutcome outcome = repository.save(first);
                saved.countDown();
                Locks.await(commit);
                return outcome;
            }));
            Future<SaveOutcome> second = threads.submit(() -> host.execute(status -> {
                assertThat(repository.forSnapshot(snapshot.id())).as("read view before the first save").isEmpty();
                hostHasRead.countDown();
                Locks.await(saved);
                return repository.save(create(snapshot, dms + "2", NOW));
            }));
            assertThat(saved.await(30, SECONDS)).isTrue();

            Locks.awaitLockWait(db, "UPDATE lw_snapshot");
            assertThat(second).as("still blocked before the commit").isNotDone();
            commit.countDown();

            assertThat(winner.get(30, SECONDS)).isEqualTo(new SaveOutcome.Saved());
            assertThat(second.get(30, SECONDS)).isInstanceOfSatisfying(SaveOutcome.SnapshotAlreadyConsumed.class,
                    consumed -> assertThat(consumed.existing().id()).isEqualTo(first.letter().id()));
        } finally {
            hostHasRead.countDown();
            saved.countDown();
            commit.countDown();
            threads.shutdownNow();
        }
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aLogicalDeletionIsStoredWithItsTime(Database db) {
        JdbcLetterRepository repository = repository(db);
        LetterFromSnapshot creation = create(storedSnapshot(db, customer, NOW), dms + "1", NOW);
        repository.save(creation);

        repository.replace(creation.letter().logicallyDeleted(NOW.plusSeconds(90)));

        assertThat(repository.load(creation.letter().id()).orElseThrow().state())
                .isEqualTo(new LetterState.LogicallyDeleted(Instant.parse("2026-12-14T09:17:00.123Z")));
        assertThat(repository.forSnapshot(creation.letter().snapshot())).as("also a logically deleted one").isPresent();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void replacingALetterThatIsNotStoredFails(Database db) {
        JdbcLetterRepository repository = repository(db);
        Letter unsaved = create(storedSnapshot(db, customer, NOW), dms + "1", NOW).letter();

        assertThatThrownBy(() -> repository.replace(unsaved.logicallyDeleted(NOW)))
                .isInstanceOf(JdbcUpdateAffectedIncorrectNumberOfRowsException.class);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void removeDeletesTheLetterHard(Database db) {
        JdbcLetterRepository repository = repository(db);
        LetterFromSnapshot creation = create(storedSnapshot(db, customer, NOW), dms + "1", NOW);
        repository.save(creation);

        repository.remove(creation.letter().id());

        assertThat(repository.load(creation.letter().id())).isEmpty();
        assertThat(repository.refersTo(new DocumentReference(dms + "1"))).isFalse();
    }

    /**
     * Three visible letters, one logically deleted and one of another reference: page content, total and page count
     * count only the visible ones of the reference, newest first (QS-009 b).
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void visibleForFiltersBeforeItPagesAndCounts(Database db) {
        JdbcLetterRepository repository = repository(db);
        Letter oldest = saved(db, repository, customer, NOW);
        Letter middle = saved(db, repository, customer, NOW.plusSeconds(60));
        Letter deleted = saved(db, repository, customer, NOW.plusSeconds(120));
        Letter newest = saved(db, repository, customer, NOW.plusSeconds(180));
        repository.replace(deleted.logicallyDeleted(NOW.plusSeconds(200)));
        saved(db, repository, new BusinessReference("Customer", "other-" + UUID.randomUUID()), NOW.plusSeconds(240));

        Page<Letter> first = repository.visibleFor(customer, new PageRequest(0, 2));
        Page<Letter> second = repository.visibleFor(customer, new PageRequest(1, 2));

        assertThat(first.entries()).extracting(Letter::id).containsExactly(newest.id(), middle.id());
        assertThat(first.total()).isEqualTo(3);
        assertThat(first.pageCount()).isEqualTo(2);
        assertThat(second.entries()).extracting(Letter::id).containsExactly(oldest.id());
        assertThat(second.total()).isEqualTo(3);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aPagePastTheEndIsEmptyButKnowsTheTotal(Database db) {
        JdbcLetterRepository repository = repository(db);
        saved(db, repository, customer, NOW);
        saved(db, repository, customer, NOW.plusSeconds(60));

        Page<Letter> past = repository.visibleFor(customer, new PageRequest(5, 2));

        assertThat(past.entries()).isEmpty();
        assertThat(past.total()).isEqualTo(2);
        assertThat(repository.visibleFor(new BusinessReference("Customer", "none-" + UUID.randomUUID()),
                new PageRequest(0, 2)).total()).as("no letters at all").isZero();
    }

    /** Type and ID are separate values: the same characters split differently are another reference. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aReferenceIsFoundOnlyByItsExactTypeAndId(Database db) {
        JdbcLetterRepository repository = repository(db);
        String id = UUID.randomUUID().toString();
        saved(db, repository, new BusinessReference("Customer", id), NOW);

        assertThat(repository.visibleFor(new BusinessReference("Custome", "r" + id), new PageRequest(0, 10)).total())
                .isZero();
        assertThat(repository.visibleFor(new BusinessReference("Customer", id), new PageRequest(0, 10)).total())
                .isOne();
    }

    /** A hash that matches by collision is not enough: the query compares the full values as well. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aMatchingHashAloneFindsNothing(Database db) {
        JdbcLetterRepository repository = repository(db);
        BusinessReference other = new BusinessReference("Customer", "other-" + UUID.randomUUID());
        Letter letter = saved(db, repository, other, NOW);
        db.jdbc().sql("UPDATE lw_letter SET reference_hash = ?, document_key_hash = ? WHERE id = ?")
                .params(SearchHash.of(customer.type(), customer.id()), SearchHash.of("dms/forged"),
                        letter.id().value().toString())
                .update();

        assertThat(repository.visibleFor(customer, new PageRequest(0, 10)).total()).isZero();
        assertThat(repository.refersTo(new DocumentReference("dms/forged"))).isFalse();
    }

    /** Business reference and document key come from the host without a length limit (ADR-006). */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void storesAndFindsLongValuesOfTheHostWithoutLoss(Database db) {
        JdbcLetterRepository repository = repository(db);
        BusinessReference reference = new BusinessReference("T".repeat(256),
                UUID.randomUUID() + "|" + "k".repeat(10_000) + "|ä🚗");
        String key = "dms/" + "x".repeat(10_000) + "/ä🚗";
        LetterFromSnapshot creation = create(storedSnapshot(db, reference, NOW), key, NOW);
        repository.save(creation);

        Letter restored = repository.load(creation.letter().id()).orElseThrow();

        assertThat(restored.reference()).isEqualTo(reference);
        assertThat(restored.document()).isEqualTo(new DocumentReference(key));
        assertThat(repository.visibleFor(reference, new PageRequest(0, 10)).entries()).extracting(Letter::id)
                .containsExactly(creation.letter().id());
        assertThat(repository.refersTo(new DocumentReference(key))).isTrue();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void refersToCountsVisibleAndLogicallyDeletedLetters(Database db) {
        JdbcLetterRepository repository = repository(db);
        String visibleKey = "dms/" + UUID.randomUUID();
        String deletedKey = "dms/" + UUID.randomUUID();
        repository.save(create(storedSnapshot(db, customer, NOW), visibleKey, NOW));
        LetterFromSnapshot deleted = create(storedSnapshot(db, customer, NOW), deletedKey, NOW);
        repository.save(deleted);
        repository.replace(deleted.letter().logicallyDeleted(NOW));

        assertThat(repository.refersTo(new DocumentReference(visibleKey))).isTrue();
        assertThat(repository.refersTo(new DocumentReference(deletedKey))).isTrue();
        assertThat(repository.refersTo(new DocumentReference("dms/" + UUID.randomUUID()))).isFalse();
    }

    /** Inside the saving transaction the letter counts already; outside it does not until the commit (#100). */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void refersToSeesAnUncommittedSaveOnlyInsideItsTransaction(Database db) {
        JdbcLetterRepository repository = repository(db);
        String key = "dms/" + UUID.randomUUID();
        LetterFromSnapshot creation = create(storedSnapshot(db, customer, NOW), key, NOW);
        ExecutorService other = Executors.newSingleThreadExecutor();
        try {
            new TransactionTemplate(db.transactions()).executeWithoutResult(status -> {
                repository.save(creation);
                assertThat(repository.refersTo(new DocumentReference(key))).as("inside").isTrue();
                assertThat(outside(other, repository, key)).as("outside, before the commit").isFalse();
            });
            assertThat(outside(other, repository, key)).as("outside, after the commit").isTrue();
        } finally {
            other.shutdownNow();
        }
    }

    /**
     * The case from the review of #144: a cleanup run under {@code REPEATABLE READ} establishes its read view while a
     * save is still open. After the save commits, the run still gets {@code false} for the key; only a read state
     * established after the commit gets {@code true}. That is why the Java API asks for a fresh read state.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aCleanupRunWithAnOlderReadViewDoesNotSeeALetterCommittedSince(Database db) throws Exception {
        JdbcLetterRepository repository = repository(db);
        String key = "dms/" + UUID.randomUUID();
        DocumentReference document = new DocumentReference(key);
        LetterFromSnapshot creation = create(storedSnapshot(db, customer, NOW), key, NOW);
        TransactionTemplate cleanup = new TransactionTemplate(db.transactions());
        cleanup.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        CountDownLatch saveOpen = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService saving = Executors.newSingleThreadExecutor();
        try {
            Future<?> save = saving.submit(() -> new TransactionTemplate(db.transactions()).executeWithoutResult(s -> {
                repository.save(creation);
                saveOpen.countDown();
                Locks.await(commit);
            }));
            Locks.await(saveOpen);

            Boolean inOldReadView = cleanup.execute(status -> {
                assertThat(repository.refersTo(document)).as("establishes the read view").isFalse();
                commit.countDown();
                try {
                    save.get(30, SECONDS);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return repository.refersTo(document);
            });

            assertThat(inOldReadView).isFalse();
            assertThat(repository.refersTo(document)).as("fresh read state").isTrue();
        } finally {
            commit.countDown();
            saving.shutdownNow();
        }
    }

    /** A failed query is an exception and never an answer that would release a removal (#100). */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aDatabaseFailureInRefersToIsAnException(Database db) {
        DataSource faulty = FaultyDataSource.failing(db.dataSource(), "SELECT 1 FROM lw_letter", 1, Fault.THROWS);
        JdbcLetterRepository repository = new JdbcLetterRepository(faulty, new DataSourceTransactionManager(faulty),
                TablePrefix.DEFAULT);

        assertThatThrownBy(() -> repository.refersTo(new DocumentReference(dms + "1")))
                .hasRootCauseInstanceOf(SQLException.class);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void theSchemaAllowsOneLetterPerSnapshot(Database db) {
        JdbcLetterRepository repository = repository(db);
        Letter letter = saved(db, repository, customer, NOW);

        assertThatThrownBy(() -> db.jdbc().sql("INSERT INTO lw_letter (id, snapshot_id, reference_type, reference_id,"
                        + " reference_hash, letterhead_id, letterhead_number, letter_template_id, letter_template_number,"
                        + " document_key, document_key_hash, pdf_checksum, pdf_size, created, state)"
                        + " SELECT ?, snapshot_id, reference_type, reference_id, reference_hash, letterhead_id,"
                        + " letterhead_number, letter_template_id, letter_template_number, document_key,"
                        + " document_key_hash, pdf_checksum, pdf_size, created, state FROM lw_letter WHERE id = ?")
                .params(UUID.randomUUID().toString(), letter.id().value().toString()).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void theSchemaRejectsAStateWithoutItsDeletionTime(Database db) {
        JdbcLetterRepository repository = repository(db);
        Letter letter = saved(db, repository, customer, NOW);

        assertThatThrownBy(() -> db.jdbc().sql("UPDATE lw_letter SET state = 'LOGICALLY_DELETED' WHERE id = ?")
                .param(letter.id().value().toString()).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** The snapshot may expire and be deleted; the letter still protects its template versions (ADR-028). */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aLetterProtectsItsVersionsAfterItsSnapshotIsGone(Database db) {
        JdbcLetterRepository repository = repository(db);
        Letter letter = saved(db, repository, customer, NOW);
        db.jdbc().sql("DELETE FROM lw_snapshot WHERE id = ?").param(letter.snapshot().value().toString()).update();

        assertThat(repository.forSnapshot(letter.snapshot())).isPresent();
        assertThatThrownBy(() -> db.jdbc().sql("DELETE FROM lw_letter_template_version WHERE letter_template_id = ?")
                .param(templateId.value().toString()).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Asks on another connection, which sees only committed letters. */
    private static boolean outside(ExecutorService other, JdbcLetterRepository repository, String key) {
        try {
            return other.submit(() -> repository.refersTo(new DocumentReference(key))).get(30, SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    private Letter saved(Database db, JdbcLetterRepository repository, BusinessReference reference, Instant at) {
        LetterFromSnapshot creation = create(storedSnapshot(db, reference, at), "dms/" + UUID.randomUUID(), at);
        assertThat(repository.save(creation)).isEqualTo(new SaveOutcome.Saved());
        return creation.letter();
    }

    private static LetterFromSnapshot create(Snapshot snapshot, String key, Instant at) {
        return Letter.fromSnapshot(LetterId.generate(), snapshot, new DocumentReference(key), Pdf.of(PDF), at);
    }

    /** An open snapshot, created a little before {@code at} so that it is still valid then. */
    private Snapshot storedSnapshot(Database db, BusinessReference reference, Instant at) {
        Snapshot snapshot = Snapshot.create(SnapshotId.generate(), new UserId("erika"), reference, letterheadVersion,
                templateVersion, DATA, at.minus(Duration.ofSeconds(1)));
        snapshots(db).save(snapshot);
        return snapshot;
    }

    private static JdbcSnapshotStore snapshots(Database db) {
        return new JdbcSnapshotStore(db.dataSource(), TablePrefix.DEFAULT);
    }

    private JdbcLetterRepository repository(Database db) {
        StoredTemplates.insert(db, TablePrefix.DEFAULT, Letterhead.create(letterheadId, "Company",
                LetterheadType.BUSINESS_FORM_A, "<p>Letterhead</p>").publishDraft());
        StoredTemplates.insert(db, TablePrefix.DEFAULT, LetterTemplate.create(templateId, "Payment reminder",
                letterheadId, "Customer", "<p>Dear {{customer}}</p>").publishDraft());
        return new JdbcLetterRepository(db.dataSource(), db.transactions(), TablePrefix.DEFAULT);
    }
}
