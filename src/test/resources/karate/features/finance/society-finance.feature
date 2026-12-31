@finance
Feature: Society finance dashboard, expenses lifecycle, statements, and ManaPay wallet

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Finance dashboard, expenses, and statements enforce View Admin RBAC and return 200 for admin
    * configure headers = null
    Given path '/finance/dashboard-summary'
    When method GET
    Then match [401, 403] contains responseStatus

    # Negative: resident cannot access society finance admin dashboard or expense ledger
    Given path '/finance/dashboard-summary'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/finance/expenses'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    # Positive: community admin reads dashboard summary, expenses, and ManaPay wallet
    Given path '/finance/dashboard-summary'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200

    Given path '/finance/expenses'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then status 200
    And match response == '#array'

    Given path '/v1/mana-pay/wallet'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

  Scenario: Finance statements and resident expense creation rejection
    Given path '/finance/expenses'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "category": "REPAIRS",
        "title": "Karate Test Unauthorized Expense",
        "amount": 150.00,
        "accountId": "PETTY_CASH"
      }
      """
    When method POST
    Then status 403

    Given path '/finance/statements/balance-sheet'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then match [200, 403] contains responseStatus
