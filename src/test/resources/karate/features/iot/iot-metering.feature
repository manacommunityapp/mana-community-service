@iot
Feature: IoT edge devices, prepaid smart meters, and heartbeat sweep RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Resident smart meter lookup works while IoT edge device management is admin-only
    * configure headers = null
    Given path '/meters/mine'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/meters/mine'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    # Negative: resident cannot inspect community IoT devices or trigger offline sweep
    Given path '/iot-edge/devices', communityId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/iot-edge/heartbeat/sweep'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method POST
    Then status 403

    Given path '/iot-edge/devices', adminAuth.adminCommunityId
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'
