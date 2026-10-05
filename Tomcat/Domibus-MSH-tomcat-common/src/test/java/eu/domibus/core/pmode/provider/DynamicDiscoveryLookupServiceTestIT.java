package eu.domibus.core.pmode.provider;

import eu.domibus.AbstractTomcatTestIT;
import eu.domibus.api.dynamicdyscovery.DynamicDiscoveryLookupEntity;
import eu.domibus.api.model.DynamicDiscoveryValueSource;
import eu.domibus.api.multitenancy.Domain;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupDao;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupHelper;
import eu.domibus.core.pmode.provider.dynamicdiscovery.DynamicDiscoveryLookupService;
import eu.domibus.logging.DomibusLogger;
import eu.domibus.logging.DomibusLoggerFactory;
import eu.domibus.test.common.PKIUtil;
import org.apache.commons.lang3.time.DateUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigInteger;
import java.io.IOException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.UUID;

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
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, endpointUrl, partyName, partyType, Arrays.asList("myProcess"), partyName, partyCertificate, DynamicDiscoveryValueSource.FINAL_RECIPIENT, null);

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

    @Test
    public void legacyPartyToLookupDoesNotBlockFinalRecipientDiscovery() throws IOException {
        final String finalRecipient = "0208:legacy-party-to";
        final String partyName = "legacy-party";
        final X509Certificate certificate = new PKIUtil().createCertificateWithSubject(
                BigInteger.valueOf(17392), "CN=" + partyName + ",O=eDelivery,C=EU");
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, "http://old.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null);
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
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null);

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
                DynamicDiscoveryValueSource.PARTY_TO, lookupKey);
        final long originalId = dynamicDiscoveryLookupDao.findByPartyToLookupKey(lookupKey).getEntityId();

        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup("0208:another-recipient", "http://updated.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, lookupKey);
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
        dynamicDiscoveryLookupService.deleteExpiredDdcFinalRecipients(DateUtils.addHours(new Date(), -1));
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
                DynamicDiscoveryValueSource.FINAL_RECIPIENT, null);
        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, "http://party-first.example/msh",
                partyName, "partyType", List.of("process"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, firstKey);
        dynamicDiscoveryLookupService.afterDynamicDiscoveryLookup(finalRecipient, "http://party-second.example/msh",
                partyName, "partyType", List.of("otherProcess"), partyName, certificate,
                DynamicDiscoveryValueSource.PARTY_TO, secondKey);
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
                    DynamicDiscoveryValueSource.PARTY_TO, lookupKey);
            domainContextProvider.setCurrentDomain(red);
            assertNull(dynamicDiscoveryLookupService.getPartyToEndpointURL(lookupKey));
            dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(null, "http://red.example/msh",
                    partyName, "partyType", List.of("process"), partyName, certificate,
                    DynamicDiscoveryValueSource.PARTY_TO, lookupKey);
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
            //in a cluster environment, an entity associated for a final recipient can be created in parallel and a unique constraint is raised
            //in case a constraint violation occurs we don't do anything because the other node added the latest data in parallel
            LOG.warn("Could not create or update lookup entity with entity id [{}]. It could be that another node updated the same entity in parallel", lookupEntity2.getEntityId(), e);
        }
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
        dynamicDiscoveryLookupHelper.saveDynamicDiscoveryLookupTime(finalRecipient, endpointUrl, partyName, partyType, Arrays.asList("myProcess"), partyName, partyCertificate, DynamicDiscoveryValueSource.FINAL_RECIPIENT, null);


        //we set the DDC time for the finalRecipient to 2h ago so that it's expired
        Date ddcTimeFinalRecipient = DateUtils.addHours(new Date(), 2 * -1);
        setDynamicDiscoveryTime(finalRecipient, ddcTimeFinalRecipient);

        List<DynamicDiscoveryLookupEntity> dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupDao.findAll();
        assertEquals(1, dynamicDiscoveryLookupEntities.size());

        dynamicDiscoveryLookupService.deleteExpiredDdcFinalRecipients(new Date());

        dynamicDiscoveryLookupEntities = dynamicDiscoveryLookupDao.findAll();
        assertEquals(0, dynamicDiscoveryLookupEntities.size());
    }

    protected void setDynamicDiscoveryTime(String finalRecipient, Date date) {
        final DynamicDiscoveryLookupEntity finalRecipient1Entity = dynamicDiscoveryLookupDao.findByFinalRecipient(finalRecipient);
        finalRecipient1Entity.setDynamicDiscoveryTime(date);
        dynamicDiscoveryLookupDao.createOrUpdate(finalRecipient1Entity);
    }
}
