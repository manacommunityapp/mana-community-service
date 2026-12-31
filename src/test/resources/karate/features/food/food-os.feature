@food
Feature: Food orders, pantry, grocery, meal plans, and stock RBAC verification

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Food grocery, pantry, meal plans, and personal order views work while vendor stock is guarded
    * configure headers = null
    Given path '/food/orders/mine'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/food/orders/mine'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/food/grocery/items'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/food/pantry/items'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/food/meal-plans'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    # Negative: resident cannot mutate vendor stock out-of-stock switches
    Given path '/food/stock/out-of-stock'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request { productId: 1 }
    When method POST
    Then status 403

    Given path '/food/stock/substitutes'
    And param vendorId = 1
    And param productId = 1
    And param productType = 'GROCERY'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then match [200, 403] contains responseStatus
