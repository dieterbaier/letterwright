# Status: proposed (AI-assisted, awaiting review). Bridge to the tests:
# CheckDocumentReferenceServiceTest in the module usecases-service, one test per
# scenario, named after the scenario title. There the ports are replaced by
# fakes. The tests against a real database, including a save in progress that
# is not yet committed, come with the persistence (#6).
Feature: Check document reference
  A host with its own DMS cleans up orphaned PDFs itself (ADR-025). For each key
  of its storage it asks whether a saved letter refers to it. The query is bound
  to the key, not to the ID of a letter, because one letter can end up with
  several objects in the DMS. It is a system query: it does not depend on the
  authorization of a user, and it answers only "referenced" or "not
  referenced". A PDF counts as orphaned only if it is not referenced and older
  than a grace period the host chooses above its transaction timeout.

  Background:
    Given a letter is saved for customer 4711 with its PDF under key "dms/4711-1"

  Scenario: A key a letter refers to is referenced
    When the host asks for key "dms/4711-1"
    Then the key is referenced

  Scenario: A key no letter refers to is not referenced
    When the host asks for key "dms/4711-2"
    Then the key is not referenced

  Scenario: A logically deleted letter still refers to its PDF
    Given the letter is logically deleted
    When the host asks for key "dms/4711-1"
    Then the key is referenced

  Scenario: The answer does not depend on any authorization
    Given nobody may download or delete the letters for customer 4711
    When the host asks for key "dms/4711-1"
    Then the key is referenced
    And the host was not asked for an authorization

  Scenario: An error of the repository is never an answer
    Given the repository fails with a technical error
    When the host asks for key "dms/4711-1"
    Then the host receives the error and no answer
