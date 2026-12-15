package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.Checksum;
import dieterbaier.letterwright.domain.model.Page;
import dieterbaier.letterwright.domain.model.PageRequest;
import dieterbaier.letterwright.domain.model.PdfSize;
import dieterbaier.letterwright.domain.model.letter.DocumentReference;
import dieterbaier.letterwright.domain.model.letter.Letter;
import dieterbaier.letterwright.domain.model.letter.LetterFromSnapshot;
import dieterbaier.letterwright.domain.model.letter.LetterId;
import dieterbaier.letterwright.domain.model.letter.LetterState;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotId;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import dieterbaier.letterwright.usecases.out.LetterRepository;
import dieterbaier.letterwright.usecases.out.SaveOutcome;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.JdbcUpdateAffectedIncorrectNumberOfRowsException;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Letters in the host's database (ADR-007, ADR-021, ADR-025, ADR-026).
 *
 * <p>{@link #save} consumes the snapshot and inserts the letter in one transaction, and only if the conditional
 * consumption changed the row: of two concurrent saves of the same snapshot, the second waits for the lock of the first
 * and then finds the snapshot consumed. What it reports then it reads with locks as well. A locking read sees the
 * committed letter even in a host transaction whose read view is older; a plain read could miss it there and report
 * the letter as removed. The unique snapshot ID of a letter secures the rule once more. If the locked row does not
 * exist, InnoDB under REPEATABLE READ locks the index gap around it until the host commits; a concurrent save into that
 * gap waits or, rarely, ends in a deadlock. Either way it is an exception, that is an uncertain outcome, never a wrong
 * one.
 *
 * <p>Business reference and document key are stored as text without a length limit and found through their
 * {@link SearchHash}; every query compares the full value too.
 *
 * <p>{@link #refersTo} reads without a lock on purpose: it is a plain query in whatever transaction the caller runs, so
 * it sees the letters saved but not yet committed in that transaction, and in an older read view it can miss a letter
 * committed since. The contract of the Java API therefore asks for a fresh read state before a removal (ADR-025).
 */
public final class JdbcLetterRepository implements LetterRepository {

    private static final String VISIBLE = "VISIBLE";
    private static final String LOGICALLY_DELETED = "LOGICALLY_DELETED";
    private static final String COLUMNS = "id, snapshot_id, reference_type, reference_id, letterhead_id,"
            + " letterhead_number, letter_template_id, letter_template_number, document_key, pdf_checksum, pdf_size,"
            + " created, state, deleted_at";
    private static final String SAME_REFERENCE = " WHERE reference_hash = ? AND reference_type = ? AND reference_id = ?"
            + " AND state = '" + VISIBLE + "'";

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final JdbcSnapshotStore snapshots;
    private final String byId;
    private final String bySnapshotLocked;
    private final String bySnapshot;
    private final String visiblePage;
    private final String visibleCount;
    private final String referring;
    private final String insert;
    private final String updateState;
    private final String delete;

    public JdbcLetterRepository(DataSource dataSource, PlatformTransactionManager transactions, TablePrefix prefix) {
        this.jdbc = JdbcClient.create(dataSource);
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.snapshots = new JdbcSnapshotStore(dataSource, prefix);
        String table = prefix.table("letter");
        String select = "SELECT " + COLUMNS + " FROM " + table;
        this.byId = select + " WHERE id = ?";
        this.bySnapshot = select + " WHERE snapshot_id = ?";
        this.bySnapshotLocked = bySnapshot + " FOR UPDATE";
        // The total comes with the page, so both stem from the same read and cannot contradict each other.
        this.visiblePage = "SELECT " + COLUMNS + ", COUNT(*) OVER () AS total FROM " + table + SAME_REFERENCE
                + " ORDER BY created DESC, id DESC LIMIT ? OFFSET ?";
        this.visibleCount = "SELECT COUNT(*) FROM " + table + SAME_REFERENCE;
        this.referring = "SELECT 1 FROM " + table + " WHERE document_key_hash = ? AND document_key = ?";
        this.insert = "INSERT INTO " + table + " (" + COLUMNS + ", reference_hash, document_key_hash)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.updateState = "UPDATE " + table + " SET state = ?, deleted_at = ? WHERE id = ?";
        this.delete = "DELETE FROM " + table + " WHERE id = ?";
    }

    @Override
    public Optional<Letter> load(LetterId id) {
        return jdbc.sql(byId).param(text(id.value())).query((row, number) -> restore(row)).optional();
    }

    @Override
    public Optional<Letter> forSnapshot(SnapshotId snapshot) {
        return jdbc.sql(bySnapshot).param(text(snapshot.value())).query((row, number) -> restore(row)).optional();
    }

    @Override
    public Page<Letter> visibleFor(BusinessReference reference, PageRequest request) {
        List<Row> rows = jdbc.sql(visiblePage)
                .params(SearchHash.of(reference.type(), reference.id()), reference.type(), reference.id(),
                        request.size(), request.offset())
                .query((row, number) -> new Row(restore(row), row.getLong("total")))
                .list();
        // A page past the end has no row that could carry the total.
        long total = rows.isEmpty() ? count(reference) : rows.getFirst().total();
        return new Page<>(rows.stream().map(Row::letter).toList(), total, request);
    }

    @Override
    public boolean refersTo(DocumentReference document) {
        return !jdbc.sql(referring)
                .params(SearchHash.of(document.value()), document.value())
                .query(Integer.class)
                .list()
                .isEmpty();
    }

    /** Only the state of a letter can change; everything else is fixed when it is saved (ADR-007). */
    @Override
    public void replace(Letter changed) {
        int rows = jdbc.sql(updateState)
                .params(state(changed.state()), deletedAt(changed.state()), text(changed.id().value()))
                .update();
        if (rows != 1) {
            throw new JdbcUpdateAffectedIncorrectNumberOfRowsException(updateState, 1, rows);
        }
    }

    @Override
    public void remove(LetterId id) {
        jdbc.sql(delete).param(text(id.value())).update();
    }

    @Override
    public SaveOutcome save(LetterFromSnapshot creation) {
        Letter letter = creation.letter();
        return transaction.execute(status -> {
            if (snapshots.consumeIfOpen(letter.snapshot())) {
                insert(letter);
                return new SaveOutcome.Saved();
            }
            Optional<Letter> existing = jdbc.sql(bySnapshotLocked)
                    .param(text(letter.snapshot().value()))
                    .query((row, number) -> restore(row))
                    .optional();
            if (existing.isPresent()) {
                return new SaveOutcome.SnapshotAlreadyConsumed(existing.get());
            }
            return snapshots.existsLocked(letter.snapshot())
                    ? new SaveOutcome.LetterRemoved()
                    : new SaveOutcome.SnapshotNoLongerExists();
        });
    }

    private void insert(Letter letter) {
        jdbc.sql(insert)
                .params(text(letter.id().value()), text(letter.snapshot().value()), letter.reference().type(),
                        letter.reference().id(), text(letter.letterhead().template().value()),
                        letter.letterhead().number().value(), text(letter.letterTemplate().template().value()),
                        letter.letterTemplate().number().value(), letter.document().value(),
                        letter.pdfChecksum().hex(), letter.pdfSize().bytes(), letter.created().toEpochMilli(),
                        state(letter.state()), deletedAt(letter.state()),
                        SearchHash.of(letter.reference().type(), letter.reference().id()),
                        SearchHash.of(letter.document().value()))
                .update();
    }

    private long count(BusinessReference reference) {
        return jdbc.sql(visibleCount)
                .params(SearchHash.of(reference.type(), reference.id()), reference.type(), reference.id())
                .query(Long.class)
                .single();
    }

    private static Letter restore(ResultSet row) throws SQLException {
        return Letter.restore(new LetterId(UUID.fromString(row.getString("id"))),
                new SnapshotId(UUID.fromString(row.getString("snapshot_id"))),
                new BusinessReference(row.getString("reference_type"), row.getString("reference_id")),
                version(row.getString("letterhead_id"), row.getInt("letterhead_number")),
                version(row.getString("letter_template_id"), row.getInt("letter_template_number")),
                new DocumentReference(row.getString("document_key")),
                new Checksum(row.getString("pdf_checksum")),
                new PdfSize(row.getInt("pdf_size")),
                Instant.ofEpochMilli(row.getLong("created")),
                state(row));
    }

    /** The check constraint guarantees that only a logically deleted letter has a deletion time. */
    private static LetterState state(ResultSet row) throws SQLException {
        String state = row.getString("state");
        return switch (state) {
            case VISIBLE -> new LetterState.Visible();
            case LOGICALLY_DELETED -> new LetterState.LogicallyDeleted(Instant.ofEpochMilli(row.getLong("deleted_at")));
            default -> throw new IllegalStateException("Unknown state of a stored letter: " + state);
        };
    }

    private static String state(LetterState state) {
        return switch (state) {
            case LetterState.Visible visible -> VISIBLE;
            case LetterState.LogicallyDeleted deleted -> LOGICALLY_DELETED;
        };
    }

    /** Only a logically deleted letter has a deletion time; the empty column is bound as a typed NULL. */
    private static Object deletedAt(LetterState state) {
        return switch (state) {
            case LetterState.Visible visible -> new SqlParameterValue(Types.BIGINT, null);
            case LetterState.LogicallyDeleted deleted -> deleted.at().toEpochMilli();
        };
    }

    private static VersionReference version(String template, int number) {
        return new VersionReference(new TemplateId(UUID.fromString(template)), new VersionNumber(number));
    }

    private static String text(UUID id) {
        return id.toString();
    }

    private record Row(Letter letter, long total) {}
}
