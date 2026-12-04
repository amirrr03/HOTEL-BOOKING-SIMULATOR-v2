package ph.luxestay.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.WebApplicationType;

import java.util.Arrays;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class LuxeStayApplication {
    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(LuxeStayApplication.class);
        if (Arrays.asList(args).contains("--provision-admin")) {
            application.setWebApplicationType(WebApplicationType.NONE);
        }
        application.run(args);
    }
}
