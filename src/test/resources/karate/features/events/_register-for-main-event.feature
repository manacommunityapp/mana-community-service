@ignore
Feature: Register the signed-in person for a community event
  # The server takes a pooja booking only from someone registered for the main event.
  # Requires: mainEventId, regToken (Bearer token of the person who registers)

  Scenario: POST /events/{id}/register
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + regToken, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })
    Given url baseUrl + '/events/' + mainEventId + '/register'
    And request {}
    When method POST
    * match [200, 201, 409] contains responseStatus
