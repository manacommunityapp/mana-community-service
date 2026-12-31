@payments
Feature: Unified payment orders, checkout options, tenant isolation, and payment config RBAC

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Checkout options and personal payment timelines/disputes work while admin config is guarded
    * configure headers = null
    Given path '/payments/checkout-options'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/payments/checkout-options'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/payments/disputes/my'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    Given path '/payments/timeline/my'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 200

    # Negative: resident cannot read or mutate platform/community payment settings
    Given path '/admin/payment-config'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/community/payment-settings'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

    Given path '/community/payment-settings'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    Then match [200, 400, 404] contains responseStatus

  @smoke
  Scenario: Payment order creation enforces cross-community isolation and required reference validation
    # Negative: cross-community payment order rejected 403
    Given path '/payments/orders'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "communityId": 999999,
        "gateway": "CASHFREE",
        "referenceType": "MAINTENANCE_BILL",
        "referenceId": 1,
        "amount": 100.00,
        "currency": "INR"
      }
      """
    When method POST
    Then status 403

    # Negative: missing referenceType/referenceId rejected 400
    Given path '/payments/orders'
    And header Authorization = 'Bearer ' + resident.residentToken
    And header Content-Type = 'application/json'
    And request
      """
      {
        "communityId": #(communityId),
        "gateway": "CASHFREE",
        "amount": 100.00,
        "currency": "INR"
      }
      """
    When method POST
    Then status 400
