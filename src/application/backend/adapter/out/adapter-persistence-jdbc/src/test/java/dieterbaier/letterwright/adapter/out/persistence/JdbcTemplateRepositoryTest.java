package dieterbaier.letterwright.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import dieterbaier.letterwright.domain.model.DataContext;
import dieterbaier.letterwright.domain.model.template.LetterTemplate;
import dieterbaier.letterwright.domain.model.template.Letterhead;
import dieterbaier.letterwright.domain.model.template.LetterheadType;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.TemplateVersion;
import dieterbaier.letterwright.domain.model.template.TemplateVersionState;
import dieterbaier.letterwright.usecases.out.ReplaceOutcome;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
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
