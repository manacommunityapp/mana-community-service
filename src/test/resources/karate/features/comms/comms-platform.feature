@comms
Feature: Unified communication conversations, messages, saved notes, and admin guards

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Resident can list conversations, access saved notes, and is blocked from admin overview
    Given path '/comm/conversations'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.data == '#array'

    Given path '/comm/conversations/saved-notes'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method POST
    Then status 200
    And match response.data.id != null

    # Negative: non-admin rejected from admin communication console
    Given path '/admin/communication/overview'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/admin/communication/overview'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200

  Scenario: Resident creates group channel, sends message, edits, verifies, and deletes message
    Given path '/comm/conversations'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "type": "GROUP",
        "scope": "SINGLE_COMMUNITY",
        "title": "Karate Test Comms Group",
        "description": "Disposable Karate verification channel",
        "communityId": #(communityId),
        "broadcastOnly": false,
        "isEncrypted": false
      }
      """
    When method POST
    Then status 200
    * def convId = response.data.id

    Given path '/comm/conversations', convId, 'messages'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "messageType": "TEXT",
        "content": "Karate Test Hello Comms"
      }
      """
    When method POST
    Then status 200
    * def msgId = response.data.id

    Given path '/comm/conversations', convId, 'messages', msgId
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { content: 'Karate Test Edited Comms' }
    When method PATCH
    Then status 200
    And match response.data.content == 'Karate Test Edited Comms'

    Given path '/comm/conversations', convId, 'messages', msgId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method DELETE
    Then status 200
