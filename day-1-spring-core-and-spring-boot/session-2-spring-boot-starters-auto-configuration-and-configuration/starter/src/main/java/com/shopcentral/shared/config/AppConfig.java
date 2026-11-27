package com.shopcentral.shared.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Locale;
import java.util.Properties;

/**
 * The settings of the application, read by hand: an environment variable wins over a system property, which wins
 * over {@code application.properties} on the classpath. {@code server.port} is {@code SERVER_PORT} in the
 * environment.
 */
// TODO(lab-2.3): delete this class; Spring Boot's Environment reads the same three sources, and more.
public final class AppConfig {

    private final Properties properties;

    private AppConfig(Properties properties) {
        this.properties = properties;
    }

    public static AppConfig load() {
        Properties properties = new Properties();
        try (InputStream in = AppConfig.class.getResourceAsStream("/application.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("application.properties cannot be read", e);
        }
        return new AppConfig(properties);
    }

    /** A copy with one setting replaced; tests use it to pick a free port. */
    public AppConfig with(String key, String value) {
        Properties copy = new Properties();
        copy.putAll(properties);
        copy.setProperty(key, value);
        return new AppConfig(copy);
    }

    public String get(String key) {
        String fromEnvironment = System.getenv(key.toUpperCase(Locale.ROOT).replace('.', '_').replace("-", ""));
        if (fromEnvironment != null) {
            return fromEnvironment;
        }
        String fromSystem = System.getProperty(key);
        if (fromSystem != null) {
            return fromSystem;
        }
        String fromFile = properties.getProperty(key);
        if (fromFile == null) {
            throw new IllegalStateException("The setting '" + key + "' is missing");
        }
        return fromFile.trim();
    }

    public int getInt(String key) {
        String value = get(key);
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("The setting '" + key + "' must be a number, not '" + value + "'");
        }
    }

    public long getLong(String key) {
        return Long.parseLong(get(key));
    }
}
