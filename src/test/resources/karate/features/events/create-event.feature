@ignore
Feature: Create Ganesh Mahotsav 2026 — multi-day community event
  # Called by: e2e/ganesh-mahotsav-full-flow.feature
  # Requires: adminToken (via Background callonce login)
  # Returns:  eventId

  Background:
    * url baseUrl
    * def auth  = callonce read('classpath:karate/features/auth/login.feature')
    * def token = auth.authToken
    * configure cookies = null
    * configure headers = ({ 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', 'X-Community-Id': '' + communityId })

  Scenario: Create the main Ganesh Mahotsav event (Sept 14–19)
    # Build contacts array for 8 committee members
    * def contacts =
      """
      [
        { "name": "Ramesh Kumar",  "role": "Event Chair",        "phone": "9000000001", "email": "ramesh@community.org"  },
        { "name": "Priya Sharma",  "role": "Co-Chair",            "phone": "9000000002", "email": "priya@community.org"   },
        { "name": "Suresh Patel",  "role": "Pooja Coordinator",   "phone": "9000000003", "email": "suresh@community.org"  },
        { "name": "Anita Reddy",   "role": "Cultural Head",       "phone": "9000000004", "email": "anita@community.org"   },
        { "name": "Vijay Nair",    "role": "Volunteer Lead",      "phone": "9000000005", "email": "vijay@community.org"   },
        { "name": "Deepa Iyer",    "role": "Finance",             "phone": "9000000006", "email": "deepa@community.org"   },
        { "name": "Arun Menon",    "role": "Logistics",           "phone": "9000000007", "email": "arun@community.org"    },
        { "name": "Kavitha Rao",   "role": "Media & PR",          "phone": "9000000008", "email": "kavitha@community.org" }
      ]
      """
    # "string", not "def": the server takes the contacts as text, and Karate would turn it back into a list
    * string contactsJsonStr = contacts

    Given path '/events'
    And request
      """
      {
        "title":                "Ganesh Mahotsav Karate Test",
        "description":          "Annual Ganesh festival featuring devotional pooja services, cultural programs and community gatherings. All residents are welcome.",
        "type":                 "CULTURAL",
        "startDate":            "#(day(60))",
        "endDate":              "#(day(65))",
        "locationType":         "IN_PERSON",
        "location":             "Community Maidan & Mandap",
        "city":                 "Hyderabad",
        "priceType":            "FREE",
        "paymentModes":         "MANUAL",
        "paymentInstructions":  "Pay by cash at the registration desk. Receipts issued for all payments. Contact the finance committee for bank transfer details.",
        "capacity":             120,
        "maxAttendees":         120,
        "registrationDeadline": "#(day(59))",
        "category":             "GENERAL",
        "status":               "PUBLISHED",
        "notes":                "Dress code: traditional attire preferred. No footwear inside the mandap. Prasadam distributed after each pooja.",
        "contactsJson":         "#(contactsJsonStr)"
      }
      """
    When method POST
    Then status 201
    And match response.id          != null
    And match response.title        == 'Ganesh Mahotsav Karate Test'
    And match response.startDate    == day(60)
    And match response.endDate      == day(65)
    And match response.capacity     == 120
    And match response.status       == 'PUBLISHED'
    And match response.paymentModes == 'MANUAL'

    * def eventId = response.id
    * print '✅ Event created with ID:', eventId
