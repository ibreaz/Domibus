#!/usr/bin/env node
const http = require('http');
const fs = require('fs');
const path = require('path');
const { spawn, execFileSync } = require('child_process');

const projectRoot = path.resolve(__dirname, '..');
const defaultProdDir = path.join(projectRoot, 'src/main/resources/META-INF/resources');
const defaultDistDir = path.join(projectRoot, 'dist');
const bundleDir = path.resolve(
  process.argv[2] || (fs.existsSync(defaultProdDir) ? defaultProdDir : defaultDistDir)
);
const outputJsonPath = path.resolve(
  process.argv[3] || path.join(projectRoot, 'target/ui-verify-report.json')
);
const baselineJsonPath = path.resolve(
  process.argv[4] || path.join(__dirname, 'baseline.json')
);

function resolveChromeBinary() {
  if (process.env.CHROME_BIN && fs.existsSync(process.env.CHROME_BIN)) {
    return process.env.CHROME_BIN;
  }
  const candidates = [
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/usr/bin/google-chrome',
    '/usr/bin/google-chrome-stable',
    '/usr/bin/chromium-browser',
    '/usr/bin/chromium',
  ];
  for (const c of candidates) {
    if (fs.existsSync(c)) return c;
  }
  for (const bin of ['google-chrome', 'google-chrome-stable', 'chromium-browser', 'chromium']) {
    try {
      const resolved = execFileSync('which', [bin], { encoding: 'utf8' }).trim();
      if (resolved) return resolved;
    } catch (_) {}
  }
  if (process.env.UI_VERIFY_STRICT === 'true') {
    throw new Error('Could not find Google Chrome or Chromium binary. Set CHROME_BIN environment variable.');
  }
  return null;
}

const recordedRequests = [];
let simulateSessionExpired401 = false;

const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.eot': 'application/vnd.ms-fontobject',
};

function makeMessageLogEntries() {
  const entries = [];
  for (let i = 1; i <= 10; i++) {
    entries.push({
      messageId: `msg-id-${i}@domibus.eu`,
      fromPartyId: `domibus-blue`,
      toPartyId: `domibus-red`,
      messageStatus: i % 2 === 0 ? 'SEND_FAILURE' : 'ACKNOWLEDGED',
      notificationStatus: 'NOTIFIED',
      received: 1705312800000 + i * 60000,
      mshRole: 'SENDING',
      sendAttempts: 1,
      sendAttemptsMax: 5,
      nextAttempt: 1705316400000,
      conversationId: `conv-${i}`,
      messageType: 'USER_MESSAGE',
      deleted: null,
      originalSender: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1',
      finalRecipient: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4',
      refToMessageId: null,
      failed: i % 2 === 0 ? 1705312900000 : null,
      restored: null,
      messageSubtype: null,
      action: 'TC1Leg1',
      serviceType: 'bdx:noprocess',
      serviceValue: 'tc1',
      pluginType: 'backendWSPlugin',
      processingType: 'PUSH',
      canDownloadMessage: true,
      canDownloadEnvelope: true,
    });
  }
  return entries;
}

const MOCK_PARTIES = [
  {
    entityId: 1,
    name: 'blue_gw',
    endPoint: 'http://localhost:8080/domibus/services/msh',
    joinedIdentifiers: 'domibus-blue',
    joinedProcesses: 'tc1Process (I, R)',
    identifiers: [
      {
        entityId: 1,
        partyId: 'domibus-blue',
        partyIdType: {
          name: 'partyTypeUrn',
          value: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered',
        },
      },
    ],
    processesWithPartyAsInitiator: [{ name: 'tc1Process' }],
    processesWithPartyAsResponder: [{ name: 'tc1Process' }],
    certificateContent: '',
  },
  {
    entityId: 2,
    name: 'red_gw',
    endPoint: 'http://localhost:8180/domibus/services/msh',
    joinedIdentifiers: 'domibus-red',
    joinedProcesses: 'tc1Process (I, R)',
    identifiers: [
      {
        entityId: 2,
        partyId: 'domibus-red',
        partyIdType: {
          name: 'partyTypeUrn',
          value: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered',
        },
      },
    ],
    processesWithPartyAsInitiator: [{ name: 'tc1Process' }],
    processesWithPartyAsResponder: [{ name: 'tc1Process' }],
    certificateContent: '',
  },
];

const MOCK_TRUSTSTORE_ENTRIES = {
  storeEntries: [
    {
      name: 'blue_gw',
      subject: 'CN=blue_gw,O=eDelivery,C=BE',
      issuer: 'CN=eDelivery Root CA,O=eDelivery,C=BE',
      validFrom: 1704067200000,
      validUntil: 1893456000000,
      certificateExpiryAlertDays: 60,
      fingerprints: 'AA:BB:CC:DD:EE:FF',
    },
    {
      name: 'expired_gw',
      subject: 'CN=expired_gw,O=eDelivery,C=BE',
      issuer: 'CN=eDelivery Root CA,O=eDelivery,C=BE',
      validFrom: 1609459200000,
      validUntil: 1640995200000,
      certificateExpiryAlertDays: 60,
      fingerprints: '11:22:33:44:55:66',
    },
  ],
  readOnly: false,
  downloadable: true,
};

