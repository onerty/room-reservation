package com.onerty.yeogi.migration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;

@SpringBootApplication(exclude = HibernateJpaAutoConfiguration.class)
public class MigrationApplication {

    private static final Logger log = LoggerFactory.getLogger(MigrationApplication.class);

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        SpringApplication application = new SpringApplication(MigrationApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        try (var context = application.run(args)) {
            return SpringApplication.exit(context);
        } catch (RuntimeException failure) {
            log.error("Schema migration failed", failure);
            return 1;
        }
    }
}
