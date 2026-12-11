package dieterbaier.letterwright.adapter.out.persistence;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.sql.DataSource;
import liquibase.Scope;
import liquibase.changelog.ChangeLogParameters;
import liquibase.command.CommandScope;
import liquibase.command.core.UpdateCommandStep;
import liquibase.command.core.helpers.DatabaseChangelogCommandStep;
import liquibase.command.core.helpers.DbUrlConnectionArgumentsCommandStep;
import liquibase.database.DatabaseFactory;
import liquibase.database.jvm.JdbcConnection;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.JdbcDatabaseContainer;
import org.testcontainers.mariadb.MariaDBContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * A database of the test matrix (ADR-006): PostgreSQL and MariaDB in Testcontainers, each started once per test run
 * and migrated with the changelog of the library. Each database name gets its own schema, so that a prefix test does
 * not share the Liquibase history with the default one.
 */
record Database(String engine, String name, DataSource dataSource, DataSourceTransactionManager transactions) {

    static final String CHANGELOG = "dieterbaier/letterwright/db/changelog.xml";

    private static final Map<String, JdbcDatabaseContainer<?>> CONTAINERS = new ConcurrentHashMap<>();
    private static final Map<String, Database> MIGRATED = new ConcurrentHashMap<>();

    /** The matrix with the default prefix, for {@code @MethodSource}. */
    static Stream<Database> all() {
        return Stream.of(postgres("letterwright", TablePrefix.DEFAULT), mariadb("letterwright", TablePrefix.DEFAULT));
    }

    static List<Database> withPrefix(String name, TablePrefix prefix) {
        return List.of(postgres(name, prefix), mariadb(name, prefix));
    }

    static Database postgres(String name, TablePrefix prefix) {
        return migrated("PostgreSQL", name, prefix, () -> new PostgreSQLContainer("postgres:17-alpine"));
    }

    static Database mariadb(String name, TablePrefix prefix) {
        return migrated("MariaDB", name, prefix, () -> new MariaDBContainer("mariadb:11.4").withUsername("root"));
    }

    JdbcClient jdbc() {
        return JdbcClient.create(dataSource);
    }

    @Override
    public String toString() {
        return engine;
    }

    private static Database migrated(String engine, String name, TablePrefix prefix,
            Supplier<JdbcDatabaseContainer<?>> container) {
        return MIGRATED.computeIfAbsent(engine + "/" + name, key -> {
            JdbcDatabaseContainer<?> running = CONTAINERS.computeIfAbsent(engine, started -> {
                JdbcDatabaseContainer<?> created = container.get();
                created.start();
                return created;
            });
            String url = createDatabase(running, name);
            DriverManagerDataSource dataSource = new DriverManagerDataSource(url, running.getUsername(),
                    running.getPassword());
            migrate(dataSource, prefix);
            return new Database(engine, name, dataSource, new DataSourceTransactionManager(dataSource));
        });
    }

    private static String createDatabase(JdbcDatabaseContainer<?> container, String name) {
        if (name.equals(container.getDatabaseName())) {
            return container.getJdbcUrl();
        }
        try (Connection connection = container.createConnection("")) {
            connection.createStatement().execute("CREATE DATABASE " + name);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return container.getJdbcUrl().replace("/" + container.getDatabaseName(), "/" + name);
    }

    private static void migrate(DataSource dataSource, TablePrefix prefix) {
        try (Connection connection = dataSource.getConnection()) {
            var database = DatabaseFactory.getInstance()
                    .findCorrectDatabaseImplementation(new JdbcConnection(connection));
            ChangeLogParameters parameters = new ChangeLogParameters(database);
            parameters.set("letterwright.table-prefix", prefix.value());
            Scope.child(Map.of(), () -> new CommandScope(UpdateCommandStep.COMMAND_NAME)
                    .addArgumentValue(DbUrlConnectionArgumentsCommandStep.DATABASE_ARG, database)
                    .addArgumentValue(UpdateCommandStep.CHANGELOG_FILE_ARG, CHANGELOG)
                    .addArgumentValue(DatabaseChangelogCommandStep.CHANGELOG_PARAMETERS, parameters)
                    .execute());
        } catch (Exception e) {
            throw new IllegalStateException("Migration failed", e);
        }
    }
}