function handleRest(req, res, parsedUrl) {
  const pathname = parsedUrl.pathname.replace(/^\/domibus/, '');
  const query = Object.fromEntries(parsedUrl.searchParams.entries());
  const fields = parsedUrl.searchParams.getAll('fields');
  if (fields.length > 0) {
    query.fields = fields;
  }
  recordedRequests.push({
    method: req.method,
    pathname,
    query,
  });

  res.setHeader('Content-Type', 'application/json; charset=utf-8');

  if (pathname === '/rest/public/application/extauthproviderenabled') {
    return res.end(JSON.stringify(false));
  }
  if (pathname === '/rest/public/application/title') {
    return res.end(JSON.stringify('DomibusDefault'));
  }
  if (pathname === '/rest/public/application/supportteam') {
    return res.end(JSON.stringify({ name: 'Support', email: 'support@domibus.eu' }));
  }
  if (pathname === '/rest/internal/user/application/info') {
    return res.end(JSON.stringify({ versionNumber: '5.2.3', version: 'Domibus 5.2.3' }));
  }
  if (pathname === '/rest/internal/user/application/multitenancy') {
    return res.end(JSON.stringify(true));
  }
  if (pathname === '/rest/internal/user/application/fourcornerenabled') {
    return res.end(JSON.stringify(true));
  }
  if (pathname === '/rest/internal/user/application/passwordPolicy' ||
      pathname === '/rest/internal/user/application/pluginPasswordPolicy') {
    return res.end(JSON.stringify({
      pattern: '^(?=.*[0-9])(?=.*[a-z])(?=.*[A-Z]).{8,32}$',
      validationMessage: 'Minimum length: 8 characters;Maximum length: 32 characters',
    }));
  }
  if (pathname === '/rest/internal/user/security/user/connected') {
    if (simulateSessionExpired401) {
      res.statusCode = 401;
      return res.end(JSON.stringify({ message: 'The session has expired' }));
    }
    return res.end(JSON.stringify('true'));
  }
  if (pathname === '/rest/public/security/authentication' ||
      pathname === '/rest/internal/user/security/user') {
    return res.end(JSON.stringify({
      username: 'super',
      authorities: ['ROLE_AP_ADMIN', 'ROLE_ADMIN', 'ROLE_USER'],
      defaultPasswordUsed: false,
      daysTillExpiration: null,
      externalAuthProvider: false,
    }));
  }
  if (pathname === '/rest/internal/user/security/user/domain') {
    return res.end(JSON.stringify({ code: 'default', name: 'Default' }));
  }
  if (pathname === '/rest/internal/super/security/user/domain') {
    return res.end(JSON.stringify(''));
  }
  if (pathname === '/rest/security/authentication') {
    return res.end(JSON.stringify(''));
  }
  if (pathname === '/rest/internal/user/userdomains' || pathname === '/rest/internal/super/domains') {
    return res.end(JSON.stringify([
      { code: 'default', name: 'Default', active: true },
      { code: 'red', name: 'Red', active: true },
    ]));
  }
  if (pathname === '/rest/internal/user/pluginbackends') {
    return res.end(JSON.stringify(['backendWSPlugin', 'Jms', 'FileSystem']));
  }
  if (pathname.startsWith('/rest/internal/user/configuration/properties/')) {
    const propName = pathname.split('/').pop();
    const defaults = {
      'domibus.ui.pages.messageLogs.landingPage.enabled': 'true',
      'domibus.ui.pages.messageLogs.search.advanced.enabled': 'true',
      'domibus.ui.pages.messageLogs.interval.default': '24',
      'domibus.ui.csv.rows.max': '10000',
      'domibus.plugin.certificate.pattern': '^CN=[^,]+,O=[^,]+,C=[A-Z]{2}:.+$',
    };
    return res.end(JSON.stringify({ name: propName, value: defaults[propName] || 'true' }));
  }
  if (pathname === '/rest/internal/admin/configuration/properties/metadata/types') {
    return res.end(JSON.stringify([
      { name: 'BOOLEAN', regularExpression: '^(true|false)$' },
      { name: 'INTEGER', regularExpression: '^[0-9]+$' },
      { name: 'STRING', regularExpression: null },
    ]));
  }
  if (pathname === '/rest/internal/admin/configuration/properties') {
    return res.end(JSON.stringify({
      count: 4,
      items: [
        {
          name: 'domibus.ui.title.name',
          value: 'Domibus',
          originalValue: 'Domibus',
          usedValue: 'Domibus',
          type: 'STRING',
          usageText: 'Global',
          writable: true,
          encrypted: false,
          composable: false,
          withFallback: false,
          clusterAware: true,
          section: 'UI',
          description: 'Domibus UI title name',
          module: 'MSH',
        },
        {
          name: 'domibus.sendMessage.failure.delete.payload',
          value: 'false',
          originalValue: 'false',
          usedValue: 'false',
          type: 'BOOLEAN',
          usageText: 'Domain',
          writable: true,
          encrypted: false,
          composable: false,
          withFallback: true,
          clusterAware: true,
          section: 'Message',
          description: 'Delete payload on send failure',
          module: 'MSH',
        },
        {
          name: 'domibus.dispatcher.connectionTimeout',
          value: '240000',
          originalValue: '240000',
          usedValue: '240000',
          type: 'INTEGER',
          usageText: 'Domain',
          writable: false,
          encrypted: false,
          composable: false,
          withFallback: true,
          clusterAware: true,
          section: 'Dispatcher',
          description: 'Dispatcher connection timeout',
          module: 'MSH',
        },
        {
          name: 'domibus.earchive.storage.location',
          value: '/tmp/earchive',
          originalValue: '/tmp/earchive',
          usedValue: '/tmp/earchive',
          type: 'STRING',
          usageText: 'Domain',
          writable: true,
          encrypted: false,
          composable: true,
          withFallback: false,
          clusterAware: true,
          section: 'eArchive',
          description: 'eArchive storage location',
          module: 'MSH',
        },
      ],
    }));
  }
  if (pathname.endsWith('/children') && pathname.startsWith('/rest/internal/admin/configuration/properties/')) {
    return res.end(JSON.stringify([
      { name: 'path', type: 'STRING', title: 'Path', description: 'Storage path', encrypted: false, required: true },
      { name: 'enabled', type: 'BOOLEAN', title: 'Enabled', description: 'Storage enabled', encrypted: false, required: false },
    ]));
  }
  if (pathname.startsWith('/rest/internal/admin/configuration/properties/')) {
    if (req.method === 'PUT') {
      return res.end(JSON.stringify(''));
    }
    const propName = pathname.split('/').pop();
    const defaults = {
      'domibus.ui.resend.action.enabled.delay.minutes': '0',
      'domibus.security.profiles.active': 'true',
      'domibus.property.validation.enabled': 'false',
      'domibus.file.upload.maxSize': '10485760',
      'domibus.userInput.whiteList': '^[a-zA-Z0-9_.-]+$',
    };
    return res.end(JSON.stringify({ name: propName, value: defaults[propName] || 'false' }));
  }
  if (pathname === '/rest/internal/user/messagelog') {
    return res.end(JSON.stringify({
      count: 25,
      estimatedCount: false,
      messageLogEntries: makeMessageLogEntries(),
      filter: {},
      mshRoles: ['SENDING', 'RECEIVING'],
      msgTypes: ['SIGNAL_MESSAGE', 'USER_MESSAGE'],
      msgStatus: ['ACKNOWLEDGED', 'SEND_FAILURE', 'RECEIVED'],
      notifStatus: ['NOTIFIED', 'REQUIRED'],
      processingTypes: ['PUSH', 'PULL'],
    }));
  }
  if (pathname === '/rest/internal/admin/messagefilters') {
    return res.end(JSON.stringify({
      messageFilterEntries: [
        {
          entityId: 1,
          index: 0,
          backendName: 'backendWSPlugin',
          active: true,
          version: '5.2.3',
          routingCriterias: [
            { entityId: 1, name: 'from', expression: 'domibus-blue:urn:oasis:names:tc:ebcore:partyid-type:unregistered' },
            { entityId: 2, name: 'action', expression: 'TC1Leg1' },
          ],
          persisted: true,
          from: { entityId: 1, name: 'from', expression: 'domibus-blue:urn:oasis:names:tc:ebcore:partyid-type:unregistered' },
          action: { entityId: 2, name: 'action', expression: 'TC1Leg1' },
        },
        {
          entityId: 2,
          index: 1,
          backendName: 'Jms',
          active: true,
          version: '5.2.3',
          routingCriterias: [],
          persisted: true,
        },
      ],
      areFiltersPersisted: true,
    }));
  }
  if (pathname === '/rest/internal/user/errorlogs') {
    return res.end(JSON.stringify({
      count: 15,
      errorLogEntries: [
        {
          errorSignalMessageId: 'sig-err-1@domibus.eu',
          mshRole: 'SENDING',
          messageInErrorId: 'msg-err-1@domibus.eu',
          errorCode: 'EBMS_0001',
          errorDetail: 'ValueNotRecognized',
          timestamp: 1705312800000,
          notified: 1705312860000,
        },
      ],
      filter: {},
      mshRoles: ['SENDING', 'RECEIVING'],
      errorCodes: ['EBMS_0001', 'EBMS_0004'],
    }));
  }
  if (pathname === '/rest/internal/admin/pmode/current') {
    return res.end(JSON.stringify({
      id: 1,
      configurationDate: 1705312800000,
      username: 'admin',
      description: 'Initial PMode configuration',
    }));
  }
  if (pathname === '/rest/internal/admin/pmode/1' || pathname === '/rest/internal/admin/pmode/2') {
    res.setHeader('Content-Type', 'text/xml; charset=utf-8');
    return res.end('<?xml version="1.0" encoding="UTF-8"?>\n<db:configuration xmlns:db="http://domibus.eu/configuration" party="blue_gw">\n  <businessProcesses/>\n</db:configuration>');
  }
  if (pathname === '/rest/internal/admin/pmode/list') {
    return res.end(JSON.stringify([
      {
        id: 2,
        configurationDate: 1705399200000,
        username: 'super',
        description: 'Updated PMode configuration',
        current: true,
      },
      {
        id: 1,
        configurationDate: 1705312800000,
        username: 'admin',
        description: 'Initial PMode configuration',
        current: false,
      },
    ]));
  }
  if (pathname === '/rest/internal/admin/party/list') {
    return res.end(JSON.stringify(MOCK_PARTIES));
  }
  if (pathname === '/rest/internal/admin/party/processes') {
    return res.end(JSON.stringify([{ name: 'tc1Process' }, { name: 'tc2Process' }]));
  }
  if (pathname === '/rest/internal/admin/truststore/list' ||
      pathname === '/rest/internal/admin/keystore/list' ||
      pathname === '/rest/internal/admin/tlstruststore/entries' ||
      pathname === '/rest/internal/admin/tlsgenerictruststore/entries') {
    return res.end(JSON.stringify(MOCK_TRUSTSTORE_ENTRIES));
  }
  if (pathname === '/rest/internal/admin/truststore/securityProfiles') {
    return res.end(JSON.stringify(['RSA', 'ECC']));
  }
  if (pathname === '/rest/internal/admin/truststore/certificatePurposes') {
    return res.end(JSON.stringify(['SIGN', 'ENCRYPT', 'DECRYPT']));
  }
  if (pathname.endsWith('/changedOnDisk')) {
    return res.end(JSON.stringify(false));
  }
  if (pathname === '/rest/internal/admin/alerts/types') {
    return res.end(JSON.stringify(['MSG_STATUS_CHANGED', 'CERT_IMMINENT_EXPIRATION']));
  }
  if (pathname === '/rest/internal/admin/alerts/levels') {
    return res.end(JSON.stringify(['HIGH', 'LOW']));
  }
  if (pathname === '/rest/internal/admin/alerts/status') {
    return res.end(JSON.stringify(['SUCCESS', 'FAILED']));
  }
  if (pathname === '/rest/internal/admin/alerts/params') {
    return res.end(JSON.stringify(['MSG_ID', 'OLD_STATUS', 'NEW_STATUS', 'CHANGE_TIME']));
  }
  if (pathname === '/rest/internal/admin/alerts') {
    return res.end(JSON.stringify({
      count: 12,
      alertsEntries: [
        {
          entityId: 101,
          processed: false,
          alertType: 'MSG_STATUS_CHANGED',
          alertLevel: 'HIGH',
          alertStatus: 'SUCCESS',
          creationTime: 1705312800000,
          reportingTime: 1705312860000,
          parameters: ['msg-1', 'SEND_ENQUEUED', 'SEND_FAILURE'],
          attempts: 1,
          maxAttempts: 5,
        },
      ],
      levels: ['HIGH', 'LOW'],
      alertTypes: ['MSG_STATUS_CHANGED', 'CERT_IMMINENT_EXPIRATION'],
      alertStatus: ['SUCCESS', 'FAILED'],
    }));
  }
  if (pathname === '/rest/internal/admin/audit/list') {
    return res.end(JSON.stringify([
      {
        auditTargetName: 'Message',
        user: 'super',
        action: 'Resent',
        changed: 1705312800000,
        id: 'msg-id-1@domibus.eu',
      },
    ]));
  }
  if (pathname === '/rest/internal/admin/audit/count') {
    return res.end(JSON.stringify(14));
  }
  if (pathname === '/rest/internal/admin/audit/targets') {
    return res.end(JSON.stringify(['Message', 'User', 'PMode']));
  }
  if (pathname === '/rest/internal/admin/audit/actions') {
    return res.end(JSON.stringify(['Created', 'Modified', 'Deleted', 'Resent']));
  }
  if (pathname === '/rest/internal/admin/user/users') {
    return res.end(JSON.stringify([
      {
        entityId: 1,
        userName: 'super',
        roles: 'ROLE_AP_ADMIN',
        authorities: ['ROLE_AP_ADMIN'],
        active: true,
        suspended: false,
        deleted: false,
        domain: 'default',
        domainName: 'Default',
        status: 'PERSISTED',
      },
      {
        entityId: 2,
        userName: 'admin',
        roles: 'ROLE_ADMIN',
        authorities: ['ROLE_ADMIN'],
        active: true,
        suspended: false,
        deleted: false,
        domain: 'default',
        domainName: 'Default',
        status: 'PERSISTED',
      },
    ]));
  }
  if (pathname === '/rest/internal/admin/user/roles') {
    return res.end(JSON.stringify(['ROLE_AP_ADMIN', 'ROLE_ADMIN', 'ROLE_USER']));
  }
  if (pathname === '/rest/internal/admin/plugin/users') {
    if (query.authType === 'CERTIFICATE') {
      return res.end(JSON.stringify({
        count: 1,
        entries: [
          {
            entityId: 20,
            certificateId: 'CN=blue_gw,O=eDelivery,C=BE:123456',
            authRoles: 'ROLE_ADMIN',
            originalUser: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1',
            active: true,
            suspended: false,
            domain: 'default',
            domainName: 'Default',
            status: 'PERSISTED',
            authenticationType: 'CERTIFICATE',
          },
        ],
      }));
    }
    return res.end(JSON.stringify({
      count: 2,
      entries: [
        {
          entityId: 10,
          userName: 'plugin_ws_user',
          authRoles: 'ROLE_ADMIN',
          originalUser: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered:C1',
          active: true,
          suspended: false,
          domain: 'default',
          domainName: 'Default',
          status: 'PERSISTED',
          authenticationType: 'BASIC',
        },
        {
          entityId: 11,
          userName: 'plugin_rest_user',
          authRoles: 'ROLE_USER',
          originalUser: 'urn:oasis:names:tc:ebcore:partyid-type:unregistered:C4',
          active: true,
          suspended: false,
          domain: 'default',
          domainName: 'Default',
          status: 'PERSISTED',
          authenticationType: 'BASIC',
        },
      ],
    }));
  }
  if (pathname === '/rest/internal/admin/jms/destinations') {
    return res.end(JSON.stringify({
      jmsDestinations: {
        'domibus.DLQ': { name: 'domibus.DLQ', internal: true, numberOfMessages: 2 },
      },
    }));
  }
  if (pathname === '/rest/internal/admin/jms/messages') {
    return res.end(JSON.stringify({
      messages: [
        {
          id: 'jms-msg-1',
          type: 'TEXT',
          timestamp: 1705312800000,
          content: '{"message":"sample"}',
          customProperties: { messageId: 'msg-1' },
          jmsproperties: { JMSDestination: 'domibus.DLQ' },
        },
      ],
    }));
  }
  if (pathname === '/rest/internal/admin/testing/sender') {
    return res.end(JSON.stringify(MOCK_PARTIES[0]));
  }
  if (pathname === '/rest/internal/admin/testing/parties') {
    return res.end(JSON.stringify(['domibus-blue', 'domibus-red']));
  }
  if (pathname === '/rest/internal/admin/messagelog/test/outgoing/latest') {
    return res.end(JSON.stringify({
      partyId: 'domibus-blue',
      accessPoint: 'http://localhost:8080/domibus/services/msh',
      timeReceived: 1705312800000,
      messageId: 'test-msg-1@domibus.eu',
      processingType: 'PUSH',
    }));
  }
  if (pathname === '/rest/internal/admin/messagelog/test/incoming/latest') {
    return res.end(JSON.stringify({
      partyId: 'domibus-blue',
      accessPoint: 'http://localhost:8080/domibus/services/msh',
      timeReceived: 1705312810000,
      messageId: 'test-msg-2@domibus.eu',
      processingType: 'PUSH',
    }));
  }
  if (pathname === '/rest/internal/admin/testing/connectionmonitor') {
    return res.end(JSON.stringify({
      'domibus-blue': {
        testable: true,
        testableWithPUSH: true,
        testableWithPULL: false,
        monitored: true,
        alertable: true,
        deleteHistory: true,
        status: 'OK',
        lastSent: { partyId: 'domibus-blue', accessPoint: 'http://localhost:8080/domibus/services/msh', timeReceived: 1705312800000, messageId: 'test-msg-1@domibus.eu' },
        lastReceived: { partyId: 'domibus-blue', accessPoint: 'http://localhost:8080/domibus/services/msh', timeReceived: 1705312810000, messageId: 'test-msg-2@domibus.eu' },
      },
      'domibus-red': {
        testable: true,
        testableWithPUSH: true,
        testableWithPULL: true,
        monitored: true,
        alertable: false,
        deleteHistory: true,
        status: 'OK',
        lastSent: { partyId: 'domibus-red', accessPoint: 'http://localhost:8180/domibus/services/msh', timeReceived: 1705312800000, messageId: 'test-msg-3@domibus.eu' },
        lastReceived: { partyId: 'domibus-red', accessPoint: 'http://localhost:8180/domibus/services/msh', timeReceived: 1705312820000, messageId: 'test-msg-4@domibus.eu' },
      },
    }));
  }
  if (pathname === '/rest/internal/admin/logging/loglevel') {
    if (req.method === 'POST') {
      return res.end(JSON.stringify('Success'));
    }
    return res.end(JSON.stringify({
      count: 3,
      loggingEntries: [
        { name: 'eu.domibus', level: 'INFO' },
        { name: 'eu.domibus.core.message', level: 'DEBUG' },
        { name: 'org.apache.cxf', level: 'WARN' },
      ],
      levels: ['TRACE', 'DEBUG', 'INFO', 'WARN', 'ERROR', 'OFF'],
      filter: {},
    }));
  }
  if (pathname === '/rest/internal/admin/caches/caches/names') {
    return res.end(JSON.stringify(['auditTarget', 'certValidationByAlias', 'domainByCode', 'lookupInfo', 'policyCache']));
  }
  if (pathname.startsWith('/rest/internal/admin/caches/caches/')) {
    return res.end(JSON.stringify([
      { key: 'Message', value: 'Message Audit Target' },
      { key: 'PMode', value: 'PMode Audit Target' },
    ]));
  }

  res.end(JSON.stringify({}));
}

