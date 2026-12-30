@ignore
Feature: Update a player category
  # Requires: updateCatId

  Background:
    * url baseUrl
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * def token = auth.authToken
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })

  Scenario: PUT /player-categories/{id}
    Given path '/player-categories/' + updateCatId
    And request
      """
      {
        "name":         "Open Karate Test",
        "categoryType": "SINGLES",
        "description":  "Open singles — updated description",
        "minAge":       16,
        "maxAge":       99,
        "gender":       "ALL"
      }
      """
    When method PUT
    * match [200, 201] contains responseStatus
    * print '  [update-category] status:', responseStatus, '| ID:', updateCatId
