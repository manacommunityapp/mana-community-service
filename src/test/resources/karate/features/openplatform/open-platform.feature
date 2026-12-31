@openplatform
Feature: Open Platform public explore discovery and admin funnel security

  Background:
    * url baseUrl
    * def adminAuth = callonce read('classpath:karate/features/auth/login.feature')
    * def resident = callonce read('classpath:karate/features/users/create-smoke-resident.feature')

  @smoke
  Scenario: Public explore listings, categories, and sitemap work without authentication
    Given path '/public/v1/explore'
    When method GET
    Then status 200
    And match response.results == '#array'
    And match response.total == '#number'
    And match response.facets.byModule == '#object'

    Given path '/public/v1/explore/categories'
    When method GET
    Then status 200

    Given path '/public/v1/explore/sitemap.xml'
    When method GET
    Then status 200
    And match response contains 'urlset'

  @smoke
  Scenario: Public explore nearby validates coordinates and radius limits
    Given path '/public/v1/explore/nearby'
    And param lat = 17.4401
    And param lng = 78.3489
    And param radiusKm = 25
    When method GET
    Then status 200
    And match response.results == '#array'

    # Negative: out-of-range latitude must fail 400
    Given path '/public/v1/explore/nearby'
    And param lat = 120.5
    And param lng = 78.3489
    When method GET
    Then status 400

    # Negative: radius > 100km must fail 400
    Given path '/public/v1/explore/nearby'
    And param lat = 17.4401
    And param lng = 78.3489
    And param radiusKm = 250
    When method GET
    Then status 400

  @smoke
  Scenario: Open platform conversion funnel denies regular resident with 403 and unauthenticated with 401/403
    * configure headers = null
    Given path '/v1/admin/open-platform/funnel'
    When method GET
    Then match [401, 403] contains responseStatus

    Given path '/v1/admin/open-platform/funnel'
    And header Authorization = 'Bearer ' + resident.residentToken
    When method GET
    Then status 403

  Scenario: Open platform admin check for community admin
    Given path '/v1/admin/open-platform/funnel'
    And header Authorization = 'Bearer ' + adminAuth.authToken
    When method GET
    * match [200, 403] contains responseStatus
