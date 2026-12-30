@ignore
Feature: Confirm a single event registration
  # Requires: confirmRegId

  Background:
    * url baseUrl
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * def token = auth.authToken
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })

  Scenario: PUT /events/registrations/{regId}/confirm
    Given path '/events/registrations/' + confirmRegId + '/confirm'
    When method PUT
    * match [200, 201, 204, 409] contains responseStatus
    * print '✅ Confirm registration status:', responseStatus
