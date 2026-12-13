package dieterbaier.letterwright.adapter.out.persistence;

import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dieterbaier.letterwright.domain.model.DataContext;
import dieterbaier.letterwright.domain.model.template.LetterTemplate;
import dieterbaier.letterwright.domain.model.template.Letterhead;
import dieterbaier.letterwright.domain.model.template.LetterheadType;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.TemplateVersion;
import dieterbaier.letterwright.domain.model.template.TemplateVersionState;
import dieterbaier.letterwright.usecases.out.ReplaceOutcome;
import dieterbaier.letterwright.adapter.out.persistence.FaultyDataSource.Fault;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Runs against PostgreSQL and MariaDB (ADR-006). The repository has no operation to add a template yet; the test writes
 * the rows itself, so that reading is not checked against its own writing.
 */
class JdbcTemplateRepositoryTest {

    private static final DataContext SAMPLE = DataContext.from(Map.of(
            "name", "Erika Mustermann GmbH",
            "positions", List.of(Map.of("text", "Beratung", "amount", "1.200,00 €"), Map.of("text", "Ölwechsel 🚗")),
            "empty", List.of()));

    private final TemplateId letterheadId = TemplateId.generate();
    private final TemplateId templateId = TemplateId.generate();

    /** Version 1 superseded, version 2 published, version 3 a draft with sample data. */
    private final Letterhead letterhead = Letterhead.create(letterheadId, "Company", LetterheadType.BUSINESS_FORM_A,
                    "<p>Version 1</p>")
            .publishDraft()
            .newDraft("<p>Version 2</p>")
            .publishDraft()
            .newDraft("")
            .changeDraft("<p>Version 3 with {{name}}</p>", SAMPLE);

