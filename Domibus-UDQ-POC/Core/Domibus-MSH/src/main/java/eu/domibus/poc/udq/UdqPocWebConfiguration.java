package eu.domibus.poc.udq;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.stereotype.Controller;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@Configuration
@EnableWebMvc
//@ComponentScan(
//        basePackages = "eu.domibus.poc.udq",
//        useDefaultFilters = false,
//        includeFilters = @ComponentScan.Filter(type = FilterType.ANNOTATION, classes = Controller.class)
//)
@ComponentScan(
        basePackages = "eu.domibus",
        excludeFilters = {
                @ComponentScan.Filter(type = FilterType.REGEX, pattern = "eu\\.domibus\\.web\\..*"),
                @ComponentScan.Filter(type = FilterType.REGEX, pattern = "eu\\.domibus\\.ext\\.rest\\..*")
        }
)
public class UdqPocWebConfiguration {
}
