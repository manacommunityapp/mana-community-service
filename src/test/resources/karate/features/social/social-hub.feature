@social
Feature: Social Hub circles, bootstrap, invitations, and legacy social groups

  Background:
    * url baseUrl
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Social hub bootstrap, circles discovery, and invitations enforce authentication
    * configure headers = null
    Given path '/v1/social/hub/bootstrap'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/v1/social/hub/bootstrap'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then match [200, 403] contains responseStatus

    Given path '/v1/social/circles'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then match [200, 403] contains responseStatus

    Given path '/v1/social/me/circles'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then match [200, 403] contains responseStatus

    Given path '/v1/social/invitations'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then match [200, 403] contains responseStatus
