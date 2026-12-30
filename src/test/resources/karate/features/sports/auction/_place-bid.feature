@ignore
Feature: Place a bid in a live auction
  # Requires: bidConfigId, bidPlayerId, bidTeamId, bidAmount

  Background:
    * url baseUrl
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * def token = auth.authToken
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })

  Scenario: POST /auction/live/bid
    Given path '/auction/live/bid'
    And request
      """
      {
        "configId":  #(bidConfigId),
        "playerId":  #(bidPlayerId),
        "teamId":    #(bidTeamId),
        "bidAmount": #(bidAmount)
      }
      """
    When method POST
    * match [200, 201] contains responseStatus
    * print '  [place-bid] status:', responseStatus, '| teamId:', bidTeamId, '| amount:', bidAmount
