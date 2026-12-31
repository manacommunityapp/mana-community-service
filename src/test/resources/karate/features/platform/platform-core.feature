@platform
Feature: Personal MyMana profile, addresses, data rights, and resource policies

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Personal MyMana endpoints work for authenticated resident and reject anonymous callers
    * configure headers = null
    Given path '/v1/me/profile'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/v1/me/profile'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.email == resident.residentEmail
    And match response.hasResidentialCommunity == true

    Given path '/v1/me/memberships'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.residentialCommunities == '#array'

    Given path '/v1/me/activity'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.counts == '#object'

  @smoke
  Scenario: Personal address book CRUD and validation
    # Negative: invalid pincode rejected
    Given path '/v1/me/addresses'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "label": "HOME",
        "addressType": "APARTMENT",
        "addressLine1": "Flat KT-901 Karate Residency",
        "city": "Hyderabad",
        "state": "Telangana",
        "pincode": "BAD",
        "isDefault": true
      }
      """
    When method POST
    Then status 400

    # Positive: create -> list -> set default -> delete
    Given path '/v1/me/addresses'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "label": "KARATE",
        "addressType": "APARTMENT",
        "addressLine1": "Flat KT-901 Karate Residency",
        "area": "Kondapur",
        "city": "Hyderabad",
        "state": "Telangana",
        "pincode": "500084",
        "isDefault": true
      }
      """
    When method POST
    Then status 201
    * def addrId = response.id

    Given path '/v1/me/addresses'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response[*].id contains addrId

    Given path '/v1/me/addresses', addrId, 'default'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method PUT
    Then status 200
    And match response.isDefault == true

    Given path '/v1/me/addresses', addrId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method DELETE
    Then match [200, 204] contains responseStatus

  @smoke
  Scenario: DPDP data rights and resource access policy RBAC checks
    Given path '/data-rights/my-requests'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/v1/resource-policies', 'COMMUNITY', communityId
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/v1/resource-policies', 'COMMUNITY', communityId
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
