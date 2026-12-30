@bulk-users
Feature: Create the devotee test accounts for Ganesh Mahotsav

  Background:
    * url baseUrl

  Scenario: Generate and register the devotees
    # The flows use devotee 1 and 2. Keep this small: the server limits
    # sign-ups and requests per address, so a large number can never pass.
    * def devoteeCount = 2
    * def buildUsers =
      """
      function() {
        var users = [];
        for (var i = 1; i <= devoteeCount; i++) {
          users.push({
            fullName:     'Devotee User ' + i,
            email:        'devotee' + i + '@ganesh2026.test',
            phone:        '90000' + ('00000' + i).slice(-5),
            aadharNumber: '1000000' + ('00000' + i).slice(-5),
            inviteCode:   inviteCode,
            dateOfBirth:  '199' + (i % 9 + 1) + '-0' + (i % 9 + 1) + '-15',
            gender:       (i % 2 === 0) ? 'FEMALE' : 'MALE',
            flatNo:       'KT-D' + i
          });
        }
        return users;
      }
      """
    * def users = buildUsers()

    # Call the single-user feature for each entry (sequential by default;
    # use runner-level parallel=N in KarateRunner for thread-level parallelism)
    * def results = karate.call('classpath:karate/features/users/create-single-user.feature', users)

    * assert results.length == devoteeCount
    * print '✅ Created', results.length, 'devotee accounts'

    # Expose the first user's credentials for downstream scenarios
    * def devotee1Email    = users[0].email
    * def devotee1Password = 'Test@1234'

  Scenario: Verify the users exist via login check
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * configure cookies = null
    * def token = auth.authToken
    # Sanity: check the recently-created user can log in
    Given url baseUrl + '/auth/login'
    And header Content-Type = 'application/json'
    And request { identifier: 'devotee1@ganesh2026.test', password: 'Test@1234' }
    When method POST
    * configure cookies = null
    Then status 200
    And match response.token != null
    * print '✅ Devotee1 login verified'
