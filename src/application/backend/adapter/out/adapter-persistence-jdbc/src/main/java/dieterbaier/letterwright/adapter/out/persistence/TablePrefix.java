package dieterbaier.letterwright.adapter.out.persistence;

import java.util.regex.Pattern;

/**
 * The prefix of all tables and constraints of the library, so that they do not clash with the host's (ADR-006). It
 * becomes part of SQL statements, so only lower-case letters, digits and underscores are allowed.
 *
 * @param value starts with a letter, at most 16 characters
 */
public record TablePrefix(String value) {

    // Before DEFAULT: static fields are initialised in order, and DEFAULT already needs the pattern.
    private static final Pattern ALLOWED = Pattern.compile("[a-z][a-z0-9_]{0,15}");

    /** The prefix the changelog uses unless the host sets {@code letterwright.table-prefix}. */
    public static final TablePrefix DEFAULT = new TablePrefix("lw_");

    public TablePrefix {
        if (value == null || !ALLOWED.matcher(value).matches()) {
            throw new IllegalArgumentException("The table prefix must start with a lower-case letter and consist of at"
                    + " most 16 lower-case letters, digits and underscores, but is " + value);
        }
    }

    String table(String name) {
        return value + name;
    }
}