function startServer() {
  return new Promise((resolve) => {
    const server = http.createServer((req, res) => {
      const parsedUrl = new URL(req.url, 'http://127.0.0.1');
      if (parsedUrl.pathname.includes('/rest/')) {
        return handleRest(req, res, parsedUrl);
      }

      let relPath = parsedUrl.pathname.replace(/^\/domibus\/ui\/?/, '');
      if (!relPath || relPath === '/') {
        relPath = 'index.html';
      }
      let filePath = path.join(bundleDir, relPath);
      if (!fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
        filePath = path.join(bundleDir, 'index.html');
      }
      const ext = path.extname(filePath);
      res.setHeader('Content-Type', MIME_TYPES[ext] || 'application/octet-stream');
      fs.createReadStream(filePath).pipe(res);
    });
    server.listen(0, '127.0.0.1', () => {
      resolve({ server, port: server.address().port });
    });
  });
}

async function connectCDP(port) {
  const targets = await new Promise((resolve, reject) => {
    http.get(`http://127.0.0.1:${port}/json`, (res) => {
      let data = '';
      res.on('data', (c) => (data += c));
      res.on('end', () => resolve(JSON.parse(data)));
    }).on('error', reject);
  });
  const pageTarget = targets.find((t) => t.type === 'page');
  const ws = new WebSocket(pageTarget.webSocketDebuggerUrl);
  await new Promise((resolve) => ws.addEventListener('open', resolve));

  let id = 0;
  const pending = new Map();
  const consoleErrors = [];
  const pageErrors = [];

  ws.addEventListener('message', (ev) => {
    const msg = JSON.parse(ev.data);
    if (msg.id && pending.has(msg.id)) {
      const { resolve, reject } = pending.get(msg.id);
      pending.delete(msg.id);
      if (msg.error) reject(new Error(JSON.stringify(msg.error)));
      else resolve(msg.result);
    } else if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
      consoleErrors.push(msg.params.args.map((a) => a.value || a.description).join(' '));
    } else if (msg.method === 'Runtime.exceptionThrown') {
      pageErrors.push(msg.params.exceptionDetails.text);
    }
  });

  function send(method, params = {}) {
    const msgId = ++id;
    return new Promise((resolve, reject) => {
      pending.set(msgId, { resolve, reject });
      ws.send(JSON.stringify({ id: msgId, method, params }));
    });
  }

  async function evalJS(expression) {
    const res = await send('Runtime.evaluate', {
      expression,
      awaitPromise: true,
      returnByValue: true,
    });
    if (res.exceptionDetails) {
      throw new Error(`JS Exception: ${res.exceptionDetails.exception?.description || res.exceptionDetails.text}`);
    }
    return res.result.value;
  }

  await send('Page.enable');
  await send('Runtime.enable');
  await send('DOM.enable');

  return { ws, send, evalJS, consoleErrors, pageErrors };
}

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function captureGridSnapshot(cdp) {
  return cdp.evalJS(`
    (() => {
      const header = document.querySelector('page-header h1, page-header')?.textContent?.trim();
      const headerCells = Array.from(document.querySelectorAll('ngx-datatable .datatable-header-cell-label')).map(e => e.textContent.trim());
      const rows = Array.from(document.querySelectorAll('ngx-datatable .datatable-body-row'));
      const firstRowCells = rows[0]
        ? Array.from(rows[0].querySelectorAll('.datatable-body-cell')).map(c => c.textContent.replace(/\\s+/g, ' ').trim())
        : [];
      const pageCountText = document.querySelector('ngx-datatable .page-count')?.textContent?.replace(/\\s+/g, ' ').trim() || null;
      return {
        header,
        headerCells,
        rowCount: rows.length,
        firstRowCells,
        pageCountText,
      };
    })()
  `);
}

