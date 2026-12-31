function fn() {
  var env = karate.env || 'dev';

  var config = {
    baseUrl:         'http://localhost:8082/api',
    communityId:     1,
    inviteCode:      'LE-MY-HYD',
    adminIdentifier: 'admin@manacommunity.com',
    adminPassword:   'password123',
    qaPassword:      'password123',
    dbUrl:           'jdbc:postgresql://localhost:5432/manacommunity',
    dbUser:          'postgres',
    dbPassword:      'postgres'
  };

  if (env === 'staging') {
    config.baseUrl    = 'https://staging.manacommunity.com/api';
    config.dbUrl      = 'jdbc:postgresql://staging-db:5432/manacommunity';
    config.inviteCode = karate.properties['invite.code'] || config.inviteCode;
  }

  if (env === 'ci') {
    // CI picks up the seed-generated invite code via system property
    config.inviteCode = karate.properties['invite.code'] || 'TESTINVITE';
  }

  // Allow explicit overrides via Maven/JVM system properties (-Dkarate.baseUrl=..., etc.)
  // so CI and ephemeral environments can target any live backend & database.
  if (karate.properties['karate.baseUrl']) {
    config.baseUrl = karate.properties['karate.baseUrl'];
  }
  if (karate.properties['community.id']) {
    config.communityId = parseInt(karate.properties['community.id'], 10);
  }
  if (karate.properties['invite.code']) {
    config.inviteCode = karate.properties['invite.code'];
  }
  if (karate.properties['admin.identifier']) {
    config.adminIdentifier = karate.properties['admin.identifier'];
  }
  if (karate.properties['admin.password']) {
    config.adminPassword = karate.properties['admin.password'];
  }
  if (karate.properties['qa.password']) {
    config.qaPassword = karate.properties['qa.password'];
  }
  if (karate.properties['superAdmin.identifier']) {
    config.superAdminIdentifier = karate.properties['superAdmin.identifier'];
  }
  if (karate.properties['superAdmin.password']) {
    config.superAdminPassword = karate.properties['superAdmin.password'];
  }
  if (karate.properties['db.url']) {
    config.dbUrl = karate.properties['db.url'];
  }
  if (karate.properties['db.user']) {
    config.dbUser = karate.properties['db.user'];
  }
  if (karate.properties['db.password']) {
    config.dbPassword = karate.properties['db.password'];
  }

  // A date the given number of days from today, as yyyy-MM-dd. Fixed dates go stale:
  // registration windows close and events end, and the tests then fail for no real reason.
  config.day = function(n) {
    return Java.type('java.time.LocalDate').now().plusDays(n).toString();
  };

  // Shared utility: phone pattern for bulk user creation
  config.testUserPhone = function(i) {
    return '90000' + ('0000' + i).slice(-5);   // 9000000001 … 9000000050
  };

  config.testUserAadhar = function(i) {
    return '10000000' + ('0000' + i).slice(-4); // 12-digit unique aadhar
  };

  karate.configure('connectTimeout', 15000);
  karate.configure('readTimeout', 60000);

  return config;
}
