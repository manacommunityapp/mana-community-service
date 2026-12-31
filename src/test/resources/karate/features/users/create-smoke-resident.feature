@ignore
Feature: Create or reuse a disposable resident account for Karate smoke & RBAC checks

  Background:
    * configure headers = null
    * url baseUrl

  Scenario: Provision smoke resident and return JWT + userId
    * def ts = java.lang.System.currentTimeMillis()
    * def rand = Math.floor(Math.random() * 900 + 100)
    * def residentEmail = 'smokeres_' + ts + '_' + rand + '@smoke.test'
    * def digits = ('' + ts + rand)
    * def residentPhone = '71' + digits.slice(-8)
    * def residentAadhar = '31' + digits.slice(-10)

    Given path '/auth/register'
    And header Content-Type = 'application/json'
    And request
      """
      {
        "fullName": "Smoke Test Resident",
        "email": "#(residentEmail)",
        "phone": "#(residentPhone)",
        "password": "Test@1234",
        "aadharNumber": "#(residentAadhar)",
        "inviteCode": "#(inviteCode)",
        "dateOfBirth": "1994-05-12",
        "gender": "MALE",
        "flatNo": "KT-901",
        "block": "KT",
        "consentToPrivacyNotice": true
      }
      """
    When method POST
    * configure cookies = null
    Then status 201
    And match response.token != null
    * def residentToken = response.token
    * def residentUserId = response.userId
