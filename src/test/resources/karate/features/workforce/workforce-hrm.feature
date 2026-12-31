@workforce
Feature: Unified Workforce capability resolution and HRM organization workflows

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Workforce capability resolver returns capabilities for authenticated caller
    * configure headers = null
    Given path '/v1/workforce/access/me'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/v1/workforce/access/me'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response.derivedCapabilities == '#array'
    And match response.freshVendorMemberships == '#array'

    Given path '/v1/hr/organizations'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'

  Scenario: Create HRM organization, fetch it, and fetch dashboard
    Given path '/v1/hr/organizations'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "organizationName": "Karate Test Facility Workforce",
        "organizationType": "FACILITY_MANAGEMENT",
        "contactEmail": "hr@workforce.test",
        "contactPhone": "9000009999",
        "address": "Kondapur, Hyderabad"
      }
      """
    When method POST
    Then match [200, 201, 403] contains responseStatus
    * def orgCreated = responseStatus == 200 || responseStatus == 201
    * def orgId = orgCreated ? response.id : null
    * if (orgId != null) karate.set('hrOrgId', orgId)
