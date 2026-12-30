@ignore
Feature: Update a player category
  # Requires: updateCatId

  Background:
    * url baseUrl
    * def auth      = karate.get('callerToken') ? null : karate.callSingle('classpath:karate/features/auth/login.feature')
    * def token     = karate.get('callerToken') || auth.authToken
    * def xsrfToken = auth && auth.xsrfToken ? auth.xsrfToken : null
    * def hdrs      = { Authorization: '#("Bearer " + token)', 'Content-Type': 'application/json', 'X-Community-Id': '#(communityId + "")' }
    * if (xsrfToken) hdrs['X-XSRF-TOKEN'] = xsrfToken
    * configure headers = hdrs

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
        "gender":       "MALE"
      }
      """
    When method PUT
    * match [200, 201] contains responseStatus
    * print '  [update-category] status:', responseStatus, '| ID:', updateCatId
