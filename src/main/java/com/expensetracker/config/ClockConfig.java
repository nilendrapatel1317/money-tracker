package com.expensetracker.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Single clock in the configured application zone. "Today" for expenses is always LocalDate.now(clock). */
    @Bean
    public Clock clock(AppProperties props) {
        return Clock.system(props.zoneId());
    }
}
