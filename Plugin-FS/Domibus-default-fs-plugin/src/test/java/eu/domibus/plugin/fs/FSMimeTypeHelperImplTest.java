package eu.domibus.plugin.fs;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * @author FERNANDES Henrique, GONCALVES Bruno
 */
@ExtendWith(MockitoExtension.class) @MockitoSettings(strictness = Strictness.WARN)
public class FSMimeTypeHelperImplTest {

    @InjectMocks
    protected FSMimeTypeHelperImpl fsMimeTypeHelper;
    
    public FSMimeTypeHelperImplTest() {
    }

    @Test
    public void testGetMimeType_Text() {
        String result = fsMimeTypeHelper.getMimeType("file.txt");
        
        Assertions.assertEquals("text/plain", result);
    }
    
    @Test
    public void testGetMimeType_Xml() {
        String result = fsMimeTypeHelper.getMimeType("file.xml");
        
        Assertions.assertEquals("application/xml", result);
    }
    
    @Test
    public void testGetMimeType_Pdf() {
        String result = fsMimeTypeHelper.getMimeType("file.pdf");
        
        Assertions.assertEquals("application/pdf", result);
    }

    @Test
    public void testGetExtension_Text() throws Exception {
        String result = fsMimeTypeHelper.getExtension("text/plain");
        
        Assertions.assertEquals(".txt", result);
    }

    @Test
    public void testGetExtension_Xml() throws Exception {
        String result = fsMimeTypeHelper.getExtension("application/xml");
        
        Assertions.assertEquals(".xml", result);
    }
    
    @Test
    public void testGetExtension_TextXml() throws Exception {
        String result = fsMimeTypeHelper.getExtension("text/xml");
        
        Assertions.assertEquals(".xml", result);
    }

    @Test
    public void testGetExtension_Pdf() throws Exception {
        String result = fsMimeTypeHelper.getExtension("application/pdf");
        
        Assertions.assertEquals(".pdf", result);
    }
    
}
