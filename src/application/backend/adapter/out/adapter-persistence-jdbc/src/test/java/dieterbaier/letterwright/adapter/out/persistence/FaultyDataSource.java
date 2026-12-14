package dieterbaier.letterwright.adapter.out.persistence;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;

/**
 * A data source whose n-th statement starting with a given SQL text fails, to check what a failure in the middle of a
 * replacement leaves behind, or that a failed query is reported and not taken as an answer. All other statements reach
 * the database.
 */
final class FaultyDataSource {

    enum Fault {
        /** The driver reports an error, for an update as for a query. */
        THROWS,
        /** The update runs nowhere and reports that it matched no row. */
        MATCHES_NO_ROW
    }

    private FaultyDataSource() {
    }

    static DataSource failing(DataSource target, String sqlStart, int occurrence, Fault fault) {
        AtomicInteger seen = new AtomicInteger();
        return proxy(DataSource.class, target, (method, args) -> {
            @Nullable Object result = invoke(target, method, args);
            return result instanceof Connection connection
                    ? connection(connection, sqlStart, occurrence, fault, seen) : result;
        });
    }

    private static Connection connection(Connection target, String sqlStart, int occurrence, Fault fault,
            AtomicInteger seen) {
        return proxy(Connection.class, target, (method, args) -> {
            @Nullable Object result = invoke(target, method, args);
            if (method.getName().equals("prepareStatement") && args[0] instanceof String sql
                    && sql.startsWith(sqlStart) && seen.incrementAndGet() == occurrence) {
                return failingStatement((PreparedStatement) result, fault);
            }
            return result;
        });
    }

    private static PreparedStatement failingStatement(PreparedStatement target, Fault fault) {
        return proxy(PreparedStatement.class, target, (method, args) -> {
            boolean update = method.getName().equals("executeUpdate");
            if (fault == Fault.THROWS && (update || method.getName().equals("executeQuery"))) {
                throw new SQLException("Injected failure");
            }
            return update ? 0 : invoke(target, method, args);
        });
    }

    private interface Call {
        @Nullable Object handle(Method method, Object[] args) throws Throwable;
    }

    private static <T> T proxy(Class<T> type, T target, Call call) {
        InvocationHandler handler = (proxy, method, args) -> call.handle(method, args == null ? new Object[0] : args);
        return type.cast(Proxy.newProxyInstance(FaultyDataSource.class.getClassLoader(), new Class<?>[] {type},
                handler));
    }

    private static @Nullable Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
