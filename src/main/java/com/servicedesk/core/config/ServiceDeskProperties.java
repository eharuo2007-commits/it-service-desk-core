package com.servicedesk.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class ServiceDeskProperties {

    private final Security security = new Security();
    private final Sla sla = new Sla();
    private final Ticket ticket = new Ticket();

    public Security getSecurity() {
        return security;
    }

    public Sla getSla() {
        return sla;
    }

    public Ticket getTicket() {
        return ticket;
    }

    public static class Security {
        private final Jwt jwt = new Jwt();

        public Jwt getJwt() {
            return jwt;
        }
    }

    public static class Jwt {
        private String secret;
        private boolean ephemeralFallbackEnabled = false;
        private long expirationHours = 8;
        private String issuer = "it-service-desk-core";

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public boolean isEphemeralFallbackEnabled() {
            return ephemeralFallbackEnabled;
        }

        public void setEphemeralFallbackEnabled(boolean ephemeralFallbackEnabled) {
            this.ephemeralFallbackEnabled = ephemeralFallbackEnabled;
        }

        public long getExpirationHours() {
            return expirationHours;
        }

        public void setExpirationHours(long expirationHours) {
            this.expirationHours = expirationHours;
        }

        public String getIssuer() {
            return issuer;
        }

        public void setIssuer(String issuer) {
            this.issuer = issuer;
        }
    }

    public static class Sla {
        private long riskThresholdMinutes = 120;

        public long getRiskThresholdMinutes() {
            return riskThresholdMinutes;
        }

        public void setRiskThresholdMinutes(long riskThresholdMinutes) {
            this.riskThresholdMinutes = riskThresholdMinutes;
        }
    }

    public static class Ticket {
        private long reopenWindowHours = 48;

        public long getReopenWindowHours() {
            return reopenWindowHours;
        }

        public void setReopenWindowHours(long reopenWindowHours) {
            this.reopenWindowHours = reopenWindowHours;
        }
    }
}
