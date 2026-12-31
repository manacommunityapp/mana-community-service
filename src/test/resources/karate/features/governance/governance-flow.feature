@governance
Feature: Community governance stats, bylaws, meetings, proposals, and RBAC guards

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Governance stats, bylaws, meetings, and proposals read + resident write RBAC
    Given path '/governance/stats'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.upcomingMeetings == '#number'

    Given path '/governance/bylaws'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200

    # Negative: resident cannot create official governance meetings or update bylaws
    Given path '/governance/meetings'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "type": "EGM",
        "title": "Unauthorized Karate Test Meeting",
        "meetingDate": "#(day(7))"
      }
      """
    When method POST
    Then status 403

    Given path '/governance/bylaws'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { defaultQuorumPct: 10 }
    When method PUT
    Then status 403

  @smoke
  Scenario: Admin creates governance meeting, resident RSVPs and submits + supports proposal once
    Given path '/governance/meetings'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "type": "AGM",
        "title": "Karate Test Annual General Meeting",
        "description": "Automated Karate smoke verification meeting",
        "meetingDate": "#(day(10))",
        "venue": "Clubhouse Hall A",
        "quorumRequired": 10
      }
      """
    When method POST
    Then status 200
    * def meetingId = response.id

    Given path '/governance/meetings', meetingId, 'rsvp'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { mode: 'PHYSICAL' }
    When method POST
    Then status 200
    And match response.success == true

    Given path '/governance/proposals'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "title": "Karate Test Solar Rooftop Proposal",
        "description": "Install solar panels on clubhouse roof",
        "category": "INFRASTRUCTURE"
      }
      """
    When method POST
    Then status 200
    * def proposalId = response.id

    Given path '/governance/proposals', proposalId, 'support'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method POST
    Then status 200
    And match response.hasUserSupported == true

    # Negative: duplicate proposal support must return 409 Conflict
    Given path '/governance/proposals', proposalId, 'support'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method POST
    Then status 409
