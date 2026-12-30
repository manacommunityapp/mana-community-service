@ignore
Feature: Soft-delete a sport meta entry (sets active=false)
  # Requires: deleteId

  Background:
    * url baseUrl
    * def auth      = karate.get('callerToken') ? null : karate.callSingle('classpath:karate/features/auth/login.feature')
    * def token     = karate.get('callerToken') || auth.authToken
    * def xsrfToken = auth && auth.xsrfToken ? auth.xsrfToken : null
    * def hdrs      = { Authorization: '#("Bearer " + token)', 'X-Community-Id': '#(communityId + "")' }
    * if (xsrfToken) hdrs['X-XSRF-TOKEN'] = xsrfToken
    * configure headers = hdrs

  Scenario: DELETE /sports/meta/{id}
    Given path '/sports/meta/' + deleteId
    When method DELETE
    * match [200, 204, 404] contains responseStatus
    * print '  [delete-sport] status:', responseStatus, '| ID:', deleteId
