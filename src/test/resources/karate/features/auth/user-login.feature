@ignore
Feature: Devotee user login helper
  # Callers must set userEmail and userPassword before calling this feature.
  # Returns: authToken (Bearer token for the logged-in user)

  Scenario: Login as devotee user
    # Do not inherit the caller's standing headers (its sign-in): they would replace the ones set here
    * configure headers = null
    Given url baseUrl + '/auth/login'
    And header Content-Type = 'application/json'
    And request { identifier: '#(userEmail)', password: '#(userPassword)' }
    When method POST
    Then status 200
    And match response.token != null
    * def authToken = response.token
    # The server also answers with sign-in cookies. Karate would send them with every later request,
    # and the server then expects the browser's CSRF header. These tests use the Bearer token only.
    * configure cookies = null
