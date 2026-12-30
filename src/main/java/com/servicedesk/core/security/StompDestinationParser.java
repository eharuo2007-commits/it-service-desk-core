package com.servicedesk.core.security;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class StompDestinationParser {

    private static final Pattern SUBSCRIBE_TOPIC_PATTERN =
            Pattern.compile("^/topic/tickets/(\\d+)/chat(?:/(internal|typing|read))?$");

    private static final Pattern SEND_APP_PATTERN =
            Pattern.compile("^/app/tickets/(\\d+)/chat\\.(send|typing)$");

    private StompDestinationParser() {
    }

    public record ParsedSubscribe(long ticketId, String subChannel) {
        public boolean isInternal() {
            return "internal".equals(subChannel);
        }
    }

    public record ParsedSend(long ticketId, String action) {
    }

    public static Optional<ParsedSubscribe> parseSubscribe(String destination) {
        if (destination == null) {
            return Optional.empty();
        }
        Matcher matcher = SUBSCRIBE_TOPIC_PATTERN.matcher(destination.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new ParsedSubscribe(Long.parseLong(matcher.group(1)), matcher.group(2)));
    }

    public static Optional<ParsedSend> parseSend(String destination) {
        if (destination == null) {
            return Optional.empty();
        }
        Matcher matcher = SEND_APP_PATTERN.matcher(destination.trim());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        return Optional.of(new ParsedSend(Long.parseLong(matcher.group(1)), matcher.group(2)));
    }
}
