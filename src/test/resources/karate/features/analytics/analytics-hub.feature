@analytics
Feature: Analytics hub, pilot community configuration, and RBAC enforcement

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Authenticated admin and resident can inspect Analytics Hub modules
    * configure headers = null
    Given path '/analytics/hub'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/analytics/hub'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response.data == '#array'

    Given path '/analytics/hub'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

  @smoke
  Scenario: Pilot config read succeeds for member and denies cross-community access
    Given path '/v1/communities', communityId, 'pilot-config'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response.enabledModules == '#array'

    # Cross-community read should return 403 unless caller is SUPER_ADMIN
    Given path '/v1/communities', 999999, 'pilot-config'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

  @smoke
  Scenario: Resident cannot access super-admin business revenue or pilot update endpoints
    Given path '/admin/business-revenue/summary'
    And param from = day(-30)
    And param to = day(0)
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/v1/communities', communityId, 'pilot-config'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { pilot: true, cohort: 'UNAUTHORIZED' }
    When method PUT
    Then status 403
