package eu.domibus.ext.rest;

import eu.domibus.ext.domain.PartyDTO;
import eu.domibus.ext.domain.PartyFilterRequestDTO;
import eu.domibus.ext.domain.archive.BatchDTO;
import eu.domibus.ext.exceptions.DomibusErrorCode;
import eu.domibus.ext.exceptions.PartyExtServiceException;
import eu.domibus.ext.rest.error.ExtExceptionHelper;
import eu.domibus.ext.services.PartyExtService;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import static org.mockito.Mockito.*;

/**
 * @author Catalin Enache
 * @since 4.2
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class PartyExtResourceTest {

    @InjectMocks
    PartyExtResource partyExtResource;

    @Mock
    PartyExtService partyExtService;

    @Mock
    ExtExceptionHelper extExceptionHelper;

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_listParties(final @Mock PartyFilterRequestDTO partyFilterRequestDTO) {
        final String partyName = "domibus-blue";
        when(partyFilterRequestDTO.getPageStart()).thenReturn(1);
        when(partyFilterRequestDTO.getPageSize()).thenReturn(12);
        when(partyFilterRequestDTO.getName()).thenReturn(partyName);

        //tested method
        partyExtResource.listParties(partyFilterRequestDTO);
        String partyNameActual;
        int pageStartActual, pageSizeActual;
//        Assertions.assertEquals(partyName, partyNameActual);
//        Assertions.assertEquals(1, pageStartActual);
//        Assertions.assertEquals(12, pageSizeActual);
        verify(partyExtService).getParties(eq(partyNameActual = any()), eq(false),
                anyString(), anyString(),
                anyString(), eq(pageStartActual = any()), eq(pageSizeActual = any()));


    }

    @Test
    public void test_createParty(final @Mock PartyDTO partyDTO) {
        //tested method
        partyExtResource.createParty(partyDTO);
        verify(partyExtService).createParty(partyDTO);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_createParty_Exception(final @Mock PartyDTO partyDTO) {

//        when(partyExtService.createParty(partyDTO)).thenThrow(new PartyExtServiceException(DomibusErrorCode.DOM_001, "test"));

        //tested method
        try {
            partyExtResource.createParty(partyDTO);
        } catch (Exception e) {
            Assertions.assertTrue(e instanceof PartyExtServiceException);
        }
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_deleteParty() {
        final String partyName = "domibus-red";

        //tested method
        partyExtResource.deleteParty(partyName);
        String partyNameActual;
//        Assertions.assertEquals(partyName, partyNameActual);
        verify(partyExtService).deleteParty(partyNameActual = any());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_getCertificateForParty() {
        final String partyName = "domibus-red";

        //tested method
        partyExtResource.getCertificateForParty(partyName);
        String partyNameActual;
//        Assertions.assertEquals(partyName, partyNameActual);
        verify(partyExtService).getPartyCertificateFromTruststore(partyNameActual = any());
    }

    @Test
    public void test_getCertificateForParty_NotFound() {
        final String partyName = "domibus-red";
        when(partyExtService.getPartyCertificateFromTruststore(partyName)).thenReturn(null);

        //tested method
        partyExtResource.getCertificateForParty(partyName);
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_listProcesses(final @Mock PartyFilterRequestDTO partyFilterRequestDTO) {
        final String partyName = "domibus-blue";
        when(partyFilterRequestDTO.getName()).thenReturn(partyName);

        //tested method
        partyExtResource.listParties(partyFilterRequestDTO);
        String partyNameActual;
//        Assertions.assertEquals(partyName, partyNameActual);
        verify(partyExtService).getParties(eq(partyNameActual = any()), eq(false), anyString(),
                anyString(), anyString(), anyInt(), anyInt());
    }

    @Test
    @Disabled("EDELIVERY-16641")
    public void test_updateParties(final @Mock PartyDTO partyDTO) {

        //tested method
        partyExtResource.updateParty(partyDTO);
        PartyDTO partyDTOActual;
//        Assertions.assertNotNull(partyDTOActual);
        verify(partyExtService).updateParty(partyDTOActual = any());
    }

    @Test
    public void test_handlePartyExtServiceException() {

        //tested method
        PartyExtServiceException e = new PartyExtServiceException(new Throwable());
        partyExtResource.handlePartyExtServiceException(e);
        verify(extExceptionHelper).handleExtException(e);
    }
}
