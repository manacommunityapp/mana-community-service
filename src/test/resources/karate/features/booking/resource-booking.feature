@booking
Feature: Amenity and Resource Booking catalog, personal bookings, and category RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Facilities and resource booking catalog respond and category creation enforces admin permission
    * configure headers = null
    Given path '/facilities'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/facilities'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/facilities/my-bookings'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/resource-booking/categories'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    # Negative: resident cannot create resource booking categories
    Given path '/resource-booking/categories'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { name: 'Karate Test Unauthorized Category' }
    When method POST
    Then status 403
