package com.expensetracker.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Cors cors, Demo demo, Fx fx, Imports imports, Alerts alerts) {

    public record Jwt(String secret, long expiryMinutes) {
    }

    public record Cors(List<String> allowedOrigins) {
    }

    public record Demo(boolean enabled) {
    }

    public record Fx(String baseUrl, int timeoutSeconds) {
    }

    public record Imports(int maxRows) {
    }

    public record Alerts(String fromAddress, String cron, List<Integer> thresholds) {
    }
}
