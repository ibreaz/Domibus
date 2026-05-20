package eu.domibus.web.rest;

import com.google.common.collect.Lists;
import com.google.common.collect.Sets;
import eu.domibus.api.multitenancy.DomainContextProvider;
import eu.domibus.api.party.Party;
import eu.domibus.api.party.PartyService;
import eu.domibus.api.pki.CertificateService;
import eu.domibus.api.pki.MultiDomainCryptoService;
import eu.domibus.api.security.TrustStoreEntry;
import eu.domibus.core.converter.PartyCoreMapper;
import eu.domibus.core.csv.CsvServiceImpl;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.party.CertificateContentRo;
import eu.domibus.core.party.IdentifierRo;
import eu.domibus.core.party.PartyResponseRo;
import eu.domibus.core.party.ProcessRo;
import eu.domibus.core.pmode.validation.PModeValidationHelper;
import eu.domibus.web.rest.ro.PartyFilterRequestRO;
import eu.domibus.web.rest.ro.TrustStoreRO;
import eu.domibus.web.rest.ro.ValidationResponseRO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.security.cert.X509Certificate;
import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/**
 * @author Thomas Dussart
 * @since 4.0
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PartyResourceTest {

    @Mock
    private PartyCoreMapper partyConverter;

    @Mock
    private PartyService partyService;

    @InjectMocks
    private PartyResource partyResource;

    @Mock
    private CsvServiceImpl csvServiceImpl;

    @Mock
    protected MultiDomainCryptoService multiDomainCertificateProvider;

    @Mock
    protected DomainContextProvider domainProvider;

    @Mock
    private CertificateService certificateService;

    @Mock
    PModeValidationHelper pModeValidationHelper;

    @Test
    @Disabled("EDELIVERY-16641")
    public void listParties() throws Exception {
        final String name = "name";
        final String endPoint = "endPoint";
        final String partyId = "partyId";
        final String processName = "processName";
        final int pageStart = 0;
        final int pageSize = 1;

        final PartyResponseRo partyResponseRo = new PartyResponseRo();
        partyResponseRo.setIdentifiers(Sets.newHashSet(new IdentifierRo()));
        partyResponseRo.setProcessesWithPartyAsInitiator(Lists.newArrayList(new ProcessRo()));
        partyResponseRo.setProcessesWithPartyAsResponder(Lists.newArrayList(new ProcessRo()));

        final List<PartyResponseRo> partyResponseRos = Lists.newArrayList(partyResponseRo);

        when(partyConverter.partyListToPartyResponseRoList(any())).thenReturn(partyResponseRos);
        partyResource.listParties(new PartyFilterRequestRO() {
            {
                setName(name);
                setEndPoint(endPoint);
                setPartyId(partyId);
                setProcess(processName);
                setPageStart(pageStart);
                setPageSize(pageSize);
            }
        });
        verify(partyService).getParties(name, null, endPoint, partyId, processName, pageStart, pageSize);

        verify(partyResource).flattenIdentifiers(partyResponseRos);

        verify(partyResource).flattenProcesses(partyResponseRos);

        verify(partyConverter).partyListToPartyResponseRoList(any());

        verify(partyResource).flattenIdentifiers(any());
        verify(partyResource).flattenProcesses(any());
    }

    @Test
    public void flattenIdentifiers() throws Exception {
        PartyResponseRo partyResponseRo = new PartyResponseRo();

        IdentifierRo firstId = new IdentifierRo();
        firstId.setPartyId("blue");

        IdentifierRo secondId = new IdentifierRo();
        secondId.setPartyId("pale blue");

        partyResponseRo.setIdentifiers(Sets.newHashSet(firstId, secondId));

        partyResource.flattenIdentifiers(Lists.newArrayList(partyResponseRo));
        assertEquals("blue, pale blue", partyResponseRo.getJoinedIdentifiers());
    }

    @Test
    public void flattenProcesses() throws Exception {

        PartyResponseRo partyResponseRo = new PartyResponseRo();

        ProcessRo firstProcess = new ProcessRo();
        firstProcess.setName("tc1");
        firstProcess.setEntityId("tc1");

        ProcessRo secondProcess = new ProcessRo();
        secondProcess.setName("tc2");
        secondProcess.setEntityId("tc2");

        ProcessRo thirdProcess = new ProcessRo();
        thirdProcess.setName("tc3");
        thirdProcess.setEntityId("tc3");

        partyResponseRo.setProcessesWithPartyAsInitiator(Lists.newArrayList(firstProcess, thirdProcess));
        partyResponseRo.setProcessesWithPartyAsResponder(Lists.newArrayList(secondProcess, thirdProcess));

        partyResource.flattenProcesses(Lists.newArrayList(partyResponseRo));
        assertEquals("tc1(I), tc2(R), tc3(IR)", partyResponseRo.getJoinedProcesses());

    }

    @Test
    public void listProcesses() {
        final ProcessRo proc1 = new ProcessRo();
        proc1.setName("process 1");
        final ProcessRo proc2 = new ProcessRo();
        proc1.setName("process 2");
        final List<ProcessRo> procs = Lists.newArrayList(proc1, proc2);
        when(partyConverter.processAPIListToProcessRoList(any())).thenReturn(procs);

        partyResource.listProcesses();
        verify(partyService).getAllProcesses();
        verify(partyConverter).processAPIListToProcessRoList(any());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void getCertificateForParty() throws Exception {
        final Date date = new Date();
        final TrustStoreEntry tre = new TrustStoreEntry("name", "subject", "issuer", date, date);
        final TrustStoreRO tr = new TrustStoreRO();
        tr.setName("name");
        tr.setSubject("subject");
        tr.setIssuer("issuer");
        tr.setValidFrom(date);
        tr.setValidUntil(date);
        final String partyName = "party1";
        when(partyConverter.trustStoreEntryToTrustStoreRO(any())).thenReturn(tr);

        partyResource.getCertificateForParty(partyName);
        verify(certificateService).createTrustStoreEntry(any(X509Certificate.class), eq(partyName));
        verify(partyConverter).trustStoreEntryToTrustStoreRO(any());
    }

    @Test
    public void convertCertificateContent() throws Exception {
        final Date date = new Date();
        final TrustStoreEntry tre = new TrustStoreEntry("name", "subject", "issuer", date, date);
        final TrustStoreRO tr = new TrustStoreRO();
        tr.setName("name");
        tr.setSubject("subject");
        tr.setIssuer("issuer");
        tr.setValidFrom(date);
        tr.setValidUntil(date);
        final String partyName = "party1";
        final String certContent = "content";

        CertificateContentRo cert = new CertificateContentRo();
        cert.setContent(certContent);
        when(partyConverter.trustStoreEntryToTrustStoreRO(any())).thenReturn(tr);
        when(certificateService.convertCertificateContent(any())).thenReturn(tre);

        TrustStoreRO res = partyResource.convertCertificateContent(partyName, cert);

        assertEquals(res, tr);
        verify(partyConverter).trustStoreEntryToTrustStoreRO(any());

        verify(certificateService).convertCertificateContent(any());
    }


    @Test
    @Disabled("EDELIVERY-16641")
    public void testGetCsv() throws EbMS3Exception {
        // Given
        String name = "";
        String endpoint = null;
        String partyId = null;
        String process = null;
        List<PartyResponseRo> partyResponseRoList = new ArrayList<>();
        String mockCsvResult = "csv";
        PartyFilterRequestRO req = new PartyFilterRequestRO();
        req.setName(name);
        req.setEndPoint(endpoint);
        req.setPartyId(partyId);
        req.setProcess(process);
        when(partyResource.listParties(req)).thenReturn(partyResponseRoList);
        when(csvServiceImpl.exportToCSV(eq(partyResponseRoList), eq(PartyResponseRo.class), anyMap(), anyList())).thenReturn(mockCsvResult);

        // When
        final ResponseEntity<String> csv = partyResource.getCsv(req);

        // Then
        Assertions.assertEquals(HttpStatus.OK, csv.getStatusCode());
        Assertions.assertEquals(mockCsvResult, csv.getBody());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void testUpdateParties() {
        // Given
        PartyResponseRo partyResponseRo = new PartyResponseRo();
        partyResponseRo.setIdentifiers(new HashSet<>());
        List<PartyResponseRo> partiesRo = Arrays.asList(partyResponseRo);
        Party party = new Party();

        List<Party> partyList = Arrays.asList(party);

        when(partyConverter.partyResponseRoListToPartyList(partiesRo)).thenReturn(partyList);

        // When
        final ValidationResponseRO response = partyResource.updateParties(partiesRo);

        // Then
        Assertions.assertEquals(0, response.getIssues().size());
        verify(partyService).updateParties(eq(partyList), anyMap());
    }

}
