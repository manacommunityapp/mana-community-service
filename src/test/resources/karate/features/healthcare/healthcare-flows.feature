@healthcare
Feature: Healthcare clinical followups, caregiver consents, referrals, and privacy guards

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Healthcare followups enforce office RBAC and allow patient-scoped reads
    * configure headers = null
    Given path '/healthcare/followups/pending'
    When method GET
    Then match [401, 403] contains responseStatus

    # Negative: resident cannot view community-wide clinical pending followups
    Given path '/healthcare/followups/pending'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/healthcare/followups/patient', resident.residentUserId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/healthcare/caregiver-consents/caregiver'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'