    /** Version 1 withdrawn, version 2 a draft. */
    private final LetterTemplate reminder = LetterTemplate.create(templateId, "Payment reminder", letterheadId,
                    "Customer", "<p>Dear {{name}}</p>")
            .publishDraft()
            .withdraw()
            .newDraft("<p>Dear {{name}}, again</p>");

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void restoresALetterheadWithAllVersions(Database db) {
        JdbcTemplateRepository repository = stored(db);

        Letterhead restored = repository.letterhead(letterheadId).orElseThrow();

        assertThat(restored.name()).isEqualTo("Company");
        assertThat(restored.type()).isEqualTo(LetterheadType.BUSINESS_FORM_A);
        assertThat(restored.versions()).extracting(TemplateVersion::state).containsExactly(
                TemplateVersionState.SUPERSEDED, TemplateVersionState.PUBLISHED, TemplateVersionState.DRAFT);
        assertThat(restored.versions()).extracting(TemplateVersion::content).containsExactly(
                "<p>Version 1</p>", "<p>Version 2</p>", "<p>Version 3 with {{name}}</p>");
        assertThat(restored.versions().get(2).sampleData()).isEqualTo(SAMPLE);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void restoresALetterTemplateWithLetterheadAndReferenceType(Database db) {
        JdbcTemplateRepository repository = stored(db);

        LetterTemplate restored = repository.letterTemplate(templateId).orElseThrow();

        assertThat(restored.name()).isEqualTo("Payment reminder");
        assertThat(restored.letterhead()).isEqualTo(letterheadId);
        assertThat(restored.referenceType()).isEqualTo("Customer");
        assertThat(restored.versions()).extracting(TemplateVersion::state)
                .containsExactly(TemplateVersionState.WITHDRAWN, TemplateVersionState.DRAFT);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void anUnknownIdHasNoTemplate(Database db) {
        JdbcTemplateRepository repository = stored(db);

        assertThat(repository.letterhead(TemplateId.generate())).isEmpty();
        assertThat(repository.letterTemplate(TemplateId.generate())).isEmpty();
        assertThat(repository.letterTemplate(letterheadId)).as("a letterhead is no letter template").isEmpty();
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void replacesALetterheadWhoseStoredStateIsUnchanged(Database db) {
        JdbcTemplateRepository repository = stored(db);
        Letterhead loaded = repository.letterhead(letterheadId).orElseThrow();
        Letterhead published = loaded.publishDraft();

        assertThat(repository.replace(loaded, published)).isEqualTo(new ReplaceOutcome.Replaced());

        assertThat(repository.letterhead(letterheadId).orElseThrow().versions())
                .extracting(TemplateVersion::state).containsExactly(TemplateVersionState.SUPERSEDED,
                        TemplateVersionState.SUPERSEDED, TemplateVersionState.PUBLISHED);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void replacesALetterTemplateWhoseStoredStateIsUnchanged(Database db) {
        JdbcTemplateRepository repository = stored(db);
        LetterTemplate loaded = repository.letterTemplate(templateId).orElseThrow();

        assertThat(repository.replace(loaded, loaded.changeDraft("<p>New</p>", SAMPLE)))
                .isEqualTo(new ReplaceOutcome.Replaced());

        TemplateVersion draft = repository.letterTemplate(templateId).orElseThrow().draft().orElseThrow();
        assertThat(draft.content()).isEqualTo("<p>New</p>");
        assertThat(draft.sampleData()).isEqualTo(SAMPLE);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aChangeInBetweenMakesTheLoadedStateStale(Database db) {
        JdbcTemplateRepository repository = stored(db);
        LetterTemplate loaded = repository.letterTemplate(templateId).orElseThrow();
        repository.replace(loaded, loaded.changeDraft("<p>Changed by someone else</p>"));

        assertThat(repository.replace(loaded, loaded.publishDraft())).isEqualTo(new ReplaceOutcome.Stale());

        assertThat(repository.letterTemplate(templateId).orElseThrow().draft().orElseThrow().content())
                .isEqualTo("<p>Changed by someone else</p>");
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aRenameInBetweenMakesTheLoadedStateStale(Database db) {
        JdbcTemplateRepository repository = stored(db);
        db.jdbc().sql("UPDATE lw_letterhead SET name = 'Renamed' WHERE id = ?").param(letterheadId.value().toString())
                .update();

        assertThat(repository.replace(letterhead, letterhead.publishDraft())).isEqualTo(new ReplaceOutcome.Stale());
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aRemovedTemplateCannotBeReplaced(Database db) {
        JdbcTemplateRepository repository = repository(db);

        assertThat(repository.replace(letterhead, letterhead.publishDraft())).isEqualTo(new ReplaceOutcome.Stale());
        assertThat(repository.replace(reminder, reminder.publishDraft())).isEqualTo(new ReplaceOutcome.Stale());
        assertThat(repository.letterhead(letterheadId)).isEmpty();
    }

    /**
     * The host's transaction read the template before a concurrent replacement committed. Under MariaDB's
     * {@code REPEATABLE READ} a plain read would still see the old state and overwrite the concurrent change.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aConcurrentReplacementIsSeenEvenInAnOlderSnapshot(Database db) {
        JdbcTemplateRepository repository = stored(db);
        TransactionTemplate host = new TransactionTemplate(db.transactions());
        TransactionTemplate concurrent = new TransactionTemplate(db.transactions());
        concurrent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        ReplaceOutcome outcome = host.execute(status -> {
            LetterTemplate loaded = repository.letterTemplate(templateId).orElseThrow();
            concurrent.executeWithoutResult(other ->
                    repository.replace(loaded, loaded.changeDraft("<p>Committed in between</p>")));
            return repository.replace(loaded, loaded.publishDraft());
        });

        assertThat(outcome).isEqualTo(new ReplaceOutcome.Stale());
        assertThat(repository.letterTemplate(templateId).orElseThrow().draft().orElseThrow().content())
                .isEqualTo("<p>Committed in between</p>");
    }

    /**
     * Both replace calls hold their transaction open at the same time: the second waits for the lock of the first and
     * then compares against its committed result.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void ofTwoContendingReplacementsTheSecondWaitsAndIsStale(Database db) throws Exception {
        JdbcTemplateRepository repository = stored(db);
        LetterTemplate loaded = repository.letterTemplate(templateId).orElseThrow();
        TransactionTemplate first = new TransactionTemplate(db.transactions());
        CountDownLatch replaced = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        ExecutorService threads = Executors.newFixedThreadPool(2);
        try {
            Future<ReplaceOutcome> winner = threads.submit(() -> first.execute(status -> {
                ReplaceOutcome outcome = repository.replace(loaded, loaded.changeDraft("<p>First</p>"));
                replaced.countDown();
                await(commit);
                return outcome;
            }));
            assertThat(replaced.await(30, SECONDS)).isTrue();
            Future<ReplaceOutcome> loser = threads.submit(() -> repository.replace(loaded, loaded.publishDraft()));

            assertThatThrownBy(() -> loser.get(500, MILLISECONDS)).as("waits for the lock")
                    .isInstanceOf(TimeoutException.class);
            commit.countDown();

            assertThat(winner.get(30, SECONDS)).isEqualTo(new ReplaceOutcome.Replaced());
            assertThat(loser.get(30, SECONDS)).isEqualTo(new ReplaceOutcome.Stale());
        } finally {
            commit.countDown();
            threads.shutdownNow();
        }
        TemplateVersion draft = repository.letterTemplate(templateId).orElseThrow().draft().orElseThrow();
        assertThat(draft.content()).isEqualTo("<p>First</p>");
    }

    /** Publishing changes two version rows; the second one fails after the header and the first were written. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aFailureWhileWritingTheVersionsReplacesNothing(Database db) {
        stored(db);
        DataSource faulty = FaultyDataSource.failing(db.dataSource(), "UPDATE lw_letterhead_version", 2, Fault.THROWS);
        JdbcTemplateRepository repository = new JdbcTemplateRepository(faulty,
                new DataSourceTransactionManager(faulty), TablePrefix.DEFAULT);

        assertThatThrownBy(() -> repository.replace(letterhead, letterhead.publishDraft()))
                .hasRootCauseInstanceOf(SQLException.class);

        assertStored(db, letterhead);
    }

    /** The failure rolls back the whole transaction of the host, including what the host wrote itself before. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aFailureInsideTheHostsTransactionRollsBackTheHostsWritesToo(Database db) {
        stored(db);
        DataSource faulty = FaultyDataSource.failing(db.dataSource(), "UPDATE lw_letterhead_version", 2, Fault.THROWS);
        DataSourceTransactionManager transactions = new DataSourceTransactionManager(faulty);
        JdbcTemplateRepository repository = new JdbcTemplateRepository(faulty, transactions, TablePrefix.DEFAULT);
        TransactionTemplate host = new TransactionTemplate(transactions);

        assertThatThrownBy(() -> host.execute(status -> {
            JdbcClient.create(faulty).sql("UPDATE lw_letter_template SET name = 'Written by the host' WHERE id = ?")
                    .param(templateId.value().toString()).update();
            return repository.replace(letterhead, letterhead.publishDraft());
        })).hasRootCauseInstanceOf(SQLException.class);

        assertStored(db, letterhead);
        assertThat(nameOf(db, templateId)).isEqualTo("Payment reminder");
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void anUpdateThatMatchesNoRowReplacesNothing(Database db) {
        stored(db);
        DataSource faulty = FaultyDataSource.failing(db.dataSource(), "UPDATE lw_letterhead SET", 1,
                Fault.MATCHES_NO_ROW);
        JdbcTemplateRepository repository = new JdbcTemplateRepository(faulty,
                new DataSourceTransactionManager(faulty), TablePrefix.DEFAULT);

        assertThatThrownBy(() -> repository.replace(letterhead, letterhead.publishDraft()))
                .isInstanceOf(JdbcUpdateAffectedIncorrectNumberOfRowsException.class);

        assertStored(db, letterhead);
    }

    /**
     * Snapshots and letters will protect the versions they refer to with restrictive foreign keys (ADR-028). Publishing
     * and starting a new draft must therefore leave the existing rows in place.
     */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aReplacementKeepsVersionRowsThatOthersReferTo(Database db) {
        JdbcTemplateRepository repository = stored(db);
        db.jdbc().sql("CREATE TABLE test_version_reference (letterhead_id varchar(36) NOT NULL, number int NOT NULL,"
                + " FOREIGN KEY (letterhead_id, number) REFERENCES lw_letterhead_version (letterhead_id, number))")
                .update();
        try {
            for (int number : List.of(1, 2)) {
                db.jdbc().sql("INSERT INTO test_version_reference (letterhead_id, number) VALUES (?, ?)")
                        .params(letterheadId.value().toString(), number).update();
            }
            Letterhead loaded = repository.letterhead(letterheadId).orElseThrow();

            assertThat(repository.replace(loaded, loaded.publishDraft().newDraft("<p>Version 4</p>")))
                    .isEqualTo(new ReplaceOutcome.Replaced());

            assertThat(repository.letterhead(letterheadId).orElseThrow().versions())
                    .extracting(TemplateVersion::state).containsExactly(TemplateVersionState.SUPERSEDED,
                            TemplateVersionState.SUPERSEDED, TemplateVersionState.PUBLISHED,
                            TemplateVersionState.DRAFT);
        } finally {
            db.jdbc().sql("DROP TABLE test_version_reference").update();
        }
    }

    /** The lock and the comparison protect only the loaded template; another one must not be overwritten unchecked. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aLetterheadCannotBeReplacedByAnotherOne(Database db) {
        JdbcTemplateRepository repository = stored(db);
        Letterhead other = Letterhead.create(TemplateId.generate(), "Other", LetterheadType.STANDARD, "<p>Other</p>");
        StoredTemplates.insert(db, TablePrefix.DEFAULT, other);

        assertThatThrownBy(() -> repository.replace(letterhead, other.publishDraft()))
                .isInstanceOf(IllegalArgumentException.class);

        assertStored(db, letterhead);
        assertStored(db, other);
    }

    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aLetterTemplateCannotBeReplacedByAnotherOne(Database db) {
        JdbcTemplateRepository repository = stored(db);
        LetterTemplate other = LetterTemplate.create(TemplateId.generate(), "Other", letterheadId, "Customer",
                "<p>Other</p>");
        StoredTemplates.insert(db, TablePrefix.DEFAULT, other);

        assertThatThrownBy(() -> repository.replace(reminder, other.publishDraft()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(versionsOf(repository.letterTemplate(templateId).orElseThrow().versions()))
                .isEqualTo(versionsOf(reminder.versions()));
        assertThat(versionsOf(repository.letterTemplate(other.id()).orElseThrow().versions()))
                .isEqualTo(versionsOf(other.versions()));
    }

    /** Removing a version is the separately guarded cleanup of ADR-028, never a side effect of a replacement. */
    @ParameterizedTest
    @MethodSource("dieterbaier.letterwright.adapter.out.persistence.Database#all")
    void aReplacementCannotDropAVersion(Database db) {
        JdbcTemplateRepository repository = stored(db);
        Letterhead withoutDraft = Letterhead.restore(letterheadId, letterhead.name(), letterhead.type(),
                letterhead.versions().subList(0, 2));

        assertThatThrownBy(() -> repository.replace(letterhead, withoutDraft))
                .isInstanceOf(IllegalArgumentException.class);

        assertStored(db, letterhead);
    }

    /** The host sets {@code letterwright.table-prefix} before the include and configures the adapter alike. */
    @Test
    void worksWithAnotherTablePrefix() {
        TablePrefix prefix = new TablePrefix("ltr_");
        for (Database db : Database.withPrefix("prefixed", prefix)) {
            StoredTemplates.clear(db, prefix);
            StoredTemplates.insert(db, prefix, letterhead);
            JdbcTemplateRepository repository = new JdbcTemplateRepository(db.dataSource(), db.transactions(), prefix);
            Letterhead loaded = repository.letterhead(letterheadId).orElseThrow();

            assertThat(repository.replace(loaded, loaded.publishDraft())).as(db.engine())
                    .isEqualTo(new ReplaceOutcome.Replaced());
            assertThat(db.jdbc().sql("SELECT COUNT(*) FROM ltr_letterhead_version").query(Integer.class).single())
                    .isEqualTo(3);
        }
    }

    private static void assertStored(Database db, Letterhead expected) {
        Letterhead stored = new JdbcTemplateRepository(db.dataSource(), db.transactions(), TablePrefix.DEFAULT)
                .letterhead(expected.id()).orElseThrow();
        assertThat(stored.name()).isEqualTo(expected.name());
        assertThat(versionsOf(stored.versions())).isEqualTo(versionsOf(expected.versions()));
    }

    private static String nameOf(Database db, TemplateId template) {
        return db.jdbc().sql("SELECT name FROM lw_letter_template WHERE id = ?").param(template.value().toString())
                .query(String.class).single();
    }

    private static List<List<Object>> versionsOf(List<TemplateVersion> versions) {
        return versions.stream()
                .map(version -> List.<Object>of(version.number(), version.state(), version.content(),
                        version.sampleData()))
                .toList();
    }

    private static void await(CountDownLatch latch) {
        try {
            assertThat(latch.await(30, SECONDS)).isTrue();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private JdbcTemplateRepository stored(Database db) {
        JdbcTemplateRepository repository = repository(db);
        StoredTemplates.insert(db, TablePrefix.DEFAULT, letterhead);
        StoredTemplates.insert(db, TablePrefix.DEFAULT, reminder);
        return repository;
    }

    private static JdbcTemplateRepository repository(Database db) {
        StoredTemplates.clear(db, TablePrefix.DEFAULT);
        return new JdbcTemplateRepository(db.dataSource(), db.transactions(), TablePrefix.DEFAULT);
    }
}
