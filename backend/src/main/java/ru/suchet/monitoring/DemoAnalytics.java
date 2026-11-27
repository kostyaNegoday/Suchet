package ru.suchet.monitoring;

import java.nio.charset.StandardCharsets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Order(30)
class DemoAnalytics implements ApplicationRunner {
    private final JdbcTemplate db;
    private final boolean enabled;

    DemoAnalytics(JdbcTemplate db, @Value("${suchet.demo.enabled}") boolean enabled) {
        this.db = db;
        this.enabled = enabled;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void run(ApplicationArguments arguments) throws Exception {
        if (!enabled || db.update("INSERT INTO demo_dataset VALUES ('energy-analytics-2026') ON CONFLICT DO NOTHING") == 0) return;
        db.execute(new ClassPathResource("data/demo-analytics-2026.sql").getContentAsString(StandardCharsets.UTF_8));
    }
}
