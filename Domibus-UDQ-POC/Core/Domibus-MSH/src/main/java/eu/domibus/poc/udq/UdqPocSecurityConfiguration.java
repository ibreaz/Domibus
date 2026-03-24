package eu.domibus.poc.udq;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Spring Security configuration for the UDQ POC.
 */
@Configuration
@EnableWebSecurity
public class UdqPocSecurityConfiguration {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeRequests()
                .antMatchers("/run").permitAll()
                .antMatchers("/testUDQ").permitAll()
                .anyRequest().authenticated()
            .and()
            .csrf().disable(); // Disable CSRF for this POC to simplify things
        return http.build();
    }
}
