package dieterbaier.letterwright.api;

/**
 * Use case "check document reference" for a host that stores the PDFs in its own DMS through {@code DocumentStorage}
 * (ADR-025). The host cleans up orphaned PDFs itself and asks here, for each key of its storage, whether a saved letter
 * still refers to it.
 *
 * <p><b>Delivery status:</b> The starter exports this interface but does not yet provide an implementation as a bean.
 * That comes with the wiring of the use cases in the starter (issue #10).
 *
 * <p><b>When a PDF is orphaned:</b> only if this call answers {@code false} <em>and</em> the PDF is older than a grace
 * period that the host chooses above its transaction timeout. A save that is still in progress has stored its PDF
 * before its letter is committed; without the grace period, the host would remove the PDF of a letter that is being
 * saved.
 *
 * <p><b>Deciding on a removal:</b> check the age of the PDF first. Then call this operation with a database read state
 * established only after that, for example outside a running transaction of the host, and use the answer immediately
 * for this one removal and for nothing else. A transaction of the host that started earlier can keep a snapshot of the
 * database (for example under {@code REPEATABLE READ}) in which a letter committed in the meantime is not visible. Its
 * {@code false} would then be stale, and the host would remove the PDF of a saved letter.
 *
 * <p>The check is bound to the key, not to the ID of a letter: one letter can end up with several objects in the DMS,
 * for example when the host repeats a store call itself. Only the object whose key a letter refers to belongs to it.
 *
 * <p>This is a system query. It does not depend on the authorization or visibility of a user, and a logically deleted
 * letter still refers to its PDF.
 *
 * <p><b>Transaction:</b> Like every operation of the Java API, the call joins a running transaction and opens its own
 * only if none is running (Spring {@code REQUIRED}). Joining serves a host that asks about the letters its own
 * transaction has saved and not yet committed; it is not the read state for deciding on a removal (see above). An
 * exception from this call marks a running transaction for rollback.
 */
public interface CheckDocumentReference {

    /**
     * Whether a saved letter refers to the PDF under the key.
     *
     * @param documentKey the key the host's {@code DocumentStorage} returned when storing the PDF; not empty and not
     *     only whitespace, otherwise {@link IllegalArgumentException}
     * @return {@code true} if a saved letter refers to the key, also a logically deleted one. An error is an exception
     *     and never {@code false}, so that it cannot release a PDF for deletion
     */
    boolean isReferenced(String documentKey);
}
