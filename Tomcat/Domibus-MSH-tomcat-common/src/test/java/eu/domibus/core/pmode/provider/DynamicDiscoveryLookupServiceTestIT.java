package eu.domibus.core.pmode.provider;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.filter.Filter;
import ch.qos.logback.core.spi.FilterReply;
import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupDao;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupHelper;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.aopalliance.intercept.MethodInterceptor;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.junit.jupiter.api.function.Executable;
import org.springframework.aop.framework.Advised;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigInteger;
import java.io.IOException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * @author Cosmin Baciu
 * @since 5.1.1
 */
public class DynamicDiscoveryLookupServiceTestIT extends AbstractTomcatTestIT {

    private static final DomibusLogger LOG = DomibusLoggerFactory.getLogger(DynamicDiscoveryLookupServiceTestIT.class);

    @Autowired
    protected DynamicDiscoveryLookupDao dynamicDiscoveryLookupDao;

    @Autowired
    protected DynamicDiscoveryLookupService dynamicDiscoveryLookupService;

    @Autowired
    protected DynamicDiscoveryLookupHelper dynamicDiscoveryLookupHelper;

    @Autowired
    private PlatformTransactionManager lookupTransactionManager;

    @Autowired
    private CertificateService certificateService;

    @BeforeEach
    public void initialize() {
        deleteAllEntriesFromDB();
        dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
    }

    @AfterEach
    public void clean() {
        deleteAllEntriesFromDB();
        dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();
    }

    protected void deleteAllEntriesFromDB() {
        //we delete all data from DB to check if the URL is retrieved from the cache
        dynamicDiscoveryLookupDao.deleteAll(dynamicDiscoveryLookupDao.findAll());
    }

