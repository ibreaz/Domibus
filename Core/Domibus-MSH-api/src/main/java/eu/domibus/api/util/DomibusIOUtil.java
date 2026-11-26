package eu.domibus.api.util;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

public interface DomibusIOUtil {

    List<String> readLines(InputStream inputStream);

    List<String> readLines(InputStream inputStream, String source);

    ByteArrayInputStream linesToInputStream(List<String> lines);
}
