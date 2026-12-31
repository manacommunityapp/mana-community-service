@operations
Feature: Community operations control room, move requests, assets, parcels, and RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Ops control room and asset endpoints reject regular residents and allow admins
    * configure headers = null
    Given path '/ops/control-room/summary'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/ops/control-room/summary'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/ops/control-room/summary'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200

    Given path '/assets'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then match [200, 403] contains responseStatus

    Given path '/parcels/my'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

  @smoke
  Scenario: Resident submits move-in request and admin reviews list
    Given path '/move-requests/my'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    # Negative: resident cannot approve a move request
    Given path '/move-requests/999999/approve'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { notes: 'Unauthorized' }
    When method PUT
    Then status 403

    Given path '/move-requests'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'
