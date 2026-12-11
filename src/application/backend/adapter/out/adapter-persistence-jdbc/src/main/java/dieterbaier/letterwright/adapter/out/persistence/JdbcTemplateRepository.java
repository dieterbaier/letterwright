package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.template.LetterTemplate;
import dieterbaier.letterwright.domain.model.template.Letterhead;
import dieterbaier.letterwright.domain.model.template.LetterheadType;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.TemplateVersion;
import dieterbaier.letterwright.domain.model.template.TemplateVersionState;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.usecases.out.ReplaceOutcome;
import dieterbaier.letterwright.usecases.out.TemplateRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Letterheads and letter templates with their versions in the host's database (ADR-006, ADR-022).
 *
 * <p>{@link #replace} compares and writes in one transaction. It reads the stored state with {@code FOR UPDATE}: a
 * locking read waits for a concurrent replacement and then sees its committed result, even inside a transaction of the
 * host whose snapshot is older. A plain read could compare against that old snapshot and overwrite the concurrent
 * change.
 */
public final class JdbcTemplateRepository implements TemplateRepository {

    private static final String LOCK = " FOR UPDATE";

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final String letterheads;
    private final String letterheadVersions;
    private final String letterTemplates;
    private final String letterTemplateVersions;

    public JdbcTemplateRepository(DataSource dataSource, PlatformTransactionManager transactions, TablePrefix prefix) {
        this.jdbc = JdbcClient.create(dataSource);
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.letterheads = prefix.table("letterhead");
        this.letterheadVersions = prefix.table("letterhead_version");
        this.letterTemplates = prefix.table("letter_template");
        this.letterTemplateVersions = prefix.table("letter_template_version");
    }

    @Override
    public Optional<LetterTemplate> letterTemplate(TemplateId id) {
        return loadLetterTemplate(id, "");
    }

    @Override
    public Optional<Letterhead> letterhead(TemplateId id) {
        return loadLetterhead(id, "");
    }

    @Override
    public ReplaceOutcome replace(LetterTemplate loaded, LetterTemplate changed) {
        return transaction.execute(status -> {
            Optional<LetterTemplate> stored = loadLetterTemplate(loaded.id(), LOCK);
            if (stored.isEmpty() || !sameState(stored.get(), loaded)) {
                return new ReplaceOutcome.Stale();
            }
            jdbc.sql("UPDATE " + letterTemplates + " SET name = ?, letterhead_id = ?, reference_type = ? WHERE id = ?")
                    .params(changed.name(), text(changed.letterhead()), changed.referenceType(), text(changed.id()))
                    .update();
            writeVersions(letterTemplateVersions, "letter_template_id", changed.id(), changed.versions());
            return new ReplaceOutcome.Replaced();
        });
    }

    @Override
    public ReplaceOutcome replace(Letterhead loaded, Letterhead changed) {
        return transaction.execute(status -> {
            Optional<Letterhead> stored = loadLetterhead(loaded.id(), LOCK);
            if (stored.isEmpty() || !sameState(stored.get(), loaded)) {
                return new ReplaceOutcome.Stale();
            }
            jdbc.sql("UPDATE " + letterheads + " SET name = ?, type = ? WHERE id = ?")
                    .params(changed.name(), changed.type().name(), text(changed.id()))
                    .update();
            writeVersions(letterheadVersions, "letterhead_id", changed.id(), changed.versions());
            return new ReplaceOutcome.Replaced();
        });
    }

    private Optional<LetterTemplate> loadLetterTemplate(TemplateId id, String lock) {
        return jdbc.sql("SELECT name, letterhead_id, reference_type FROM " + letterTemplates + " WHERE id = ?" + lock)
                .param(text(id))
                .query((row, number) -> new LetterTemplateRow(row.getString("name"),
                        new TemplateId(UUID.fromString(row.getString("letterhead_id"))),
                        row.getString("reference_type")))
                .optional()
                .map(header -> LetterTemplate.restore(id, header.name(), header.letterhead(), header.referenceType(),
                        versions(letterTemplateVersions, "letter_template_id", id, lock)));
    }

    private Optional<Letterhead> loadLetterhead(TemplateId id, String lock) {
        return jdbc.sql("SELECT name, type FROM " + letterheads + " WHERE id = ?" + lock)
                .param(text(id))
                .query((row, number) -> new LetterheadRow(row.getString("name"),
                        LetterheadType.valueOf(row.getString("type"))))
                .optional()
                .map(header -> Letterhead.restore(id, header.name(), header.type(),
                        versions(letterheadVersions, "letterhead_id", id, lock)));
    }

    private List<TemplateVersion> versions(String table, String owner, TemplateId id, String lock) {
        return jdbc.sql("SELECT number, state, content, sample_data FROM " + table + " WHERE " + owner + " = ?"
                        + " ORDER BY number" + lock)
                .param(text(id))
                .query((row, number) -> TemplateVersion.restore(id, new VersionNumber(row.getInt("number")),
                        TemplateVersionState.valueOf(row.getString("state")), row.getString("content"),
                        SampleDataJson.read(row.getString("sample_data"))))
                .list();
    }

    /** Versions only grow and change state; replacing all rows keeps the mapping simple. */
    private void writeVersions(String table, String owner, TemplateId id, List<TemplateVersion> versions) {
        jdbc.sql("DELETE FROM " + table + " WHERE " + owner + " = ?").param(text(id)).update();
        for (TemplateVersion version : versions) {
            jdbc.sql("INSERT INTO " + table + " (" + owner + ", number, state, content, sample_data)"
                            + " VALUES (?, ?, ?, ?, ?)")
                    .params(text(id), version.number().value(), version.state().name(), version.content(),
                            SampleDataJson.write(version.sampleData()))
                    .update();
        }
    }

    /**
     * The whole stored state, not only the identity: templates are equal by their ID, versions by their reference. The
     * header counts too, so that a concurrent rename is not lost.
     */
    private static boolean sameState(LetterTemplate stored, LetterTemplate loaded) {
        return stored.name().equals(loaded.name()) && stored.letterhead().equals(loaded.letterhead())
                && stored.referenceType().equals(loaded.referenceType())
                && state(stored.versions()).equals(state(loaded.versions()));
    }

    private static boolean sameState(Letterhead stored, Letterhead loaded) {
        return stored.name().equals(loaded.name()) && stored.type() == loaded.type()
                && state(stored.versions()).equals(state(loaded.versions()));
    }

    private static List<List<Object>> state(List<TemplateVersion> versions) {
        return versions.stream()
                .map(version -> List.<Object>of(version.reference(), version.state(), version.content(),
                        version.sampleData()))
                .toList();
    }

    private static String text(TemplateId id) {
        return id.value().toString();
    }

    private record LetterTemplateRow(String name, TemplateId letterhead, String referenceType) {}

    private record LetterheadRow(String name, LetterheadType type) {}
}
