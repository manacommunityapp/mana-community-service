@ignore
Feature: Create a sports event for testing
  # Called by: sports/e2e/cricket-tournament-e2e.feature
  # Requires: sportId, categoryId (open singles), mixedCategoryId
  # Returns:  sportsEventId, sportsEventUuid

  Background:
    * url baseUrl
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * def token = auth.authToken
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })

  Scenario: POST /sports/events — create Cricket Karate Test event
    Given path '/sports/events'
    And request
      """
      {
        "name":                    "Cricket Karate Test Tournament 2026",
        "sportId":                 #(sportId),
        "communityId":             #(communityId),
        "eventDateStart":          "#(day(11))",
        "eventDateEnd":            "#(day(17))",
        "registrationDateStart":   "#(day(-5))",
        "registrationDateEnd":     "#(day(10))",
        "maxParticipants":         32,
        "format":                  "SINGLES",
        "tournamentType":          "KNOCKOUT",
        "categoryIds":             [#(categoryId)],
        "adminApprovalRequired":   false,
        "mandatoryMixedDoubles":   false,
        "description":             "Annual community cricket tournament — Karate automation test event",
        "contactName":             "Test Organiser",
        "contactNumber":           "9999900001",
        "contactEmail":            "organiser@sports.test",
        "minPlayers":              1,
        "maxPlayers":              1,
        "gender":                  "ALL"
      }
      """
    When method POST
    * match [200, 201] contains responseStatus
    And match response.id   != null
    And match response.name == 'Cricket Karate Test Tournament 2026'
    * def sportsEventId   = response.id
    # A new event is a draft; people can register once an administrator opens it
    * def opened = call read('classpath:karate/features/sports/events/update-event-status.feature') { sportsEventId: '#(sportsEventId)', newStatus: 'REGISTRATION_OPEN' }
    * configure cookies = null
    * def sportsEventUuid = response.uuid
    * print '✅ Sports event created — ID:', sportsEventId, '| UUID:', sportsEventUuid

    # ── POST /sports/events — create Mixed Doubles event (Badminton)
    Given path '/sports/meta'
    When method GET
    Then status 200
    * def badmintonList = karate.filter(response, function(s){ return s.name == 'Badminton Karate Test' })
    * def badmintonId   = badmintonList.length > 0 ? badmintonList[0].id : sportId

    Given path '/player-categories'
    When method GET
    Then status 200
    * def mixedList   = karate.filter(response, function(c){ return c.name == 'Mixed Doubles Karate Test Cricket' })
    * def mixedCatId  = mixedList.length > 0 ? mixedList[0].id : categoryId

    Given path '/sports/events'
    And header Content-Type   = 'application/json'
    And header X-Community-Id = communityId
    And request
      """
      {
        "name":                    "Badminton Mixed Doubles Karate Test 2026",
        "sportId":                 #(badmintonId),
        "communityId":             #(communityId),
        "eventDateStart":          "#(day(20))",
        "eventDateEnd":            "#(day(22))",
        "registrationDateStart":   "#(day(-5))",
        "registrationDateEnd":     "#(day(15))",
        "maxParticipants":         16,
        "format":                  "MIXED_DOUBLES",
        "tournamentType":          "ROUND_ROBIN",
        "categoryIds":             [#(mixedCatId)],
        "adminApprovalRequired":   true,
        "mandatoryMixedDoubles":   true,
        "description":             "Badminton mixed doubles — Karate automation test event",
        "minPlayers":              2,
        "maxPlayers":              2,
        "gender":                  "ALL"
      }
      """
    When method POST
    * match [200, 201] contains responseStatus
    And match response.id != null
    * def mixedDoublesEventId = response.id
    # A new event is a draft; people can register once an administrator opens it
    * def opened = call read('classpath:karate/features/sports/events/update-event-status.feature') { sportsEventId: '#(mixedDoublesEventId)', newStatus: 'REGISTRATION_OPEN' }
    * print '✅ Mixed doubles event created — ID:', mixedDoublesEventId
