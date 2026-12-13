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
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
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
 *
 * <p>It writes only the versions that changed and never deletes one: snapshots and letters will refer to stored
 * versions through restrictive foreign keys, and removing a version is the separately guarded cleanup of ADR-028.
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
        requireSuccessor(loaded.id(), loaded.versions(), changed.id(), changed.versions());
        return transaction.execute(status -> {
            Optional<LetterTemplate> stored = loadLetterTemplate(loaded.id(), LOCK);
            if (stored.isEmpty() || !sameState(stored.get(), loaded)) {
                return new ReplaceOutcome.Stale();
            }
            updateOne("UPDATE " + letterTemplates + " SET name = ?, letterhead_id = ?, reference_type = ? WHERE id = ?",
                    changed.name(), text(changed.letterhead()), changed.referenceType(), text(changed.id()));
            writeChangedVersions(letterTemplateVersions, "letter_template_id", stored.get().versions(),
                    changed.versions());
            return new ReplaceOutcome.Replaced();
        });
    }

    @Override
    public ReplaceOutcome replace(Letterhead loaded, Letterhead changed) {
        requireSuccessor(loaded.id(), loaded.versions(), changed.id(), changed.versions());
        return transaction.execute(status -> {
            Optional<Letterhead> stored = loadLetterhead(loaded.id(), LOCK);
            if (stored.isEmpty() || !sameState(stored.get(), loaded)) {
                return new ReplaceOutcome.Stale();
            }
            updateOne("UPDATE " + letterheads + " SET name = ?, type = ? WHERE id = ?",
                    changed.name(), changed.type().name(), text(changed.id()));
            writeChangedVersions(letterheadVersions, "letterhead_id", stored.get().versions(), changed.versions());
            return new ReplaceOutcome.Replaced();
        });
    }

    /**
     * Rejected before anything is read or written: the lock and the comparison protect {@code loaded}, so a
     * {@code changed} of another template would overwrite that one unchecked, and a missing version would have to be
     * deleted.
     */
    private static void requireSuccessor(TemplateId loaded, List<TemplateVersion> loadedVersions, TemplateId changed,
            List<TemplateVersion> changedVersions) {
        if (!loaded.equals(changed)) {
            throw new IllegalArgumentException("A template can only be replaced by a state of itself: " + loaded
                    + " is not " + changed);
        }
        if (!numbers(changedVersions).containsAll(numbers(loadedVersions))) {
            throw new IllegalArgumentException("A replacement keeps every version of template " + loaded);
        }
    }

    private static List<VersionNumber> numbers(List<TemplateVersion> versions) {
        return versions.stream().map(TemplateVersion::number).toList();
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

    /**
     * Inserts new versions and updates changed ones; an unchanged version, typically the history, is not written.
     * A publication touches at most two rows, so the statements are not batched.
     */
    private void writeChangedVersions(String table, String owner, List<TemplateVersion> stored,
            List<TemplateVersion> changed) {
        Map<VersionNumber, TemplateVersion> before = stored.stream()
                .collect(Collectors.toMap(TemplateVersion::number, Function.identity()));
        for (TemplateVersion version : changed) {
            TemplateVersion previous = before.get(version.number());
            if (previous == null) {
                jdbc.sql("INSERT INTO " + table + " (" + owner + ", number, state, content, sample_data)"
                                + " VALUES (?, ?, ?, ?, ?)")
                        .params(text(version.template()), version.number().value(), version.state().name(),
                                version.content(), SampleDataJson.write(version.sampleData()))
                        .update();
            } else if (!state(previous).equals(state(version))) {
                updateOne("UPDATE " + table + " SET state = ?, content = ?, sample_data = ? WHERE " + owner
                                + " = ? AND number = ?",
                        version.state().name(), version.content(), SampleDataJson.write(version.sampleData()),
                        text(version.template()), version.number().value());
            }
        }
    }

    /** The row is locked, so anything but one row means the database is not in the state just read. */
    private void updateOne(String sql, Object... params) {
        int rows = jdbc.sql(sql).params(params).update();
        if (rows != 1) {
            throw new JdbcUpdateAffectedIncorrectNumberOfRowsException(sql, 1, rows);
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
        return versions.stream().map(JdbcTemplateRepository::state).toList();
    }

    private static List<Object> state(TemplateVersion version) {
        return List.of(version.reference(), version.state(), version.content(), version.sampleData());
    }

    private static String text(TemplateId id) {
        return id.value().toString();
    }

    private record LetterTemplateRow(String name, TemplateId letterhead, String referenceType) {}

    private record LetterheadRow(String name, LetterheadType type) {}
}
