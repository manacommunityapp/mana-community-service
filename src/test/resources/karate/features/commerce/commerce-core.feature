@commerce
Feature: Unified Commerce products, orders, flash sales, and commission-rule RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Commerce catalog, personal orders, and active flash sales respond for authenticated callers
    * configure headers = null
    Given path '/commerce/orders/my'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/commerce/products'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/commerce/orders/my'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/commerce/flash-sales/active'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200
    And match response == '#array'

    # Negative: regular resident cannot view or alter commerce commission rules
    Given path '/v1/commerce/commission-rules'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403
