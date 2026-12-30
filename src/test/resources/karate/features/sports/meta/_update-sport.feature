@ignore
Feature: Update a sport meta entry
  # Requires: updateId

  Background:
    * url baseUrl
    * def auth      = karate.get('callerToken') ? null : karate.callSingle('classpath:karate/features/auth/login.feature')
    * def token     = karate.get('callerToken') || auth.authToken
    * def xsrfToken = auth && auth.xsrfToken ? auth.xsrfToken : null
    * def hdrs      = { Authorization: '#("Bearer " + token)', 'Content-Type': 'application/json', 'X-Community-Id': '#(communityId + "")' }
    * if (xsrfToken) hdrs['X-XSRF-TOKEN'] = xsrfToken
    * configure headers = hdrs

  Scenario: PUT /sports/meta/{id}
    Given path '/sports/meta/' + updateId
    And request { name: 'Cricket Karate Test', icon: '🏏', iconUrl: null, active: true }
    When method PUT
    * match [200, 201] contains responseStatus
    * print '  [update-sport] status:', responseStatus, '| ID:', updateId
