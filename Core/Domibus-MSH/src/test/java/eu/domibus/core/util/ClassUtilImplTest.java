package eu.domibus.core.util;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.WARN)
public class ClassUtilImplTest {
    @InjectMocks
    ClassUtilImpl classUtil;

    @Test
    public void isMethodDefined() {
        boolean res = classUtil.isMethodDefined(this, "isMethodDefined", new Class[]{});
        Assertions.assertTrue(res);

        res = classUtil.isMethodDefined(this, "isMethodDefined2", new Class[]{});
        Assertions.assertFalse(res);

        res = classUtil.isMethodDefined(this, "isMethodDefined", new Class[]{String.class});
        Assertions.assertFalse(res);
    }
}
