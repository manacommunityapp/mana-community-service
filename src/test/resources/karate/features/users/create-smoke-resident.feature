@ignore
Feature: Create or reuse a disposable resident account for Karate smoke & RBAC checks

  Background:
    * configure headers = null
    * url baseUrl

  Scenario: Provision smoke resident and return JWT + userId
    * def ts = java.lang.System.currentTimeMillis()
    * def uuid8 = java.util.UUID.randomUUID().toString().replaceAll('-', '').substring(0, 8).toUpperCase()
    * def rand = Math.floor(Math.random() * 900 + 100)
    * def residentEmail = ('smokeres_' + ts + '_' + uuid8 + '@smoke.test').toLowerCase()
    * def digits = ('' + ts + rand)
    * def residentPhone = '71' + digits.slice(-8)
    * def residentAadhar = '31' + digits.slice(-10)
    * def residentFlat = 'KT-' + uuid8
    * def residentBlock = 'KT-' + (rand % 100)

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
        "flatNo": "#(residentFlat)",
        "block": "#(residentBlock)",
        "consentToPrivacyNotice": true
      }
      """
    When method POST
    * configure cookies = null
    Then status 201
    And match response.token != null
    * def residentToken = response.token
    * def residentUserId = response.userId
