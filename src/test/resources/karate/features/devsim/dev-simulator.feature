@devsim @dev-simulator
Feature: Non-prod Dev E2E Simulator harness (switches, wallet topup, ANPR, wearables, Fresh seed)

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  Scenario: Simulator status, wallet topup, wearable sync, and ANPR gate event work on dev profile
    Given path '/dev/simulator/status'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.active == true
    And match response.mode == 'DEV_SIMULATOR'

    Given path '/dev/simulator/wallet/topup'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { amount: 250.00, note: 'Karate Test Dev Topup' }
    When method POST
    Then status 200
    And match response.balanceAfter == '#number'

    Given path '/dev/simulator/wearables/sync'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { provider: 'FITBIT', metricType: 'HEART_RATE', value: 74, unit: 'bpm' }
    When method POST
    Then status 200
    And match response.ingestedCount == 1

    # Negative: resident cannot trigger ANPR simulator or Fresh pilot seeding
    Given path '/dev/simulator/anpr/plate-event'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { communityId: #(communityId), gateId: 'GATE_MAIN_IN', direction: 'ENTRY', plateNumber: 'TS09DEV999' }
    When method POST
    Then status 403

    Given path '/dev/simulator/anpr/plate-event'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    And header Content-Type = 'application/json'
    And request { communityId: #(communityId), gateId: 'GATE_MAIN_IN', direction: 'ENTRY', plateNumber: 'TS09DEV999' }
    When method POST
    Then status 200

    Given path '/dev/simulator/fresh/seed-test-city'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    And header Content-Type = 'application/json'
    And request { code: 'CHANDA_NAGAR_DEV', name: 'Chanda Nagar (Dev Pilot)', state: 'Telangana' }
    When method POST
    Then match [200, 201] contains responseStatus