    @Test
    public void saveFinalRecipientEndpoint() {
        final String finalRecipient = "0208:111";
        final String endpointUrl = "http://localhost/domibus/services/msh";
        String partyName = "myPartyName";
        String partyType = "myPartyType";
        Long certificateSerialNumber = 1111L;

        final PKIUtil pkiUtil = new PKIUtil();
        final X509Certificate partyCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(certificateSerialNumber), "CN=" + partyName + ",OU=Domibus,O=eDelivery,C=EU");
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, endpointUrl, partyName, partyType, Arrays.asList("myProcess"), partyName, partyCertificate, DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);

        final List<DynamicDiscoveryLookupEntity> dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupDao.findAll();
        assertEquals(1, dynamicDiscoveryLookupEntities.size());

        //we clear the cache
        dynamicDiscoveryLookupService.clearFinalRecipientAccessPointUrlsCache();

        //the final recipient URL should be retrieved from database and added in the cache
        assertEquals(endpointUrl, dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));

        //we delete all data from DB to check if the URL is retrieved from the cache
        deleteAllEntriesFromDB();

        //the final recipient URL should be retrieved from the cache
        assertEquals(endpointUrl, dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
    }

    /**
     * The readable lookup context must fit its column in the longest case: a 255-character domain code and the
     * five 255-character values (final recipient and its type, action, service and its type) in which every
     * character is escaped, which doubles their length.
     */
    @Test
    public void longestFinalRecipientLookupContextIsStored() {
        final String finalRecipient = "0208:longest-context";
        final String partyName = "longest-context-party";
        final String lookupKey = "c".repeat(64);
        final String longestEscapedValue = "\\|".repeat(255);
        final String longestLookupContext = String.join(" | ", "FINAL_RECIPIENT", "d".repeat(255),
                longestEscapedValue, longestEscapedValue, longestEscapedValue, longestEscapedValue, longestEscapedValue);
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17741), "CN=" + partyName + ",O=eDelivery,C=EU");

        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, "http://longest.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, lookupKey, longestLookupContext);

        assertEquals(2838, longestLookupContext.length());
        final DynamicDiscoveryLookupEntity lookup = dynamicDiscoveryLookupDao.findByFinalRecipientLookupKey(lookupKey);
        assertNotNull(lookup);
        assertEquals(longestLookupContext, lookup.getLookupContext());
    }

    @Test
    public void legacyPartyToLookupDoesNotBlockFinalRecipientDiscovery() throws IOException {
        final String finalRecipient = "0208:legacy-party-to";
        final String partyName = "legacy-party";
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17392), "CN=" + partyName + ",O=eDelivery,C=EU");
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, "http://old.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);
        // Reproduce the persisted shape written by the previous PARTY_TO implementation.
        executeInTransaction(() -> dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient)
                .setDynamicDiscoveryValueSource(DynamicDiscoveryValueSource.PARTY_TO));

        // Exercise the H2 equivalent of the inline update in domibus-sql's 5.2.2 upgrade.
        // This proves the data transition, not execution of the full MySQL/Oracle upgrade.
        final String migration = getResourceFromClasspathAsString("dynamicDiscovery/ddc-clear-legacy-party-to-recipient.sql");
        executeInTransaction(() -> em.createNativeQuery(migration).executeUpdate());
        final DynamicDiscoveryLookupEntity historicalLookup = dynamicDiscoveryLookupDao.findAll().getFirst();
        assertNull(historicalLookup.getFinalRecipientValue());
        assertNull(historicalLookup.getLookupKey(), "Do not guess a lookup context for historical rows");
        assertEquals(partyName, historicalLookup.getPartyName());
        assertEquals("http://old.example/msh", historicalLookup.getFinalRecipientUrl());

        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, "http://new.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);

        assertEquals("http://new.example/msh", dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
        assertEquals(2, dynamicDiscoveryLookupDao.findAll().size());
    }

    @Test
    public void partyToLookupUpdatesItsOwnRowAndSurvivesUrlCacheRefresh() {
        final String partyName = "party-to-update";
        final String lookupKey = "a".repeat(64);
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17393), "CN=" + partyName + ",O=eDelivery,C=EU");
        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup("0208:also-present", "http://first.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, lookupKey, null);
        final long originalId = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey).getEntityId();

        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup("0208:another-recipient", "http://updated.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, lookupKey, null);
        dynamicDiscoveryLookupService.onRefreshPMode();

        final DynamicDiscoveryLookupEntity updated = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey);
        assertEquals(originalId, updated.getEntityId());
        assertEquals(1, dynamicDiscoveryLookupDao.findAll().size());
        assertNull(updated.getFinalRecipientValue());
        assertEquals("http://updated.example/msh", dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
        assertNull(dynamicDiscoveryLookupService.getEndpointURL("0208:also-present"));
        assertNull(dynamicDiscoveryLookupService.getEndpointURL("0208:another-recipient"));

        executeInTransaction(() -> dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey)
                .setDynamicDiscoveryTime(DateUtils.addHours(new Date(), -2)));
        dynamicDiscoveryLookupService.deleteExpiredDdcLookups(DateUtils.addHours(new Date(), -1));
        assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey),
                "An expired lookup must not leave a stale URL available after cleanup");
    }

    @Test
    public void partyToContextsAndFinalRecipientKeepSeparateUrls() {
        final String partyName = "shared-party";
        final String finalRecipient = "0208:shared";
        final String firstKey = "b".repeat(64);
        final String secondKey = "c".repeat(64);
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17394), "CN=" + partyName + ",O=eDelivery,C=EU");
        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, "http://recipient.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);
        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, "http://party-first.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, firstKey, null);
        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, "http://party-second.example/msh",
                partyName, "partyType", List.of("otherProcess"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, secondKey, null);
        dynamicDiscoveryLookupService.onRefreshPMode();

        assertEquals(3, dynamicDiscoveryLookupDao.findAll().size());
        assertEquals("http://recipient.example/msh", dynamicDiscoveryLookupService.getEndpointURL(finalRecipient));
        assertEquals("http://party-first.example/msh", dynamicDiscoveryLookupService.getPartyToEndpointURL(firstKey));
        assertEquals("http://party-second.example/msh", dynamicDiscoveryLookupService.getPartyToEndpointURL(secondKey));
        assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL("d".repeat(64)),
                "A missing context must not fall back to another lookup for the same party");
    }

    @Test
    public void partyToLookupReadIsIsolatedBetweenDomains() {
        final Domain originalDomain = domainContextProvider.getCurrentDomain();
        final Domain red = new Domain("red", "red");
        final String lookupKey = UUID.randomUUID().toString();
        final String partyName = "domain-isolation-party";
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17395), "CN=" + partyName + ",O=eDelivery,C=EU");
        try {
            dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(null, "http://default.example/msh",
                    partyName, "partyType", List.of("process"), partyName, certificate,
                    DynamicDiscoveryValueSource.PARTY_TO, lookupKey, null);
            domainContextProvider.setCurrentDomain(red);
            assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
            dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(null, "http://red.example/msh",
                    partyName, "partyType", List.of("process"), partyName, certificate,
                    DynamicDiscoveryValueSource.PARTY_TO, lookupKey, null);
            assertEquals("http://red.example/msh", dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
            domainContextProvider.setCurrentDomain(originalDomain);
            assertEquals("http://default.example/msh", dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
        } finally {
            try {
                domainContextProvider.setCurrentDomain(red);
                final DynamicDiscoveryLookupEntity redLookup = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey);
                if (redLookup != null) {
                    dynamicDiscoveryLookupDao.delete(redLookup);
                }
            } finally {
                domainContextProvider.setCurrentDomain(originalDomain);
            }
        }
    }

    @Test
    public void testUniqueConstraintViolation() {
        final DynamicDiscoveryLookupEntity lookupEntity = createNewDynamicDiscoveryLookupEntityInstance();

        dynamicDiscoveryLookupDao.createOrUpdate(lookupEntity);

        //we create the same instance and we try to save it
        final DynamicDiscoveryLookupEntity lookupEntity2 = createNewDynamicDiscoveryLookupEntityInstance();

        try {
            dynamicDiscoveryLookupDao.createOrUpdate(lookupEntity2);
            fail("It should have triggered a unique constraint violation");
        } catch (DataIntegrityViolationException e) {
            //in a cluster environment, an entity for the same lookup context can be created in parallel and a unique constraint is raised
            //in case a constraint violation occurs we don't do anything because the other node added the latest data in parallel
            LOG.warn("Could not create or update lookup entity with entity id [{}]. It could be that another node updated the same entity in parallel", lookupEntity2.getEntityId(), e);
        }
    }

    /**
     * Interleaves two real transactions: after the caller reads an absent lookup, another
     * thread commits that lookup before the caller inserts it. The advice only controls
     * ordering; neither the DAO result nor the database constraint/exception is mocked.
     */
    @ParameterizedTest
    @EnumSource(value = DynamicDiscoveryValueSource.class, names = {"FINAL_RECIPIENT", "PARTY_TO"})
    public void concurrentLookupCreationPreservesCallerTransaction(DynamicDiscoveryValueSource source) {
        checkConcurrentLookupCreation(source, false, false);
    }

    @ParameterizedTest
    @CsvSource({"FINAL_RECIPIENT,true,false", "PARTY_TO,true,false",
            "FINAL_RECIPIENT,false,true", "PARTY_TO,false,true"})
    public void concurrentLookupWithDifferentDataIsNotSilentlyAccepted(DynamicDiscoveryValueSource source,
                                                                      boolean differentEndpoint, boolean differentCertificate) {
        checkConcurrentLookupCreation(source, differentEndpoint, differentCertificate);
    }

    private void checkConcurrentLookupCreation(DynamicDiscoveryValueSource source,
                                               boolean differentEndpoint, boolean differentCertificate) {
        final String finalRecipient = "0208:concurrent-lookup";
        final String lookupKey = "e".repeat(64);
        final String partyName = "concurrent-lookup-party";
        final String endpointUrl = "http://concurrent.example/msh";
        final String markerRecipient = "0208:caller-transaction";
        final String markerEndpoint = "http://before.example/msh";
        final String committedMarkerEndpoint = "http://committed.example/msh";
        final Domain domain = domainContextProvider.getCurrentDomain();
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17396), "CN=" + partyName + ",O=eDelivery,C=EU");
        final String competingEndpoint = differentEndpoint ? "http://other.example/msh" : endpointUrl;
        final X509Certificate competingCertificate = differentCertificate
                ? new PKIUtil().createCertificateWithSubject(BigInteger.valueOf(17397), "CN=" + partyName + ",O=eDelivery,C=EU")
                : certificate;
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(markerRecipient, markerEndpoint,
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);

        // A FINAL_RECIPIENT lookup is stored under its key together with the readable context of that key.
        final String lookupContext = source.isFinalRecipientLookup()
                ? "FINAL_RECIPIENT | default | " + finalRecipient + " | - | action | service | -"
                : null;
        final String readMethod = source.isPartyToLookup() ? "findByPartyToLookupKey" : "findByFinalRecipientLookupKey";
        final AtomicBoolean competingInsertStarted = new AtomicBoolean();
        final AtomicBoolean competingInsertCommitted = new AtomicBoolean();
        final MethodInterceptor concurrentInsert = invocation -> {
            final Object result = invocation.proceed();
            if (invocation.getMethod().getName().equals(readMethod)
                    && lookupKey.equals(invocation.getArguments()[0]) && result == null
                    && competingInsertStarted.compareAndSet(false, true)) {
                LOG.info("Caller read no [{}] lookup; committing competing discovery before caller insert", source);
                final Boolean committed = domainTaskExecutor.submit(() -> {
                    dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, competingEndpoint,
                            partyName, "partyType", List.of("process"), partyName, competingCertificate, source, lookupKey, lookupContext);
                    return Boolean.TRUE;
                }, domain);
                assertEquals(Boolean.TRUE, committed, "The competing transaction must commit before caller insertion");
                competingInsertCommitted.set(true);
            }
            return result;
        };
        final Advised daoProxy = (Advised) dynamicDiscoveryLookupDao;
        daoProxy.addAdvice(0, concurrentInsert);
        try {
            final TransactionTemplate callerTransaction = new TransactionTemplate(lookupTransactionManager);
            final Executable saveInCallerTransaction = () -> callerTransaction.executeWithoutResult(status -> {
                dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, endpointUrl,
                        partyName, "partyType", List.of("process"), partyName, certificate, source, lookupKey, lookupContext);
                assertTrue(competingInsertCommitted.get(), "The test must exercise a real competing insert");
                assertFalse(status.isRollbackOnly(), "A duplicate lookup must not mark the caller for rollback");
                dynamicDiscoveryLookupDao.findByFinalRecipient(markerRecipient)
                        .setFinalRecipientUrl(committedMarkerEndpoint);
            });
            final boolean conflictingMetadata = differentEndpoint || differentCertificate;
            if (conflictingMetadata) {
                final DataIntegrityViolationException conflict = assertThrows(DataIntegrityViolationException.class, saveInCallerTransaction);
                LOG.info("Concurrent [{}] lookup with different discovery data correctly rejected", source, conflict);
            } else {
                assertDoesNotThrow(saveInCallerTransaction,
                        "A concurrent insertion of identical discovery metadata must not fail the caller commit");
            }
            assertTrue(competingInsertCommitted.get(), "The competing transaction must have committed");

            assertEquals(conflictingMetadata ? markerEndpoint : committedMarkerEndpoint,
                    dynamicDiscoveryLookupDao.findByFinalRecipient(markerRecipient).getFinalRecipientUrl(),
                    "Caller work commits only when the concurrent lookup contains identical discovery data");
            final DynamicDiscoveryLookupEntity lookup = source.isPartyToLookup()
                    ? dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey)
                    : dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
            assertNotNull(lookup);
            assertEquals(partyName, lookup.getPartyName());
            assertEquals(competingEndpoint, lookup.getFinalRecipientUrl());
            assertEquals(competingCertificate.getSerialNumber().toString(), lookup.getSerial());
            assertEquals(source, lookup.getDynamicDiscoveryValueSource());
            assertEquals(2, dynamicDiscoveryLookupDao.findAll().size(), "Keep only the lookup and the caller marker");
            final String cachedUrl = source.isPartyToLookup()
                    ? dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey)
                    : dynamicDiscoveryLookupService.getEndpointURL(finalRecipient);
            assertEquals(lookup.getFinalRecipientUrl(), cachedUrl, "Routing and persisted discovery must agree");
            assertEquals(lookupKey, lookup.getLookupKey(), "The lookup is stored under the supplied key");
            assertEquals(lookupContext, lookup.getLookupContext(), "Only a FINAL_RECIPIENT lookup has a readable context");
        } finally {
            daoProxy.removeAdvice(concurrentInsert);
        }
    }

    @ParameterizedTest
    @CsvSource({"FINAL_RECIPIENT,false", "PARTY_TO,false", "FINAL_RECIPIENT,true", "PARTY_TO,true"})
    public void invalidLookupInsertIsNotSuppressed(DynamicDiscoveryValueSource source, boolean missingPartyType) {
        final String finalRecipient = "0208:invalid-lookup";
        final String lookupKey = "f".repeat(64);
        final String partyName = "invalid-lookup-party";
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17398), "CN=" + partyName + ",O=eDelivery,C=EU");
        final String endpoint = missingPartyType ? "http://example.test/msh" : "http://example.test/" + "x".repeat(10000);
        final String partyType = missingPartyType ? null : "partyType";
        final AtomicInteger lookupInserts = new AtomicInteger();
        final AtomicInteger recoveryReads = new AtomicInteger();
        // Observe real DAO calls without replacing their results or the database exception.
        final MethodInterceptor observeLookupRecovery = invocation -> {
            final String methodName = invocation.getMethod().getName();
            if ("createInNewTransaction".equals(methodName)) {
                lookupInserts.incrementAndGet();
            }
            if ("findByFinalRecipientInNewTransaction".equals(methodName)
                    || "findByFinalRecipientLookupKeyInNewTransaction".equals(methodName)
                    || "findByPartyToLookupKeyInNewTransaction".equals(methodName)) {
                recoveryReads.incrementAndGet();
            }
            return invocation.proceed();
        };
        final Advised daoProxy = (Advised) dynamicDiscoveryLookupDao;
        daoProxy.addAdvice(0, observeLookupRecovery);
        try {
            final DataIntegrityViolationException failure = assertThrows(DataIntegrityViolationException.class,
                    () -> dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, endpoint,
                            partyName, partyType, List.of("process"), partyName, certificate, source, lookupKey, null));
            LOG.info("Invalid [{}] discovery data (missing party type [{}]) correctly rejected by the database, not treated as a duplicate",
                    source, missingPartyType, failure);
            assertEquals(1, lookupInserts.get(), "The observer must see the real lookup insertion attempt");
            assertEquals(0, recoveryReads.get(), "Non-duplicate integrity errors must not trigger either recovery read");
            if (missingPartyType) {
                final ConstraintViolationException constraintFailure = ExceptionUtils.throwableOfType(failure, ConstraintViolationException.class);
                assertNotNull(constraintFailure, "The database must report a Hibernate constraint violation");
                assertEquals(ConstraintViolationException.ConstraintKind.OTHER, constraintFailure.getKind(),
                        "The NOT NULL violation must exercise a non-unique Hibernate constraint violation");
            }
            assertTrue(dynamicDiscoveryLookupDao.findAll().isEmpty());
            assertNull(dynamicDiscoveryLookupService.getEndpointURL(finalRecipient), "Failed insert must not populate URL cache");
            assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
        } finally {
            daoProxy.removeAdvice(observeLookupRecovery);
        }
    }

    @ParameterizedTest
    @CsvSource({"FINAL_RECIPIENT,false", "PARTY_TO,false", "FINAL_RECIPIENT,true", "PARTY_TO,true"})
    public void existingLookupUpdateKeepsCallerTransaction(DynamicDiscoveryValueSource source, boolean rollback) {
        final String finalRecipient = "0208:update-transaction";
        final String lookupKey = "a".repeat(64);
        final String partyName = "update-transaction-party";
        final String originalEndpoint = "http://original.example/msh";
        final String updatedEndpoint = "http://updated.example/msh";
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17399), "CN=" + partyName + ",O=eDelivery,C=EU");
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, originalEndpoint,
                partyName, "partyType", List.of("process"), partyName, certificate, source, lookupKey, null);
        final long lookupId = dynamicDiscoveryLookupDao.findAll().getFirst().getEntityId();

        new TransactionTemplate(lookupTransactionManager).executeWithoutResult(status -> {
            dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, updatedEndpoint,
                    partyName, "partyType", List.of("process"), partyName, certificate, source, lookupKey, null);
            if (rollback) {
                status.setRollbackOnly();
            }
        });

        final List<DynamicDiscoveryLookupEntity> lookups = dynamicDiscoveryLookupDao.findAll();
        assertEquals(1, lookups.size());
        assertEquals(lookupId, lookups.getFirst().getEntityId());
        assertEquals(rollback ? originalEndpoint : updatedEndpoint, lookups.getFirst().getFinalRecipientUrl(),
                "Existing lookup updates must still commit/roll back with the caller");
    }

    @ParameterizedTest
    @ValueSource(ints = {1000, 1001, 2001})
    public void fingerprintQueriesPreserveAllResultsAcrossOracleSizedBatches(int partyCount) {
        final Date cutoff = new Date(1700000000000L);
        final Date expired = new Date(cutoff.getTime() - 1000);
        final PKIUtil pkiUtil = new PKIUtil();
        final X509Certificate firstCertificate = pkiUtil.createCertificateWithSubject(
                BigInteger.valueOf(1756901), "CN=bulk-sign-first,O=eDelivery,C=EU");
        final X509Certificate secondCertificate = pkiUtil.createCertificateWithSubject(
                BigInteger.valueOf(1756902), "CN=bulk-sign-second,O=eDelivery,C=EU");
        final X509Certificate nonExpiredCertificate = pkiUtil.createCertificateWithSubject(
                BigInteger.valueOf(1756903), "CN=bulk-sign-second,O=eDelivery,C=EU");
        final String firstFingerprint = certificateService.extractFingerprints(firstCertificate);
        final String secondFingerprint = certificateService.extractFingerprints(secondCertificate);
        final String nonExpiredFingerprint = certificateService.extractFingerprints(nonExpiredCertificate);
        assertNotEquals(firstFingerprint, secondFingerprint);
        final List<String> partyNames = new ArrayList<>();
        final Map<String, Set<String>> expectedAll = new HashMap<>();
        final Map<String, Set<String>> expectedExpired = new HashMap<>();
        for (int index = 0; index < partyCount; index++) {
            final String partyName = "fingerprint-batch-" + index;
            partyNames.add(partyName);
            dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime("0208:batch-" + index, "http://example.test/msh",
                    partyName, "partyType", List.of("process"), "bulk-sign-first", firstCertificate,
                    DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);
            expectedAll.put(partyName, new HashSet<>(Set.of(firstFingerprint)));
            expectedExpired.put(partyName, new HashSet<>(Set.of(firstFingerprint)));
        }
        executeInTransaction(() -> {
            for (DynamicDiscoveryLookupEntity lookup : dynamicDiscoveryLookupDao.findAll()) {
                lookup.setDynamicDiscoveryTime(expired);
            }
        });
        // A second discovery source and fingerprint must survive at both sides of the batch boundary.
        for (int index : new int[]{998, 999, partyCount - 1}) {
            final String partyName = partyNames.get(index);
            saveFingerprintProjectionPartyToLookup("expired-" + index, partyName, secondCertificate, expired);
            expectedAll.get(partyName).add(secondFingerprint);
            expectedExpired.get(partyName).add(secondFingerprint);
        }
        final Date[] nonExpiredTimes = {cutoff, new Date(cutoff.getTime() + 1000), null};
        for (int index = 0; index < nonExpiredTimes.length; index++) {
            final String partyName = partyNames.get(index);
            saveFingerprintProjectionPartyToLookup("non-expired-" + index, partyName, nonExpiredCertificate, nonExpiredTimes[index]);
            expectedAll.get(partyName).add(nonExpiredFingerprint);
            final String lastPartyName = partyNames.get(partyCount - 1);
            saveFingerprintProjectionPartyToLookup("last-non-expired-" + index, lastPartyName, nonExpiredCertificate, nonExpiredTimes[index]);
            expectedAll.get(lastPartyName).add(nonExpiredFingerprint);
        }
        // Duplicates across batches must not lose fingerprints; unknown names must not create results.
        partyNames.add(partyNames.get(999));
        partyNames.add("unknown-party");
        saveFingerprintProjectionPartyToLookup("unrequested", "unrequested-party", secondCertificate, expired);

        final Set<Long> expectedLookupIds = new HashSet<>();
        for (DynamicDiscoveryLookupEntity lookup : dynamicDiscoveryLookupDao.findAll()) {
            if (expectedAll.containsKey(lookup.getPartyName())) {
                expectedLookupIds.add(lookup.getEntityId());
            }
        }
        final Logger sqlLogger = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
        final Level originalLevel = sqlLogger.getLevel();
        final ListAppender<ILoggingEvent> sqlAppender = new ListAppender<>();
        final Thread testThread = Thread.currentThread();
        // The SQL logger is shared with scheduler threads; capture only this test's database calls.
        sqlAppender.addFilter(new Filter<ILoggingEvent>() {
            @Override
            public FilterReply decide(ILoggingEvent event) {
                return Thread.currentThread() == testThread ? FilterReply.NEUTRAL : FilterReply.DENY;
            }
        });
        sqlAppender.start();
        sqlLogger.setLevel(Level.DEBUG);
        sqlLogger.addAppender(sqlAppender);
        try {
            assertTrue(dynamicDiscoveryLookupDao.findCertificateFingerprintsByPartyNames(List.of()).isEmpty());
            assertTrue(dynamicDiscoveryLookupDao.findExpiredCertificateFingerprints(List.of(), cutoff).isEmpty());
            assertTrue(dynamicDiscoveryLookupDao.findByPartyNames(List.of()).isEmpty());
            assertTrue(sqlAppender.list.isEmpty(), "Empty selection must not query the database");
            assertEquals(expectedAll, dynamicDiscoveryLookupDao.findCertificateFingerprintsByPartyNames(partyNames));
            assertOracleSizedFingerprintQueries(sqlAppender.list, partyNames.size());
            sqlAppender.list.clear();
            assertEquals(expectedExpired, dynamicDiscoveryLookupDao.findExpiredCertificateFingerprints(partyNames, cutoff));
            assertOracleSizedFingerprintQueries(sqlAppender.list, partyNames.size());
            sqlAppender.list.clear();
            final Set<Long> actualLookupIds = new HashSet<>();
            for (DynamicDiscoveryLookupEntity lookup : dynamicDiscoveryLookupDao.findByPartyNames(partyNames)) {
                actualLookupIds.add(lookup.getEntityId());
            }
            assertEquals(expectedLookupIds, actualLookupIds, "Removal selection must include both sources and undated rows, but exclude other parties");
            assertOracleSizedFingerprintQueries(sqlAppender.list, partyNames.size());
            LOG.info("Verified complete fingerprint and removal selection for [{}] parties, including both lookup sources", partyCount);
        } finally {
            sqlLogger.detachAppender(sqlAppender);
            sqlLogger.setLevel(originalLevel);
            sqlAppender.stop();
        }
    }

    private void saveFingerprintProjectionPartyToLookup(String lookupKey, String partyName,
                                                       X509Certificate certificate, Date discoveryTime) {
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(null, "http://example.test/msh",
                partyName, "partyType", List.of("process"), "bulk-sign-second", certificate,
                DynamicDiscoveryValueSource.PARTY_TO, lookupKey, null);
        executeInTransaction(() -> dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey)
                .setDynamicDiscoveryTime(discoveryTime));
    }

    private void assertOracleSizedFingerprintQueries(List<ILoggingEvent> sqlEvents, int requestedNames) {
        final Pattern inPredicate = Pattern.compile("(?i)\\bin\\s*\\(([^)]*)\\)");
        int totalNames = 0;
        final List<Long> predicateSizes = new ArrayList<>();
        for (ILoggingEvent event : sqlEvents) {
            final Matcher matcher = inPredicate.matcher(event.getFormattedMessage());
            while (matcher.find()) {
                final long namesInPredicate = matcher.group(1).chars().filter(character -> character == '?').count();
                predicateSizes.add(namesInPredicate);
                totalNames += namesInPredicate;
                assertTrue(namesInPredicate <= 1000, "Oracle/JEE8 cannot execute an IN predicate with " + namesInPredicate + " names");
            }
        }
        assertEquals(requestedNames, totalNames, "Captured SQL must include every requested name across the batches");
        LOG.info("Fingerprint projection SQL IN sizes [{}] for [{}] requested names", predicateSizes, requestedNames);
    }

    protected DynamicDiscoveryLookupEntity createNewDynamicDiscoveryLookupEntityInstance() {
        String finalRecipientValue = "myFinalRecipient";
        final String endpointUrl = "http://localhost/domibus/services/msh";
        String partyName = "myPartyName";
        String partyType = "myPartyType";
        String certificateSerialNumber = "1111";
        final List<String> myProcess = Arrays.asList("myProcess");
        String issuerSubject = "myIssuer";
        String cn = "myCn";
        String subject = "mySubject";
        String serial = "mySerial";
        String fingerprint = "myFingerprint";
        Date dynamicDiscoveryTime = new Date();

        DynamicDiscoveryLookupEntity result = new DynamicDiscoveryLookupEntity();
        result.setFinalRecipientValue(finalRecipientValue);
        result.setFinalRecipientUrl(endpointUrl);
        result.setPartyName(partyName);
        result.setPartyType(partyType);
        result.setSerial(certificateSerialNumber);
        result.setPartyProcesses(myProcess);
        result.setIssuerSubject(issuerSubject);
        result.setCn(cn);
        result.setSubject(subject);
        result.setSerial(serial);
        result.setFingerprint(fingerprint);
        result.setDynamicDiscoveryTime(dynamicDiscoveryTime);
        // One lookup is allowed per lookup context; the key is what the unique constraint protects.
        result.setLookupKey("1".repeat(64));

        return result;
    }

    @Test
    public void deleteFinalRecipients() {
        final String finalRecipient = "0208:111";
        final String endpointUrl = "http://localhost/domibus/services/msh";
        String partyName = "myPartyName";
        String partyType = "myPartyType";
        Long certificateSerialNumber = 1111L;

        final PKIUtil pkiUtil = new PKIUtil();
        final X509Certificate partyCertificate = pkiUtil.createCertificateWithSubject(BigInteger.valueOf(certificateSerialNumber), "CN=" + partyName + ",OU=Domibus,O=eDelivery,C=EU");
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, endpointUrl, partyName, partyType, Arrays.asList("myProcess"), partyName, partyCertificate, DynamicDiscoveryValueSource.FINAL_RECIPIENT, null, null);


        //we set the DDC time for the finalRecipient to 2h ago so that it's expired
        Date ddcTimeFinalRecipient = DateUtils.addHours(new Date(), 2 * -1);
        setDynamicDiscoveryTime(finalRecipient, ddcTimeFinalRecipient);

        List<DynamicDiscoveryLookupEntity> dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupDao.findAll();
        assertEquals(1, dynamicDiscoveryLookupEntities.size());

        dynamicDiscoveryLookupService.deleteExpiredDdcLookups(new Date());

        dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupDao.findAll();
        assertEquals(0, dynamicDiscoveryLookupEntities.size());
    }

    protected void setDynamicDiscoveryTime(String finalRecipient, Date date) {
        final DynamicDiscoveryLookupEntity finalRecipient1Entity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
        finalRecipient1Entity.setDynamicDiscoveryTime(date);
        dynamicDiscoveryLookupDao.createOrUpdate(finalRecipient1Entity);
    }
}
