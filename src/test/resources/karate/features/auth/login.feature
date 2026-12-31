@ignore
Feature: Admin login helper — call this from other features to obtain a Bearer token

  Scenario: Admin login
    # Do not inherit the caller's standing headers (its sign-in): they would replace the ones set here
    * configure headers = null
    Given url baseUrl + '/auth/login'
    And header Content-Type = 'application/json'
    And request { identifier: '#(adminIdentifier)', password: '#(adminPassword)' }
    When method POST
    Then status 200
    And match response.token != null
    * def authToken        = response.token
    * def refreshToken     = response.refreshToken
    * def adminCommunityId = response.communityId || communityId
    # The server also answers with sign-in cookies. Karate would send them with every later request,
    # and the server then expects the browser's CSRF header. These tests use the Bearer token only.
    * configure cookies = null
