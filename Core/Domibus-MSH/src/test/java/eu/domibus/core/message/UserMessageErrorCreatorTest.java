package eu.domibus.core.message;

import eu.domibus.common.ErrorCode;
import eu.domibus.core.ebms3.EbMS3Exception;
import eu.domibus.core.ebms3.EbMS3ExceptionBuilder;

import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static eu.domibus.common.ErrorCode.EBMS_0001;

@ExtendWith(MockitoExtension.class)
public class UserMessageErrorCreatorTest {

    @InjectMocks
    UserMessageErrorCreator userMessageErrorCreator;

    @Test
    public void createErrorResultTest() {
        EbMS3Exception refToMessageId = EbMS3ExceptionBuilder.getInstance().ebMS3ErrorCode(ErrorCode.EbMS3ErrorCode.EBMS_0002).refToMessageId("refToMessageId").build();
        //when
        Assertions.assertNotNull(userMessageErrorCreator.createErrorResult(refToMessageId));
        // No verifications needed as there are no side effects or mocks
    }

}
