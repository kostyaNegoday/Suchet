package ru.suchet;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SuchetApplication {
    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("--migrate-database")) {
            DatabaseMigration.run();
            return;
        }
        SpringApplication.run(SuchetApplication.class, args);
    }
}
