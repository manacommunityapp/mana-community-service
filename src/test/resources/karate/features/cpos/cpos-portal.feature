@cpos
Feature: Community Property OS (CPOS) resident portfolio, NOCs, towers, and CRM leads

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: CPOS resident properties, NOCs, units, and tower summary respond for authenticated users
    * configure headers = null
    Given path '/cpos/properties/mine'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/cpos/properties/mine'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/cpos/nocs'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/cpos/towers/summary'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200

    Given path '/v1/cpos/crm/leads'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
