package eu.domibus.poc.udq;

import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

@Configuration
@EnableWebMvc
@ComponentScan(basePackages = "eu.domibus.poc.udq")
public class UdqPocWebConfiguration {
}
