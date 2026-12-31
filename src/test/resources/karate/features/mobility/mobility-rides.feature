@mobility
Feature: Mobility service zones, ride history, carpool offers, and ops RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Mobility passenger endpoints work while driver-ops analytics requires admin
    * configure headers = null
    Given path '/mobility/trips/history'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/mobility/service-zones'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/mobility/trips/history'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/mobility/carpool/offers'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    # Negative: resident denied mobility ops analytics
    Given path '/mobility/ops/analytics'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/mobility/ops/analytics'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
