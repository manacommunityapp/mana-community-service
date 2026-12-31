@homeservices
Feature: Home Services marketplace categories, providers, InstaHelp, and booking RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Home services categories, providers, personal bookings, and admin-list guard
    Given path '/home-services/categories'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/home-services/providers'
    And param communityId = communityId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/home-services/bookings/my'
    And param communityId = communityId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/v1/insta-help/bookings/my'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    # Negative: resident cannot list all community bookings
    Given path '/home-services/bookings'
    And param communityId = communityId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/home-services/bookings'
    And param communityId = communityId
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'
