package dieterbaier.letterwright.spi;

/**
 * Optional storage for the PDFs of the letters in the host's DMS (ADR-025, ADR-026). A host that provides this
 * interface as a bean gets every new PDF only here; the library keeps the metadata, the SHA-256 checksum and the size.
 * Without a bean, the library stores the PDFs in its own database. There is one storage per installation: a host
 * decides at integration, before the first letter is saved.
 *
 * <p><b>Keys:</b> {@link #store} returns a key that identifies the stored PDF in the DMS. The library treats it as
 * opaque text, keeps it with the letter and passes it unchanged to {@link #load} and {@link #remove}. The key must stay
 * valid for as long as the PDF exists.
 *
 * <p><b>Streams:</b> The stream in the {@link StoreRequest} belongs to the library. The host reads it within
 * {@link #store} and does not keep it beyond the call; the library closes it afterwards. If {@link #store} returns a
 * key, the host has read the stream completely, and the library reports a key for a stream that was not read completely
 * as a contract violation. The stream cannot be skipped; {@code skip} with a positive count fails. The stream in {@link LoadResult.Found} belongs to the library from the moment
 * {@link #load} returns: the library reads it and closes it, also on errors. It reads at most the stored size plus one
 * byte and checks size and checksum before it delivers anything; a PDF that differs counts as changed and is not
 * delivered.
 *
 * <p><b>Outcomes and errors:</b> The methods declare no checked exceptions. “Missing” is a confirmed answer of the DMS
 * that there is no PDF for the key; a temporary failure, such as a timeout, is an exception and never “missing”. Every
 * exception is a technical error. On saving, the library persists no letter; a PDF the DMS has already stored stays
 * there without a letter referring to it, and the host cleans it up as an orphaned PDF. On downloading, the user gets an
 * error. On a hard deletion, the library rolls back and keeps the letter.
 */
public interface DocumentStorage {

    /**
     * Stores a PDF. The library calls this before it writes the letter, so the letter does not exist yet; the details
     * of the request let the host file the PDF with the letter it will belong to.
     *
     * @return the key under which the DMS keeps the PDF
     */
    DocumentKey store(StoreRequest request);

    /**
     * Loads a PDF.
     *
     * @return {@link LoadResult#found(java.io.InputStream)} with a stream of the bytes, or {@link LoadResult#missing()}
     *     if the DMS confirms that there is no PDF for the key
     */
    LoadResult load(DocumentKey key);

    /**
     * Removes a PDF after the library has removed its letter in a hard deletion. If the PDF is kept, the library rolls
     * back and keeps the letter as well.
     *
     * @return {@link RemoveResult#removed()}, {@link RemoveResult#notRemoved(String)} with a reason for the user, for
     *     example a retention lock, or {@link RemoveResult#missing()} if the DMS confirms that there is no PDF for the
     *     key
     */
    RemoveResult remove(DocumentKey key);
}
