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
import java.util.Set;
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
 *
 * <p>All statements are prepared statements with bound parameters. Their texts are built once, because the table
 * prefix is fixed for the lifetime of the adapter; ADR-006 explains why there is no Spring Data repository.
 */
public final class JdbcTemplateRepository implements TemplateRepository {

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Statements letterTemplates;
    private final Statements letterheads;

    public JdbcTemplateRepository(DataSource dataSource, PlatformTransactionManager transactions, TablePrefix prefix) {
        this.jdbc = JdbcClient.create(dataSource);
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.letterTemplates = Statements.of(prefix.table("letter_template"), List.of("name", "letterhead_id",
                "reference_type"), prefix.table("letter_template_version"), "letter_template_id");
        this.letterheads = Statements.of(prefix.table("letterhead"), List.of("name", "type"),
                prefix.table("letterhead_version"), "letterhead_id");
    }

    @Override
    public Optional<LetterTemplate> letterTemplate(TemplateId id) {
        return loadLetterTemplate(id, letterTemplates.header(), letterTemplates.versions());
    }

    @Override
    public Optional<Letterhead> letterhead(TemplateId id) {
        return loadLetterhead(id, letterheads.header(), letterheads.versions());
    }

    @Override
    public ReplaceOutcome replace(LetterTemplate loaded, LetterTemplate changed) {
        requireSuccessor(loaded.id(), loaded.versions(), changed.id(), changed.versions());
        return transaction.execute(status -> {
            Optional<LetterTemplate> stored = loadLetterTemplate(loaded.id(), letterTemplates.lockedHeader(),
                    letterTemplates.lockedVersions());
            if (stored.isEmpty() || !sameState(stored.get(), loaded)) {
                return new ReplaceOutcome.Stale();
            }
            updateOne(letterTemplates.updateHeader(), changed.name(), text(changed.letterhead()),
                    changed.referenceType(), text(changed.id()));
            writeChangedVersions(letterTemplates, stored.get().versions(), changed.versions());
            return new ReplaceOutcome.Replaced();
        });
    }

    @Override
    public ReplaceOutcome replace(Letterhead loaded, Letterhead changed) {
        requireSuccessor(loaded.id(), loaded.versions(), changed.id(), changed.versions());
        return transaction.execute(status -> {
            Optional<Letterhead> stored = loadLetterhead(loaded.id(), letterheads.lockedHeader(),
                    letterheads.lockedVersions());
            if (stored.isEmpty() || !sameState(stored.get(), loaded)) {
                return new ReplaceOutcome.Stale();
            }
            updateOne(letterheads.updateHeader(), changed.name(), changed.type().name(), text(changed.id()));
            writeChangedVersions(letterheads, stored.get().versions(), changed.versions());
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

    /** A set, so that checking every loaded version stays linear in the number of versions. */
    private static Set<VersionNumber> numbers(List<TemplateVersion> versions) {
        return versions.stream().map(TemplateVersion::number).collect(Collectors.toUnmodifiableSet());
    }

    private Optional<LetterTemplate> loadLetterTemplate(TemplateId id, String header, String versions) {
        return jdbc.sql(header)
                .param(text(id))
                .query((row, number) -> new LetterTemplateRow(row.getString("name"),
                        new TemplateId(UUID.fromString(row.getString("letterhead_id"))),
                        row.getString("reference_type")))
                .optional()
                .map(found -> LetterTemplate.restore(id, found.name(), found.letterhead(), found.referenceType(),
                        versions(versions, id)));
    }

    private Optional<Letterhead> loadLetterhead(TemplateId id, String header, String versions) {
        return jdbc.sql(header)
                .param(text(id))
                .query((row, number) -> new LetterheadRow(row.getString("name"),
                        LetterheadType.valueOf(row.getString("type"))))
                .optional()
                .map(found -> Letterhead.restore(id, found.name(), found.type(), versions(versions, id)));
    }

    private List<TemplateVersion> versions(String sql, TemplateId id) {
        return jdbc.sql(sql)
                .param(text(id))
                .query((row, number) -> TemplateVersion.restore(id, new VersionNumber(row.getInt("number")),
                        TemplateVersionState.valueOf(row.getString("state")), row.getString("content"),
                        DataContextJson.read(row.getString("sample_data"))))
                .list();
    }

    /**
     * Inserts new versions and updates changed ones; an unchanged version, typically the history, is not written.
     * A publication touches at most two rows, so the statements are not batched.
     */
    private void writeChangedVersions(Statements statements, List<TemplateVersion> stored,
            List<TemplateVersion> changed) {
        Map<VersionNumber, TemplateVersion> before = stored.stream()
                .collect(Collectors.toMap(TemplateVersion::number, Function.identity()));
        for (TemplateVersion version : changed) {
            TemplateVersion previous = before.get(version.number());
            if (previous == null) {
                jdbc.sql(statements.insertVersion())
                        .params(text(version.template()), version.number().value(), version.state().name(),
                                version.content(), DataContextJson.write(version.sampleData()))
                        .update();
            } else if (!state(previous).equals(state(version))) {
                updateOne(statements.updateVersion(), version.state().name(), version.content(),
                        DataContextJson.write(version.sampleData()), text(version.template()),
                        version.number().value());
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

    /** The statements for one kind of template: its header table and its version table. */
    private record Statements(String header, String lockedHeader, String versions, String lockedVersions,
            String updateHeader, String insertVersion, String updateVersion) {

        private static final String LOCK = " FOR UPDATE";

        static Statements of(String templates, List<String> headerColumns, String versionTable, String owner) {
            String header = "SELECT " + String.join(", ", headerColumns) + " FROM " + templates + " WHERE id = ?";
            String versions = "SELECT number, state, content, sample_data FROM " + versionTable + " WHERE " + owner
                    + " = ? ORDER BY number";
            return new Statements(header, header + LOCK, versions, versions + LOCK,
                    "UPDATE " + templates + " SET " + String.join(" = ?, ", headerColumns) + " = ? WHERE id = ?",
                    "INSERT INTO " + versionTable + " (" + owner + ", number, state, content, sample_data)"
                            + " VALUES (?, ?, ?, ?, ?)",
                    "UPDATE " + versionTable + " SET state = ?, content = ?, sample_data = ?"
                            + " WHERE " + owner + " = ? AND number = ?");
        }
    }

    private record LetterTemplateRow(String name, TemplateId letterhead, String referenceType) {}

    private record LetterheadRow(String name, LetterheadType type) {}
}
