@ignore
Feature: Admin confirms a pending sports registration
  # Called by: sports/e2e/cricket-tournament-e2e.feature
  # Requires: confirmSportsRegId

  Background:
    * url baseUrl
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * def token = auth.authToken
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })

  Scenario: PUT /sports/registrations/{id}/confirm — confirm registration
    Given path '/sports/registrations/' + confirmSportsRegId + '/confirm'
    When method PUT
    * match [200, 201, 204, 409] contains responseStatus
    * print '✅ Confirm registration', confirmSportsRegId, '→ status:', responseStatus
