# Status: proposed (AI-assisted, awaiting review). Bridge to the tests:
# ApiCheckDocumentReferenceTest in the module adapter-api, one test per
# scenario, named after the scenario title. There the use case is a fake; its
# rules are checked by check-document-reference.feature. The transaction manager
# is a real AbstractPlatformTransactionManager without a database.
Feature: Check document reference via the Java API
  A host with its own DMS asks through the Java API whether a saved letter
  refers to a key of its storage (ADR-025). Like every operation of the Java API,
  the call joins the host's transaction (ADR-023), so that the host also sees
  the letters it has saved in it. For a removal, that is not the right read
  state: the host checks the age of the PDF first and then asks with a read
  state established after that, for example outside its own running
  transaction. An older snapshot does not see a letter committed in the
  meantime. That case needs a real database and is checked with the
  persistence (#6).

  Scenario Outline: The host receives the answer of the use case
    Given the use case answers for key "dms/4711-1": <answer>
    When the host asks via the API for key "dms/4711-1"
    Then it receives <answer>

    Examples:
      | answer         |
      | referenced     |
      | not referenced |

  Scenario: The query joins the host's transaction
    Given the host has opened a transaction
    When the host asks via the API for key "dms/4711-1"
    Then the query runs in the host's transaction
    And no further transaction was opened

  Scenario: Without a host transaction, the query opens its own
    When the host asks via the API for key "dms/4711-1" without a transaction of its own
    Then the query ran in a transaction of its own, which was committed

  Scenario: A technical error is never an answer and rolls back the host's transaction
    Given the host has opened a transaction
    And the use case fails with a technical error
    When the host asks via the API for key "dms/4711-1"
    Then the host receives the error and no answer
    And the host's transaction can only be rolled back

  Scenario: An empty key is a caller error
    Given the host has opened a transaction
    When the host asks via the API for an empty key
    Then the host receives a caller error
    And the use case was not invoked
    And the host's transaction can only be rolled back