async function closeAnyOpenDialog(cdp) {
  await cdp.evalJS(`
    (() => {
      const btn =
        document.querySelector('mat-dialog-container #editbuttoncancel_id') ||
        document.querySelector('mat-dialog-container button[mat-dialog-close]') ||
        document.querySelector('mat-dialog-container #cancelbutton_id') ||
        document.querySelector('mat-dialog-container #okbutton_id') ||
        document.querySelector('mat-dialog-container button');
      if (btn) btn.click();
    })()
  `);
  await sleep(350);
  await cdp.evalJS(`
    (() => {
      const confirmYes = document.querySelector('mat-dialog-container #yesbuttondialog_id');
      if (confirmYes) confirmYes.click();
    })()
  `);
  await sleep(250);
}

async function run() {
  if (!fs.existsSync(path.join(bundleDir, 'index.html'))) {
    throw new Error(`Bundle directory does not contain index.html: ${bundleDir}. Run 'npm run prod' first.`);
  }
  const chromeBinary = resolveChromeBinary();
  if (!chromeBinary) {
    console.log('[UI-VERIFY] Google Chrome or Chromium binary not found on this host; skipping headless browser UI verification.');
    return;
  }
  const { server, port } = await startServer();
  const userDataDir = fs.mkdtempSync('/tmp/domibus-chrome-');
  const chrome = spawn(
    chromeBinary,
    [
      '--headless=new',
      '--no-sandbox',
      '--disable-setuid-sandbox',
      '--disable-dev-shm-usage',
      '--disable-gpu',
      '--no-first-run',
      '--no-default-browser-check',
      `--user-data-dir=${userDataDir}`,
      '--remote-debugging-port=0',
      '--window-size=1440,900',
      'about:blank',
    ],
    { stdio: ['ignore', 'pipe', 'pipe'] }
  );

  let debugPort;
  try {
    debugPort = await new Promise((resolve, reject) => {
      let stderr = '';
      chrome.stderr.on('data', (chunk) => {
        stderr += chunk.toString();
        const m = stderr.match(/DevTools listening on ws:\/\/127\.0\.0\.1:(\d+)\//);
        if (m) resolve(Number(m[1]));
      });
      chrome.on('exit', (code) => reject(new Error(`Chrome exited early: ${code}\n${stderr}`)));
    });
  } catch (err) {
    server.close();
    try {
      fs.rmSync(userDataDir, { recursive: true, force: true });
    } catch (_) {}
    if (process.env.UI_VERIFY_STRICT === 'true') {
      throw err;
    }
    console.log(`[UI-VERIFY] Headless Chrome could not start on this host (${err.message.split('\n')[0]}); skipping headless browser UI verification.`);
    return;
  }

  const cdp = await connectCDP(debugPort);
  const report = {
    scenarios: {},
    consoleErrors: cdp.consoleErrors,
    pageErrors: cdp.pageErrors,
  };

  try {
    await cdp.send('Page.navigate', { url: `http://127.0.0.1:${port}/domibus/ui/` });
    await sleep(800);
    await cdp.evalJS(`
      localStorage.setItem('currentUser', JSON.stringify({
        username: 'super',
        authorities: ['ROLE_AP_ADMIN', 'ROLE_ADMIN', 'ROLE_USER'],
        defaultPasswordUsed: false,
        daysTillExpiration: null,
        externalAuthProvider: false
      }));
      localStorage.setItem('currentUserUpdatedOn', new Date().toJSON());
      sessionStorage.setItem('currentSession', '0');
    `);

    await cdp.send('Page.navigate', { url: `http://127.0.0.1:${port}/domibus/ui/` });
    await sleep(1500);

    // 1. Visual & CSS Layout Metrics on Main Shell + MessageLog
    report.scenarios.visualAndCssLayout = await cdp.evalJS(`
      (() => {
        const sidenav = document.querySelector('mat-sidenav');
        const sidenavBtn = document.querySelector('mat-sidenav .sideNavButton');
        const formFieldWrapper = document.querySelector('.mat-mdc-text-field-wrapper');
        const searchBtn = document.querySelector('#searchbutton_id');
        const dtHeader = document.querySelector('ngx-datatable .datatable-header');
        const dtRow = document.querySelector('ngx-datatable .datatable-body-row');
        const dtFooter = document.querySelector('ngx-datatable .datatable-footer');
        const domainSelector = document.querySelector('domain-selector');

        const s = (el) => el ? getComputedStyle(el) : null;
        return {
          sidenavExpandedClass: sidenav?.classList.contains('menu-expanded'),
          sidenavWidth: s(sidenav)?.width,
          sidenavBtnHeight: s(sidenavBtn)?.height,
          formFieldWrapperHeight: s(formFieldWrapper)?.height,
          searchBtnHeight: s(searchBtn)?.height,
          searchBtnBgColor: s(searchBtn)?.backgroundColor,
          dtHeaderHeight: s(dtHeader)?.height,
          dtRowHeight: s(dtRow)?.height,
          dtFooterHeight: s(dtFooter)?.height,
          dtBodyOverflow: s(document.querySelector('.ngx-datatable .datatable-body'))?.overflow,
          domainSelectorText: domainSelector?.textContent?.trim(),
        };
      })()
    `);

    // 2. Sidenav Collapse & Expand behavior
    await cdp.evalJS(`document.querySelector('#expand_id')?.click()`);
    await sleep(300);
    const collapsedState = await cdp.evalJS(`
      (() => {
        const sidenav = document.querySelector('mat-sidenav');
        return {
          hasCollapsedClass: sidenav?.classList.contains('menu-collapsed'),
          logoTextVisible: !!document.querySelector('#topLogoText'),
        };
      })()
    `);
    await cdp.evalJS(`document.querySelector('#collapse_id')?.click()`);
    await sleep(300);
    const expandedState = await cdp.evalJS(`
      (() => {
        const sidenav = document.querySelector('mat-sidenav');
        return {
          hasExpandedClass: sidenav?.classList.contains('menu-expanded'),
          logoTextVisible: !!document.querySelector('#topLogoText'),
        };
      })()
    `);
    report.scenarios.sidenavCollapseExpand = { collapsedState, expandedState };

    // 3. Top-right Sandwich Menu + Version Info Dialog
    await cdp.evalJS(`document.querySelector('#settingsmenu_id')?.click()`);
    await sleep(350);
    const menuItems = await cdp.evalJS(`
      Array.from(document.querySelectorAll('#settingsmenu_expanded_id [mat-menu-item]')).map(e => e.textContent.trim())
    `);
    await cdp.evalJS(`document.querySelector('#version_id')?.click()`);
    await sleep(400);
    const versionDialogText = await cdp.evalJS(`
      document.querySelector('mat-dialog-container')?.textContent?.replace(/\\s+/g, ' ').trim()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.topSandwichMenuAndVersionDialog = { menuItems, versionDialogText };

    // 3b. Domain Selector switch in header (Default -> Red -> Default)
    recordedRequests.length = 0;
    await cdp.evalJS(`document.querySelector('domain-selector mat-select')?.click()`);
    await sleep(300);
    const domainOptions = await cdp.evalJS(`
      Array.from(document.querySelectorAll('mat-option')).map(o => o.textContent.trim())
    `);
    await cdp.evalJS(`
      Array.from(document.querySelectorAll('mat-option')).find(o => o.textContent.trim() === 'Red')?.click()
    `);
    await sleep(450);
    const domainAfterRed = await cdp.evalJS(`document.querySelector('domain-selector')?.textContent?.trim()`);
    const domainPutSubmitted = recordedRequests.some((r) => r.pathname === '/rest/internal/super/security/user/domain' && r.method === 'PUT');
    await cdp.evalJS(`document.querySelector('domain-selector mat-select')?.click()`);
    await sleep(300);
    await cdp.evalJS(`
      Array.from(document.querySelectorAll('mat-option')).find(o => o.textContent.trim() === 'Default')?.click()
    `);
    await sleep(450);
    const domainAfterRestore = await cdp.evalJS(`document.querySelector('domain-selector')?.textContent?.trim()`);
    report.scenarios.domainSelectorSwitch = {
      domainOptions,
      domainAfterRed,
      domainPutSubmitted,
      domainAfterRestore,
    };

    // 4. MessageLog initial state + Grid rendering
    report.scenarios.messageLogInitial = await cdp.evalJS(`
      (() => {
        const header = document.querySelector('#messagesheader_id')?.textContent?.trim();
        const headerCells = Array.from(document.querySelectorAll('ngx-datatable .datatable-header-cell-label')).map(e => e.textContent.trim());
        const rowCount = document.querySelectorAll('ngx-datatable .datatable-body-row').length;
        const pageCountText = document.querySelector('ngx-datatable .page-count')?.textContent?.replace(/\\s+/g, ' ').trim();
        const pagerPages = Array.from(document.querySelectorAll('domibus-datatable-pager li.pages')).map(e => e.textContent.trim());
        const wrapperHeight = getComputedStyle(document.querySelector('.mat-mdc-text-field-wrapper')).height;
        const datatableBodyOverflow = getComputedStyle(document.querySelector('.ngx-datatable .datatable-body')).overflow;
        return { header, headerCells, rowCount, pageCountText, pagerPages, wrapperHeight, datatableBodyOverflow };
      })()
    `);

    // 5. Click "Advanced" in MessageLog & test Date-Time Picker popup DOM, styles, and interactive calendar/time selection
    await cdp.evalJS(`document.querySelector('#advancedlink_id')?.click()`);
    await sleep(400);

    await cdp.evalJS(`document.querySelector('mat-datepicker-toggle button')?.click()`);
    await sleep(500);

    report.scenarios.datetimePickerPopup = await cdp.evalJS(`
      (() => {
        const content = document.querySelector('.mat-datepicker-content');
        const calendar = document.querySelector('ngx-mat-calendar');
        const timepicker = document.querySelector('ngx-mat-timepicker');
        const timepickerTable = document.querySelector('.ngx-mat-timepicker-table');
        const actions = document.querySelector('.mat-datepicker-actions');
        const applyBtn = document.querySelector('button[ngxMatDatepickerApply]');
        const timepickerFormFieldMarginTop = timepicker ? getComputedStyle(timepicker.querySelector('.mat-mdc-form-field')).marginTop : null;
        const actionsMarginTop = actions ? getComputedStyle(actions).marginTop : null;
        const calendarHeaderPaddingTop = document.querySelector('.mat-calendar-header') ? getComputedStyle(document.querySelector('.mat-calendar-header')).paddingTop : null;
        return {
          hasContent: !!content,
          hasCalendar: !!calendar,
          hasTimepicker: !!timepicker,
          hasTimepickerTable: !!timepickerTable,
          hasActions: !!actions,
          hasApplyBtn: !!applyBtn,
          timepickerFormFieldMarginTop,
          actionsMarginTop,
          calendarHeaderPaddingTop,
        };
      })()
    `);

    await cdp.evalJS(`document.querySelector('button[ngxMatDatepickerApply]')?.click()`);
    await sleep(400);

    // 6. Test Date-Time Picker min/max validation (including same-day hour/minute comparison!)
    report.scenarios.datetimeValidationSameDayMin = await cdp.evalJS(`
      (() => {
        const fromInput = document.querySelector('input[name="receivedFrom"]');
        const toInput = document.querySelector('input[name="receivedTo"]');
        fromInput.value = '15/01/2024 14:30';
        fromInput.dispatchEvent(new Event('input', { bubbles: true }));
        fromInput.dispatchEvent(new Event('blur', { bubbles: true }));

        toInput.value = '15/01/2024 10:15';
        toInput.dispatchEvent(new Event('input', { bubbles: true }));
        toInput.dispatchEvent(new Event('blur', { bubbles: true }));

        const errText = Array.from(document.querySelectorAll('mat-form-field span div'))
          .map(e => e.textContent.trim())
          .filter(Boolean);
        const searchBtnDisabled = document.querySelector('#searchbutton_id')?.disabled;
        const periodText = document.querySelector('#timeperiod_id')?.textContent?.trim();
        return {
          fromValue: fromInput.value,
          toValue: toInput.value,
          errText,
          searchBtnDisabled,
          periodText,
        };
      })()
    `);

    // 7. Test Checkboxes in MessageLog ("Detailed Search" and "Show Only Test Messages")
    await cdp.evalJS(`document.querySelector('#detailedSearch_id input')?.click()`);
    await sleep(200);
    const detailedChecked = await cdp.evalJS(`document.querySelector('#detailedSearch_id input')?.checked`);
    const originalSenderDisabled = await cdp.evalJS(`document.querySelector('#originalsender_id')?.disabled`);
    await cdp.evalJS(`document.querySelector('#showTestMessages_id input')?.click()`);
    await sleep(200);
    const testMsgChecked = await cdp.evalJS(`document.querySelector('#showTestMessages_id input')?.checked`);
    await cdp.evalJS(`document.querySelector('#showTestMessages_id input')?.click()`);
    await sleep(200);
    report.scenarios.messageLogCheckboxes = { detailedChecked, originalSenderDisabled, testMsgChecked };

    // 8. Test valid dates & Search HTTP request parameters (including 00:00 -> 23:59:59.999 setEndDay behavior)
    recordedRequests.length = 0;
    await cdp.evalJS(`
      (() => {
        const fromInput = document.querySelector('input[name="receivedFrom"]');
        const toInput = document.querySelector('input[name="receivedTo"]');
        fromInput.value = '10/01/2024 08:30';
        fromInput.dispatchEvent(new Event('input', { bubbles: true }));
        fromInput.dispatchEvent(new Event('blur', { bubbles: true }));

        toInput.value = '15/01/2024 00:00';
        toInput.dispatchEvent(new Event('input', { bubbles: true }));
        toInput.dispatchEvent(new Event('blur', { bubbles: true }));
      })()
    `);
    await sleep(300);
    await cdp.evalJS(`document.querySelector('#searchbutton_id')?.click()`);
    await sleep(500);

    const searchReq = recordedRequests.find((r) => r.pathname === '/rest/internal/user/messagelog');
    report.scenarios.datetimeValidSearchRequest = {
      searchButtonDisabledBeforeClick: await cdp.evalJS(`document.querySelector('#searchbutton_id')?.disabled`),
      receivedFromParam: searchReq?.query?.receivedFrom,
      receivedToParam: searchReq?.query?.receivedTo,
      pageParam: searchReq?.query?.page,
      pageSizeParam: searchReq?.query?.pageSize,
    };

    // 9. Test Basic Search "Active filters" banner (AdvancedFilterBehaviourDirective)
    await cdp.evalJS(`
      (() => {
        const conv = document.querySelector('#conversationid_id');
        conv.value = 'conv-test-123';
        conv.dispatchEvent(new Event('input', { bubbles: true }));
        document.querySelector('#basiclink_id')?.click();
      })()
    `);
    await sleep(300);
    report.scenarios.activeAdvancedFiltersBanner = await cdp.evalJS(`
      document.querySelector('filter-area-footer .searchArea div')?.textContent?.trim()
    `);

    // 10. Test Grid Column Picker (Show columns, toggle column, All/None links)
    await cdp.evalJS(`document.querySelector('#columnslinkoff_id')?.click()`);
    await sleep(300);
    await cdp.evalJS(`document.querySelector('mat-checkbox[id="From Party Id"] input')?.click()`);
    await sleep(300);
    const afterUncheck = await cdp.evalJS(`
      Array.from(document.querySelectorAll('ngx-datatable .datatable-header-cell-label')).map(e => e.textContent.trim())
    `);
    await cdp.evalJS(`document.querySelector('#all_id')?.click()`);
    await sleep(300);
    const afterSelectAll = await cdp.evalJS(`
      Array.from(document.querySelectorAll('ngx-datatable .datatable-header-cell-label')).map(e => e.textContent.trim())
    `);
    report.scenarios.columnPickerAfterUncheck = afterUncheck;
    report.scenarios.columnPickerSelectAll = afterSelectAll;

    // 11. Test Grid Sorting (click column header)
    recordedRequests.length = 0;
    await cdp.evalJS(`
      Array.from(document.querySelectorAll('ngx-datatable .datatable-header-cell-label'))
        .find(el => el.textContent.trim() === 'Message Id')?.click()
    `);
    await sleep(450);
    const sortReq = recordedRequests.find((r) => r.pathname === '/rest/internal/user/messagelog');
    report.scenarios.gridSorting = {
      orderBy: sortReq?.query?.orderBy,
      asc: sortReq?.query?.asc,
    };

    // 12. Test Grid Pager (click page 2 in domibus-datatable-pager)
    recordedRequests.length = 0;
    await cdp.evalJS(`
      Array.from(document.querySelectorAll('domibus-datatable-pager li.pages a'))
        .find(a => a.textContent.trim() === '2')?.click()
    `);
    await sleep(500);
    const page2Req = recordedRequests.find((r) => r.pathname === '/rest/internal/user/messagelog');
    report.scenarios.gridPaginationPage2 = {
      activePageText: await cdp.evalJS(`document.querySelector('domibus-datatable-pager li.pages.active')?.textContent?.trim()`),
      requestedPage: page2Req?.query?.page,
      requestedPageSize: page2Req?.query?.pageSize,
    };

    // 13. Test Grid Row Selection and Double-Click Details Popup
    await cdp.evalJS(`document.querySelector('ngx-datatable .datatable-body-row .datatable-body-cell')?.click()`);
    await sleep(300);
    const selectedFooterText = await cdp.evalJS(`
      document.querySelector('ngx-datatable .page-count')?.textContent?.replace(/\\s+/g, ' ').trim()
    `);
    await cdp.evalJS(`
      document.querySelector('ngx-datatable .datatable-body-row .datatable-body-cell')
        ?.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
    `);
    await sleep(500);
    const detailsDialogTitle = await cdp.evalJS(`
      document.querySelector('mat-dialog-container [mat-dialog-title], mat-dialog-container .mat-mdc-dialog-title')?.textContent?.trim()
    `);
    const detailsMessageId = await cdp.evalJS(`
      document.querySelector('mat-dialog-container input[placeholder="Message Id"], mat-dialog-container #messageid_id')?.value
    `);
    report.scenarios.gridRowSelectAndDblClick = {
      selectedFooterText,
      detailsDialogOpened: !!detailsDialogTitle,
      detailsDialogTitle,
      detailsMessageId,
    };
    await closeAnyOpenDialog(cdp);

    // 14. Message Filter page (/messagefilter) + New Message Filter Dialog
    await cdp.evalJS(`document.querySelector('#messagefilter_id')?.click()`);
    await sleep(700);
    const mfGrid = await captureGridSnapshot(cdp);
    await cdp.evalJS(`document.querySelector('#addButtonId')?.click()`);
    await sleep(450);
    const mfDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          inputs: Array.from(dlg?.querySelectorAll('input') || []).map(i => i.name || i.placeholder || (i.id && !i.id.startsWith('mat-') ? i.id : null)).filter(Boolean),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.messageFilterPage = { grid: mfGrid, newDialog: mfDialog };

    // 14b. Manage Plugins Dialog (ManageBackendsComponent) on Message Filter page
    await cdp.evalJS(`document.querySelector('#manage_backends')?.click()`);
    await sleep(450);
    report.scenarios.manageBackendsDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        const headers = Array.from(dlg?.querySelectorAll('ngx-datatable .datatable-header-cell-label') || []).map(h => h.textContent.trim());
        const rows = Array.from(dlg?.querySelectorAll('ngx-datatable .datatable-body-row') || []);
        const pluginNames = rows.map(r => r.querySelector('.datatable-body-cell')?.textContent?.trim());
        const slideToggles = dlg?.querySelectorAll('mat-slide-toggle').length || 0;
        return {
          opened: !!dlg,
          title: dlg?.querySelector('.domibusTextSmall, [mat-dialog-title], h1, h2')?.textContent?.trim(),
          headers,
          rowCount: rows.length,
          pluginNames,
          slideToggles,
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);

    // 15. ErrorLog, Alerts, Audit, JMS Date-Time Pickers & Grids + Double-Click Dialogs
    for (const page of [
      { btnId: '#errorlog_id', name: 'errorLog', fromSel: '#fromtimestamp_id', toSel: '#totimestamp_id', api: '/rest/internal/user/errorlogs', testDblClick: true },
      { btnId: '#alerts_id', name: 'alerts', fromSel: '#creationfrom_id', toSel: '#creationto_id', api: '/rest/internal/admin/alerts', testDblClick: false },
      { btnId: '#audit_id', name: 'audit', fromSel: '#from_id', toSel: '#to_id', api: '/rest/internal/admin/audit/list', needsAdvanced: true, testDblClick: false },
      { btnId: '#jmsmonitoring_id', name: 'jms', fromSel: '#jmsFromDatePicker', toSel: '#jmsToDatePicker', api: '/rest/internal/admin/jms/messages', testDblClick: true },
    ]) {
      await cdp.evalJS(`document.querySelector('${page.btnId}')?.click()`);
      await sleep(800);
      if (page.needsAdvanced) {
        await cdp.evalJS(`document.querySelector('#advancedlink_id')?.click()`);
        await sleep(300);
      }
      recordedRequests.length = 0;
      const pageState = await cdp.evalJS(`
        (() => {
          const fromInput = document.querySelector('${page.fromSel}');
          const toInput = document.querySelector('${page.toSel}');
          if (fromInput && toInput) {
            fromInput.value = '12/01/2024 09:15';
            fromInput.dispatchEvent(new Event('input', { bubbles: true }));
            fromInput.dispatchEvent(new Event('blur', { bubbles: true }));
            toInput.value = '16/01/2024 00:00';
            toInput.dispatchEvent(new Event('input', { bubbles: true }));
            toInput.dispatchEvent(new Event('blur', { bubbles: true }));
          }
          document.querySelector('#searchbutton_id')?.click();
          return {
            header: document.querySelector('page-header h1, page-header')?.textContent?.trim(),
            rowCount: document.querySelectorAll('ngx-datatable .datatable-body-row').length,
            fromVal: fromInput?.value,
            toVal: toInput?.value,
          };
        })()
      `);
      await sleep(500);
      const apiReq = recordedRequests.find((r) => r.pathname === page.api);
      report.scenarios[page.name] = {
        ...pageState,
        searchQuery: apiReq?.query || null,
      };

      if (page.testDblClick) {
        await cdp.evalJS(`
          document.querySelector('ngx-datatable .datatable-body-row .datatable-body-cell')
            ?.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
        `);
        await sleep(450);
        report.scenarios[`${page.name}DetailsDialog`] = await cdp.evalJS(`
          (() => {
            const dlg = document.querySelector('mat-dialog-container');
            return {
              opened: !!dlg,
              title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
              inputValues: Array.from(dlg?.querySelectorAll('input') || []).map(i => i.value).filter(Boolean),
            };
          })()
        `);
        await closeAnyOpenDialog(cdp);
      }
    }

    // 15b. JMS Move Dialog (MoveDialogComponent) on JMS Monitoring page
    await cdp.evalJS(`document.querySelector('#jmsMoveButtonRow0_id')?.click()`);
    await sleep(450);
    report.scenarios.jmsMoveDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          hasDestinationSelect: !!dlg?.querySelector('#jmsqueuedestination_id'),
          hasOkBtn: !!dlg?.querySelector('#messageDialogResendButton'),
          hasCancelBtn: !!dlg?.querySelector('#messageDialogCancelButton'),
        };
      })()
    `);
    await cdp.evalJS(`document.querySelector('#messageDialogCancelButton')?.click()`);
    await sleep(350);

    // 16. Expand PMode menu & test Current PMode (Ace XML editor), PMode Archive, and PMode Parties (+ PartyDetails dialog with nested grids)
    await cdp.evalJS(`document.querySelector('#pmode_id')?.closest('mat-expansion-panel-header')?.click()`);
    await sleep(400);

    await cdp.evalJS(`document.querySelector('#current_pmode_id')?.click()`);
    await sleep(800);
    report.scenarios.pmodeCurrentPage = await cdp.evalJS(`
      (() => {
        const header = document.querySelector('page-header h1, page-header')?.textContent?.trim();
        const aceEditor = document.querySelector('#editor_id.ace_editor');
        const aceText = aceEditor?.querySelector('.ace_text-layer')?.textContent?.trim();
        const uploadDisabled = document.querySelector('#uploadbutton_id')?.disabled;
        const downloadDisabled = document.querySelector('#downloadbutton_id')?.disabled;
        return {
          header,
          hasAceEditor: !!aceEditor,
          aceContainsConfiguration: !!aceText && aceText.includes('configuration'),
          uploadDisabled,
          downloadDisabled,
        };
      })()
    `);

    // 16b. PMode Upload Dialog (PmodeUploadComponent) on Current PMode page
    await cdp.evalJS(`document.querySelector('#uploadButtonId')?.click()`);
    await sleep(450);
    report.scenarios.pmodeUploadDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          hasFileInput: !!dlg?.querySelector('input#pmode[type="file"]'),
          hasDescriptionTextarea: !!dlg?.querySelector('textarea#description_id'),
          okDisabledWhenEmpty: dlg?.querySelector('#editbuttonok_id')?.disabled,
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);

    await cdp.evalJS(`document.querySelector('#pmode_archive_id')?.click()`);
    await sleep(700);
    report.scenarios.pmodeArchivePage = await captureGridSnapshot(cdp);

    // 16c. PMode Archive View Dialog (PmodeViewComponent) on double-click
    await cdp.evalJS(`
      document.querySelector('ngx-datatable .datatable-body-row .datatable-body-cell')
        ?.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
    `);
    await sleep(500);
    report.scenarios.pmodeArchiveViewDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        const textareaVal = dlg?.querySelector('textarea')?.value || '';
        return {
          opened: !!dlg,
          headerText: dlg?.querySelector('#pmodeheader_id')?.textContent?.trim(),
          textareaContainsXml: textareaVal.includes('<db:configuration'),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);

    await cdp.evalJS(`document.querySelector('#pmode_party_id')?.click()`);
    await sleep(700);
    const partyGrid = await captureGridSnapshot(cdp);
    await cdp.evalJS(`
      document.querySelector('ngx-datatable .datatable-body-row .datatable-body-cell')
        ?.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
    `);
    await sleep(500);
    const partyDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        const nestedGrids = Array.from(dlg?.querySelectorAll('ngx-datatable') || []).map(g => ({
          headers: Array.from(g.querySelectorAll('.datatable-header-cell-label')).map(h => h.textContent.trim()),
          rows: g.querySelectorAll('.datatable-body-row').length,
        }));
        return {
          opened: !!dlg,
          partyNameVal: dlg?.querySelector('#name_id')?.value,
          endPointVal: dlg?.querySelector('#endPoint_id')?.value,
          nestedGridsCount: nestedGrids.length,
          nestedGrids,
        };
      })()
    `);

    // 16d. Nested Party Identifier Details Dialog (PartyIdentifierDetailsComponent) inside PartyDetails
    await cdp.evalJS(`document.querySelector('#partydetails_addbutton_id')?.click()`);
    await sleep(450);
    report.scenarios.partyIdentifierDetailsDialog = await cdp.evalJS(`
      (() => {
        const dialogs = Array.from(document.querySelectorAll('mat-dialog-container'));
        const nestedDlg = dialogs[dialogs.length - 1];
        return {
          dialogCount: dialogs.length,
          title: nestedDlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          hasPartyIdInput: !!nestedDlg?.querySelector('#partyId_id'),
          hasPartyIdTypeInput: !!nestedDlg?.querySelector('#partyIdType_id'),
          hasPartyIdValueInput: !!nestedDlg?.querySelector('#partyIdValue_id'),
        };
      })()
    `);
    await cdp.evalJS(`
      (() => {
        const dialogs = Array.from(document.querySelectorAll('mat-dialog-container'));
        const nestedDlg = dialogs[dialogs.length - 1];
        nestedDlg?.querySelector('#editbuttoncancel_id')?.click();
      })()
    `);
    await sleep(350);
    await closeAnyOpenDialog(cdp);
    report.scenarios.pmodePartyPage = { grid: partyGrid, partyDetailsDialog: partyDialog };

    // 17. Expand Certificates menu & test Keystore, Truststore (+ expired certificate row styling & details dialog), TLS MSH, TLS Generic
    await cdp.evalJS(`document.querySelector('#truststores_id')?.closest('mat-expansion-panel-header')?.click()`);
    await sleep(400);

    await cdp.evalJS(`document.querySelector('#keystore_id')?.click()`);
    await sleep(700);
    report.scenarios.keystorePage = await captureGridSnapshot(cdp);

    await cdp.evalJS(`document.querySelector('#truststore_id')?.click()`);
    await sleep(700);
    const truststoreGrid = await captureGridSnapshot(cdp);
    const expiredRowCheck = await cdp.evalJS(`
      (() => {
        const rows = Array.from(document.querySelectorAll('ngx-datatable .datatable-body-row'));
        const row1Classes = rows[0]?.className || '';
        const row2Classes = rows[1]?.className || '';
        return {
          row1HasHighlighted: row1Classes.includes('highlighted-row'),
          row2HasHighlighted: row2Classes.includes('highlighted-row'),
          row2Color: rows[1] ? getComputedStyle(rows[1]).color : null,
        };
      })()
    `);
    await cdp.evalJS(`
      document.querySelector('ngx-datatable .datatable-body-row .datatable-body-cell')
        ?.dispatchEvent(new MouseEvent('dblclick', { bubbles: true }))
    `);
    await sleep(450);
    const certDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          aliasVal: dlg?.querySelector('#alias_id')?.value,
          subjectVal: dlg?.querySelector('#subject_id')?.value,
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.truststorePage = { grid: truststoreGrid, expiredRowCheck, certDialog };

    // 17b. TrustStore Upload Dialog (TrustStoreUploadComponent)
    await cdp.evalJS(`document.querySelector('#uploadbutton_id')?.click()`);
    await sleep(450);
    report.scenarios.truststoreUploadDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          hasFileInput: !!dlg?.querySelector('input#truststore[type="file"]'),
          hasPasswordInput: !!dlg?.querySelector('input#password_id'),
          hasAllowChangingDiskStoreCheckbox: !!dlg?.querySelector('mat-checkbox[name="allowChangingDiskStoreProps"]'),
          okDisabledWhenEmpty: dlg?.querySelector('#okbuttonupload_id')?.disabled,
        };
      })()
    `);
    await cdp.evalJS(`document.querySelector('#cancelbuttonupload_id')?.click()`);
    await sleep(350);

    await cdp.evalJS(`document.querySelector('#tls_truststore_id')?.click()`);
    await sleep(700);
    report.scenarios.tlsTruststorePage = await captureGridSnapshot(cdp);

    // 17c. Certificate Upload Dialog (CertificateUploadComponent) on TLS MSH TrustStore
    await cdp.evalJS(`document.querySelector('#addCertificate_id')?.click()`);
    await sleep(450);
    report.scenarios.certificateUploadDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          hasFileInput: !!dlg?.querySelector('input#truststore[type="file"]'),
          hasLegacyCheckbox: !!dlg?.querySelector('#legacy_id'),
          hasPartyNameInput: !!dlg?.querySelector('#partyNameid'),
          hasSecurityProfileSelect: !!dlg?.querySelector('#securityProfile_id'),
          hasCertificatePurposeSelect: !!dlg?.querySelector('#certificatePurpose_id'),
          okDisabledWhenEmpty: dlg?.querySelector('#okbuttonupload_id')?.disabled,
        };
      })()
    `);
    await cdp.evalJS(`document.querySelector('#cancelbuttonupload_id')?.click()`);
    await sleep(350);

    await cdp.evalJS(`document.querySelector('#tls_generic_truststore_id')?.click()`);
    await sleep(700);
    report.scenarios.tlsGenericTruststorePage = await captureGridSnapshot(cdp);

    // 18. Users page (/user) + New User Dialog
    await cdp.evalJS(`document.querySelector('#user_id')?.click()`);
    await sleep(700);
    const userGrid = await captureGridSnapshot(cdp);
    await cdp.evalJS(`document.querySelector('#addButtonId')?.click()`);
    await sleep(450);
    const newUserDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          inputs: Array.from(dlg?.querySelectorAll('input') || []).map(i => i.name || i.placeholder || (i.id && !i.id.startsWith('mat-') ? i.id : null)).filter(Boolean),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.usersPage = { grid: userGrid, newUserDialog };

    // 19. Plugin Users page (/pluginuser) + New Plugin User Dialog
    await cdp.evalJS(`document.querySelector('#plugin_user_id')?.click()`);
    await sleep(700);
    const pluginUserGrid = await captureGridSnapshot(cdp);
    await cdp.evalJS(`document.querySelector('#addButtonId')?.click()`);
    await sleep(450);
    const newPluginUserDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          inputs: Array.from(dlg?.querySelectorAll('input') || []).map(i => i.name || i.placeholder || (i.id && !i.id.startsWith('mat-') ? i.id : null)).filter(Boolean),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.pluginUsersPage = { grid: pluginUserGrid, newPluginUserDialog };

    // 19b. Plugin Users CERTIFICATE mode + New Certificate Plugin User Dialog (EditCertificatePluginUserFormComponent)
    await cdp.evalJS(`document.querySelector('#authType_id')?.click()`);
    await sleep(300);
    await cdp.evalJS(`
      Array.from(document.querySelectorAll('mat-option')).find(o => o.textContent.trim() === 'CERTIFICATE')?.click()
    `);
    await sleep(350);
    await cdp.evalJS(`document.querySelector('#searchbutton_id')?.click()`);
    await sleep(500);
    const certPluginUserGrid = await captureGridSnapshot(cdp);
    await cdp.evalJS(`document.querySelector('#addButtonId')?.click()`);
    await sleep(450);
    const newCertPluginUserDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('.domibusTextSmall, [mat-dialog-title], h1, h2')?.textContent?.trim(),
          inputs: Array.from(dlg?.querySelectorAll('input') || []).map(i => i.name || i.placeholder || (i.id && !i.id.startsWith('mat-') ? i.id : null)).filter(Boolean),
          hasRoleSelect: !!dlg?.querySelector('#role_id'),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.pluginUsersCertificateModeAndDialog = { grid: certPluginUserGrid, newCertPluginUserDialog };

    // 20. Connection Monitoring page (/connections) + ConnectionDetails & GlobalMonitoringSettings dialogs
    await cdp.evalJS(`document.querySelector('#connectionmonitoring_id')?.click()`);
    await sleep(800);
    report.scenarios.connectionsPage = await captureGridSnapshot(cdp);

    await cdp.evalJS(`document.querySelector('ngx-datatable .datatable-body-row button')?.click()`);
    await sleep(500);
    report.scenarios.connectionDetailsDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          partyLabel: dlg?.querySelector('.receiver-party')?.textContent?.trim(),
          sentMessageId: dlg?.querySelector('#toMessageId_id')?.value,
          receivedMessageId: dlg?.querySelector('#fromMessageId_id')?.value,
          pushTestDisabled: dlg?.querySelector('#pushTestButton_id')?.disabled,
          pullTestDisabled: dlg?.querySelector('#pullTestButton_id')?.disabled,
        };
      })()
    `);
    await cdp.evalJS(`document.querySelector('#messageLogDetailsCloseButton')?.click()`);
    await sleep(350);

    await cdp.evalJS(`document.querySelector('#globalMonitoringSettingsButtonId')?.click()`);
    await sleep(450);
    report.scenarios.globalMonitoringSettingsDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          slideToggleCount: dlg?.querySelectorAll('mat-slide-toggle').length || 0,
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);

    // 21. Logging page (/logging) + Log Level Toggle (MatButtonToggleGroup)
    await cdp.evalJS(`document.querySelector('#logging_id')?.click()`);
    await sleep(700);
    report.scenarios.loggingPage = await captureGridSnapshot(cdp);

    recordedRequests.length = 0;
    await cdp.evalJS(`
      (() => {
        const firstGroup = document.querySelector('ngx-datatable .datatable-body-row mat-button-toggle-group');
        const debugToggleBtn = Array.from(firstGroup?.querySelectorAll('mat-button-toggle button') || [])
          .find(b => b.textContent.trim() === 'DEBUG');
        debugToggleBtn?.click();
      })()
    `);
    await sleep(450);
    const logPostSubmitted = recordedRequests.some((r) => r.pathname === '/rest/internal/admin/logging/loglevel' && r.method === 'POST');
    report.scenarios.loggingLevelChange = {
      logPostSubmitted,
      checkedToggleText: await cdp.evalJS(`
        document.querySelector('ngx-datatable .datatable-body-row mat-button-toggle.mat-button-toggle-checked')?.textContent?.trim()
      `),
    };

    // 22. Properties page (/properties) + Inline Property Save & AddChildPropertiesDialogComponent
    await cdp.evalJS(`document.querySelector('#properties_id')?.click()`);
    await sleep(700);
    const propsGrid = await captureGridSnapshot(cdp);
    const propInputValues = await cdp.evalJS(`
      Array.from(document.querySelectorAll('ngx-datatable .datatable-body-row input.property-value')).map(i => ({
        value: i.value,
        disabled: i.disabled,
      }))
    `);
    report.scenarios.propertiesPage = { grid: propsGrid, propInputValues };

    recordedRequests.length = 0;
    const inlineEditResult = await cdp.evalJS(`
      (() => {
        const firstInput = document.querySelector('ngx-datatable .datatable-body-row input.property-value');
        firstInput.focus();
        firstInput.dispatchEvent(new Event('focus'));
        firstInput.value = 'DomibusUpdated';
        firstInput.dispatchEvent(new Event('input', { bubbles: true }));
        const saveBtn = document.querySelector('ngx-datatable .datatable-body-row .property-edit-buttons button');
        const saveEnabledAfterEdit = !saveBtn?.disabled;
        saveBtn?.click();
        return {
          updatedValue: firstInput.value,
          saveEnabledAfterEdit,
        };
      })()
    `);
    await sleep(450);
    const propPutSubmitted = recordedRequests.some(
      (r) => r.pathname === '/rest/internal/admin/configuration/properties/domibus.ui.title.name' && r.method === 'PUT'
    );
    await cdp.evalJS(`
      (() => {
        const addChildBtn = Array.from(document.querySelectorAll('ngx-datatable .datatable-body-row button'))
          .find(b => b.textContent.includes('note_add'));
        addChildBtn?.click();
      })()
    `);
    await sleep(450);
    const addChildDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          opened: !!dlg,
          title: dlg?.querySelector('[mat-dialog-title], .mat-mdc-dialog-title, h1, h2')?.textContent?.trim(),
          hasSuffixInput: !!dlg?.querySelector('#suffix_id'),
          hasPathField: !!dlg?.querySelector('#field_path'),
          hasEnabledSelect: !!dlg?.querySelector('#field_enabled'),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.propertiesInlineEditAndChildDialog = {
      ...inlineEditResult,
      propPutSubmitted,
      addChildDialog,
    };

    // 23. Domains page (/domains) + Domain Active Slide Toggle Confirmation Dialog
    await cdp.evalJS(`document.querySelector('#domains_id')?.click()`);
    await sleep(700);
    report.scenarios.domainsPage = await captureGridSnapshot(cdp);

    await cdp.evalJS(`
      (() => {
        const toggles = Array.from(document.querySelectorAll('ngx-datatable .datatable-body-row mat-slide-toggle'));
        const toggleEl = toggles[1]?.querySelector('button, label, input');
        toggleEl?.click();
      })()
    `);
    await sleep(450);
    report.scenarios.domainsToggleConfirmationDialog = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        const text = dlg?.textContent?.replace(/\\s+/g, ' ').trim() || '';
        return {
          opened: !!dlg,
          containsRedDomain: text.includes('Red (red)'),
          containsConfirmQuestion: text.includes('Are you sure you want to'),
          hasOkBtn: !!dlg?.querySelector('#okbuttondialog_id'),
          hasCancelBtn: !!dlg?.querySelector('#cancelbuttondialog_id'),
        };
      })()
    `);
    await cdp.evalJS(`document.querySelector('#cancelbuttondialog_id')?.click()`);
    await sleep(350);

    // 24. Cache Management page (/cachemanagement)
    await cdp.evalJS(`document.querySelector('#caches_id')?.click()`);
    await sleep(700);
    await cdp.evalJS(`document.querySelector('#cache_name_selector')?.click()`);
    await sleep(300);
    await cdp.evalJS(`document.querySelector('mat-option')?.click()`);
    await sleep(500);
    report.scenarios.cacheManagementPage = await captureGridSnapshot(cdp);

    // 25. Change Password page (/changePassword) + UserCrossFieldValidatorsDirective password mismatch & match validation
    await cdp.evalJS(`document.querySelector('#settingsmenu_id')?.click()`);
    await sleep(300);
    await cdp.evalJS(`document.querySelector('#changePassword_id')?.click()`);
    await sleep(500);
    await cdp.evalJS(`
      (() => {
        const cur = document.querySelector('#currentPassword_id');
        const nw = document.querySelector('#newPassword_id');
        const cnf = document.querySelector('#confirmation_id');
        for (const [el, val] of [[cur, 'OldPass123!'], [nw, 'NewValid123!'], [cnf, 'Mismatch123!']]) {
          el.value = val;
          el.dispatchEvent(new Event('input', { bubbles: true }));
          el.dispatchEvent(new Event('keyup', { bubbles: true }));
          el.dispatchEvent(new Event('blur', { bubbles: true }));
        }
      })()
    `);
    await sleep(450);
    const mismatchState = await cdp.evalJS(`
      (() => {
        const errors = Array.from(document.querySelectorAll('form .help-block div')).map(e => e.textContent.trim()).filter(Boolean);
        return {
          errors,
          updateBtnDisabled: document.querySelector('#editbuttonok_id')?.disabled,
        };
      })()
    `);
    await cdp.evalJS(`
      (() => {
        const cnf = document.querySelector('#confirmation_id');
        cnf.value = 'NewValid123!';
        cnf.dispatchEvent(new Event('input', { bubbles: true }));
        cnf.dispatchEvent(new Event('keyup', { bubbles: true }));
        cnf.dispatchEvent(new Event('blur', { bubbles: true }));
      })()
    `);
    await sleep(450);
    const matchState = await cdp.evalJS(`
      (() => {
        const errors = Array.from(document.querySelectorAll('form .help-block div')).map(e => e.textContent.trim()).filter(Boolean);
        return {
          errors,
          updateBtnDisabled: document.querySelector('#editbuttonok_id')?.disabled,
        };
      })()
    `);
    report.scenarios.changePasswordPageAndValidation = {
      mismatchState,
      matchState,
    };

    // 26. Session activity keep-alive throttling (while session is ACTIVE)
    recordedRequests.length = 0;
    await cdp.evalJS(`
      (() => {
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }));
        document.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
      })()
    `);
    await sleep(150);
    const keepAlivePingCountBeforeInterval = recordedRequests.filter(
      (r) => r.pathname === '/rest/internal/user/security/user/connected'
    ).length;

    recordedRequests.length = 0;
    await cdp.evalJS(`
      (() => {
        const origNow = Date.now.bind(Date);
        window.__origDateNow = origNow;
        Date.now = () => origNow() + 61000;
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'a', bubbles: true }));
        document.dispatchEvent(new MouseEvent('mousedown', { bubbles: true }));
        document.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      })()
    `);
    await sleep(200);
    await cdp.evalJS(`
      (() => {
        if (window.__origDateNow) {
          Date.now = window.__origDateNow;
          delete window.__origDateNow;
        }
      })()
    `);
    const keepAlivePingCountAfterInterval = recordedRequests.filter(
      (r) => r.pathname === '/rest/internal/user/security/user/connected'
    ).length;

    // 27. Logout & Login page (/login) form validation
    await cdp.evalJS(`document.querySelector('#settingsmenu_id')?.click()`);
    await sleep(300);
    await cdp.evalJS(`document.querySelector('#logout_id')?.click()`);
    await sleep(600);
    const loginInitial = await cdp.evalJS(`
      (() => {
        return {
          hasLoginPage: !!document.querySelector('.login-page'),
          hasUsernameInput: !!document.querySelector('#username_id'),
          hasPasswordInput: !!document.querySelector('#password_id'),
          loginBtnDisabledWhenEmpty: document.querySelector('#loginbutton_id')?.disabled,
        };
      })()
    `);
    await cdp.evalJS(`
      (() => {
        const u = document.querySelector('#username_id');
        const p = document.querySelector('#password_id');
        u.value = 'admin';
        u.dispatchEvent(new Event('input', { bubbles: true }));
        p.value = '123456';
        p.dispatchEvent(new Event('input', { bubbles: true }));
      })()
    `);
    await sleep(300);
    const loginBtnDisabledWhenFilled = await cdp.evalJS(`document.querySelector('#loginbutton_id')?.disabled`);
    report.scenarios.loginPage = {
      ...loginInitial,
      loginBtnDisabledWhenFilled,
    };

    // 28. Login & 401 Unauthorized session expiration handling on user activity
    await cdp.evalJS(`document.querySelector('#loginbutton_id')?.click()`);
    await sleep(600);
    simulateSessionExpired401 = true;
    await cdp.evalJS(`
      (() => {
        const origNow = Date.now.bind(Date);
        window.__origDateNow = origNow;
        Date.now = () => origNow() + 61000;
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'x', bubbles: true }));
      })()
    `);
    await sleep(450);
    await cdp.evalJS(`
      (() => {
        if (window.__origDateNow) {
          Date.now = window.__origDateNow;
          delete window.__origDateNow;
        }
      })()
    `);
    simulateSessionExpired401 = false;
    const expiredSessionState = await cdp.evalJS(`
      (() => {
        const dlg = document.querySelector('mat-dialog-container');
        return {
          expiredDialogOpened: !!dlg,
          sessionStateInStorage: JSON.parse(localStorage.getItem('currentSession')),
          redirectedToLogin: !!document.querySelector('.login-page'),
        };
      })()
    `);
    await closeAnyOpenDialog(cdp);
    report.scenarios.sessionKeepAliveAndExpiration = {
      keepAlivePingCountBeforeInterval,
      keepAlivePingCountAfterInterval,
      ...expiredSessionState,
    };

    fs.mkdirSync(path.dirname(outputJsonPath), { recursive: true });
    fs.writeFileSync(outputJsonPath, JSON.stringify(report, null, 2));
    console.log(`[UI-VERIFY] Saved UI verification report to ${outputJsonPath}`);

    if (fs.existsSync(baselineJsonPath)) {
      const baseline = JSON.parse(fs.readFileSync(baselineJsonPath, 'utf8'));
      let failed = false;
      for (const [key, expected] of Object.entries(baseline.scenarios)) {
        const actual = report.scenarios[key];
        if (JSON.stringify(actual) === JSON.stringify(expected)) {
          console.log(`[UI-VERIFY] PASS: ${key}`);
        } else {
          console.error(`[UI-VERIFY] FAIL: ${key}\n  Expected: ${JSON.stringify(expected)}\n  Actual:   ${JSON.stringify(actual)}`);
          failed = true;
        }
      }
      if (report.consoleErrors.length > 0 || report.pageErrors.length > 0) {
        console.error(`[UI-VERIFY] FAIL: Console/Page errors detected:`, {
          consoleErrors: report.consoleErrors,
          pageErrors: report.pageErrors,
        });
        failed = true;
      }
      if (failed) {
        process.exitCode = 1;
      } else {
        console.log(`[UI-VERIFY] SUCCESS: All ${Object.keys(baseline.scenarios).length} UI scenarios match baseline with 0 console/page errors.`);
      }
    }
  } finally {
    cdp.ws.close();
    chrome.kill('SIGKILL');
    server.close();
    try {
      fs.rmSync(userDataDir, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
    } catch (_) {}
  }
}

run().catch((err) => {
  console.error(err);
  process.exit(1);
});
