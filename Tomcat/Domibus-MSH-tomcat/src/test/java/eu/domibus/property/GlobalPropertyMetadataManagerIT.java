package eu.domibus.property;

import eu.domibus.AbstractIT;
import eu.domibus.api.property.DomibusPropertyMetadata;
import eu.domibus.core.property.GlobalPropertyMetadataManager;
import org.apache.commons.lang3.StringUtils;
import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC;
import static eu.domibus.api.property.DomibusPropertyMetadataManagerSPI.DOMIBUS_UI_TITLE_NAME;

/**
 * @author Ion Perpegel
 * @since 5.0
 */
public class GlobalPropertyMetadataManagerIT extends AbstractIT {

    @Autowired
    private GlobalPropertyMetadataManager globalPropertyMetadataManager;

    private String globalPropertyName;

    @Before
    public void setup() {
        globalPropertyName = "";
    }

    @After
    public void tearDown() {
        if (StringUtils.isNotBlank(globalPropertyName)) {
            globalPropertyMetadataManager.getAllProperties().remove(globalPropertyName);
        }
    }

    @Test
    public void hasKnownProperty_nonexistent() {
        String propertyName = "non-existent-property";

        boolean res = globalPropertyMetadataManager.hasKnownProperty(propertyName);
        Assert.assertFalse(res);
    }

    @Test
    public void hasKnownProperty_existent() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        boolean res = globalPropertyMetadataManager.hasKnownProperty(propertyName);
        Assert.assertTrue(res);
    }

    @Test
    public void getPropertyMetadata_nonexistent_createOnTheFly() {
        String propertyName = "non-existent-property";

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assert.assertNotNull(res);
        Assert.assertEquals(propertyName, res.getName());
        Assert.assertEquals(DomibusPropertyMetadata.Usage.ANY.getValue(), res.getUsage());
    }

    @Test
    public void getPropertyMetadata_existent() {
        String propertyName = DOMIBUS_UI_TITLE_NAME;

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getPropertyMetadata(propertyName);
        Assert.assertNotNull(res);
        Assert.assertEquals(propertyName, res.getName());
    }

    @Test
    public void getProperty_createNested() {
        globalPropertyName = "composable_property";
        String nestedPropertyName = globalPropertyName + ".prop1";
        DomibusPropertyMetadata propertyMetadata = DomibusPropertyMetadata.getGlobalProperty(globalPropertyName);
        propertyMetadata.setComposable(true);
        globalPropertyMetadataManager.getAllProperties().put(globalPropertyName, propertyMetadata);

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getPropertyMetadata(nestedPropertyName);

        Assert.assertNotNull(res);
        Assert.assertEquals(nestedPropertyName, res.getName());
        Assert.assertEquals(false, res.isComposable());
    }

    @Test
    public void getComposableProperty_createNested() {
        globalPropertyName = "composable_property";
        String nestedPropertyName = globalPropertyName + ".prop1";
        DomibusPropertyMetadata propertyMetadata = DomibusPropertyMetadata.getGlobalProperty(globalPropertyName);
        propertyMetadata.setComposable(true);
        globalPropertyMetadataManager.getAllProperties().put(globalPropertyName, propertyMetadata);

        DomibusPropertyMetadata res = globalPropertyMetadataManager.getComposableProperty(nestedPropertyName);

        Assert.assertNotNull(res);
        Assert.assertEquals(globalPropertyName, res.getName());
        Assert.assertEquals(true, res.isComposable());
    }

    @Test
    public void hasKnownProperty_composable() {
        String propertyName = DOMIBUS_PULL_REQUEST_SEND_PER_JOB_CYCLE_PER_MPC + ".MPC_NAME";

        boolean res = globalPropertyMetadataManager.hasKnownProperty(propertyName);
        Assert.assertTrue(res);
    }
}
