@ignore
Feature: Helper — fetch karate belts

  Scenario:
    # Do not inherit the caller's standing headers (its sign-in): they would replace the ones set here
    * configure headers = null
    * url baseUrl
    * def adminToken = karate.callSingle('classpath:karate/features/signup/login-flow.feature@admin').token
    Given path '/api/sports/karate/belts'
    And header Authorization = 'Bearer ' + adminToken
    When method GET
    Then status 200
    * def belts = response
