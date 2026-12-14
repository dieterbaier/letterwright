package dieterbaier.letterwright.adapter.out.persistence;

import dieterbaier.letterwright.domain.model.BusinessReference;
import dieterbaier.letterwright.domain.model.UserId;
import dieterbaier.letterwright.domain.model.snapshot.Snapshot;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotId;
import dieterbaier.letterwright.domain.model.snapshot.SnapshotState;
import dieterbaier.letterwright.domain.model.template.TemplateId;
import dieterbaier.letterwright.domain.model.template.VersionNumber;
import dieterbaier.letterwright.domain.model.template.VersionReference;
import dieterbaier.letterwright.usecases.out.SnapshotStore;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Snapshots of a preview in the host's database (ADR-007, ADR-021).
 *
 * <p>Every operation is one statement, so it needs no transaction of its own and joins the host's if one is running.
 * {@link #deleteIfOpen} and {@link #consumeIfOpen} check the state in the same statement that changes the row. A locking
 * statement waits for a concurrent one on the same row and then evaluates its condition against the committed result,
 * on PostgreSQL as on MariaDB; a check read beforehand could not see a consumption that commits in between.
 *
 * <p>The expiry is stored in epoch milliseconds, so a finer part of it is cut off (ADR-006).
 */
public final class JdbcSnapshotStore implements SnapshotStore {

    private static final String OPEN = "OPEN";
    private static final String CONSUMED = "CONSUMED";

    private final JdbcClient jdbc;
    private final String insert;
    private final String select;
    private final String deleteIfOpen;
    private final String consumeIfOpen;
    private final String existsLocked;

    public JdbcSnapshotStore(DataSource dataSource, TablePrefix prefix) {
        this.jdbc = JdbcClient.create(dataSource);
        String table = prefix.table("snapshot");
        this.insert = "INSERT INTO " + table + " (id, user_id, reference_type, reference_id, letterhead_id,"
                + " letterhead_number, letter_template_id, letter_template_number, state, data_context, expiry)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        this.select = "SELECT user_id, reference_type, reference_id, letterhead_id, letterhead_number,"
                + " letter_template_id, letter_template_number, state, data_context, expiry FROM " + table
                + " WHERE id = ?";
        this.deleteIfOpen = "DELETE FROM " + table + " WHERE id = ? AND state = '" + OPEN + "'";
        this.consumeIfOpen = "UPDATE " + table + " SET state = '" + CONSUMED + "', data_context = NULL"
                + " WHERE id = ? AND state = '" + OPEN + "'";
        this.existsLocked = "SELECT 1 FROM " + table + " WHERE id = ? FOR UPDATE";
    }

    @Override
    public void save(Snapshot snapshot) {
        jdbc.sql(insert)
                .params(text(snapshot.id()), snapshot.user().value(), snapshot.reference().type(),
                        snapshot.reference().id(), text(snapshot.letterhead().template()),
                        snapshot.letterhead().number().value(), text(snapshot.letterTemplate().template()),
                        snapshot.letterTemplate().number().value(), state(snapshot.state()),
                        dataContext(snapshot.state()), snapshot.expiry().toEpochMilli())
                .update();
    }

    @Override
    public Optional<Snapshot> load(SnapshotId id) {
        return jdbc.sql(select)
                .param(text(id))
                .query((row, number) -> restore(id, row))
                .optional();
    }

    @Override
    public void deleteIfOpen(SnapshotId id) {
        jdbc.sql(deleteIfOpen).param(text(id)).update();
    }

    /**
     * Marks the snapshot consumed and removes its data context, only if it is still open (ADR-021). Meant for the letter
     * repository, which calls it in the transaction that saves the letter and saves the letter only if this returns
     * {@code true}.
     */
    boolean consumeIfOpen(SnapshotId id) {
        return jdbc.sql(consumeIfOpen).param(text(id)).update() == 1;
    }

    /**
     * Whether the snapshot is stored, read with a lock. Meant for the letter repository after a consumption failed: a
     * locking read sees the committed state even in a host transaction with an older read view.
     */
    boolean existsLocked(SnapshotId id) {
        return jdbc.sql(existsLocked).param(text(id)).query(Integer.class).optional().isPresent();
    }

    private static Snapshot restore(SnapshotId id, ResultSet row) throws SQLException {
        return Snapshot.restore(id,
                new UserId(row.getString("user_id")),
                new BusinessReference(row.getString("reference_type"), row.getString("reference_id")),
                version(row.getString("letterhead_id"), row.getInt("letterhead_number")),
                version(row.getString("letter_template_id"), row.getInt("letter_template_number")),
                state(row),
                Instant.ofEpochMilli(row.getLong("expiry")));
    }

    /** The check constraint guarantees that an open snapshot has a data context and a consumed one has none. */
    private static SnapshotState state(ResultSet row) throws SQLException {
        String state = row.getString("state");
        return switch (state) {
            case OPEN -> new SnapshotState.Open(DataContextJson.read(row.getString("data_context")));
            case CONSUMED -> new SnapshotState.Consumed();
            default -> throw new IllegalStateException("Unknown state of a stored snapshot: " + state);
        };
    }

    private static String state(SnapshotState state) {
        return switch (state) {
            case SnapshotState.Open open -> OPEN;
            case SnapshotState.Consumed consumed -> CONSUMED;
        };
    }

    /**
     * Only a consumed snapshot has no data context. The empty column is bound as a typed NULL, so that both databases
     * accept it for their text column.
     */
    private static Object dataContext(SnapshotState state) {
        return switch (state) {
            case SnapshotState.Open open -> DataContextJson.write(open.dataContext());
            case SnapshotState.Consumed consumed -> new SqlParameterValue(Types.VARCHAR, null);
        };
    }

    private static VersionReference version(String template, int number) {
        return new VersionReference(new TemplateId(UUID.fromString(template)), new VersionNumber(number));
    }

    private static String text(SnapshotId id) {
        return id.value().toString();
    }

    private static String text(TemplateId id) {
        return id.value().toString();
    }
}
