# Status: proposed (AI-assisted, awaiting review). Bridge to the tests: one test
# per scenario, named after the scenario title. The first scenario is checked by
# LetterwrightAutoConfigurationTest in the module spring-boot-starter, the others
# by HostDocumentStoreTest in the module adapter-host against a DMS in memory.
# That a changed PDF is not delivered is specified in download-letter.feature;
# here only the path through the host's storage is shown. An example storage that
# compiles against the SPI alone is proven in host-contract-test.
Feature: Document storage of the host
  A host with its own DMS provides the optional interface DocumentStorage. The
  library then stores every new PDF only there and keeps the metadata, the
  checksum and the size itself (ADR-025). The PDFs pass as streams: the host
  reads the stream to store within the call, and the library reads and closes
  the stream it loads (ADR-026).

  Scenario: With a document storage of the host, the PDFs are stored only there
    Given the host provides a document storage
    When the library is started
    Then the document storage of the host is the only document store

  Scenario: The host files the PDF with the letter it will belong to
    When the library stores the PDF of a new letter for customer 4711
    Then the host receives the PDF with its size, the ID of the letter, the business reference, the letter template and the time of creation
    And the key returned by the host becomes the document reference of the letter

  Scenario: A key for a PDF the host has not read completely is a contract violation
    Given the host returns a key after reading only part of the PDF
    When the library stores the PDF of a new letter
    Then the host has violated its contract

  Scenario: The host cannot read the PDF after storing has ended
    Given the host keeps the stream of the PDF
    When the library has stored the PDF
    Then every later read of the host fails

  Scenario: The removal outcomes of the host are kept
    When the library removes a PDF and the host answers removed, not removed with a reason, or missing
    Then the library receives the same outcome, with the reason for the user

  Scenario: A storage that delivers more bytes yields a changed PDF and the stream is closed
    Given the host delivers the stored PDF followed by one more byte
    When the library loads and checks the PDF
    Then the PDF counts as changed
    And the stream of the host is closed
