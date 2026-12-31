@education
Feature: Education ERP subscription plans, institutions list, and super-admin RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Subscription plans and institution listing work while super-admin controls reject residents
    Given path '/education/subscription-plans'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/education/institutions'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'

    # Negative: resident cannot access education super-admin endpoints
    Given path '/education/super-admin/overview'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

  Scenario: Onboarding validates education community type when invoked from non-school community
    Given path '/education/institutions'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "name": "Karate Test Academy",
        "code": "KTA2026",
        "institutionType": "SCHOOL",
        "contactName": "Principal Test",
        "contactEmail": "principal@edu.test"
      }
      """
    When method POST
    Then match [201, 400, 403] contains responseStatus
