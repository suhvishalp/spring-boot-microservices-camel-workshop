package com.shopcentral.pricing.shared.infrastructure;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

import tools.jackson.databind.json.JsonMapper;

/** Reads a JSON array from {@code seed/} on the classpath. */
public final class SeedFile {

    private SeedFile() {
    }

    public static <T> List<T> read(JsonMapper json, String name, Class<T> type) {
        try (InputStream in = SeedFile.class.getResourceAsStream("/seed/" + name)) {
            if (in == null) {
                throw new IllegalStateException("Seed file seed/" + name + " is not on the classpath");
            }
            return json.readValue(in, json.getTypeFactory().constructCollectionType(List.class, type));
        } catch (IOException e) {
            throw new UncheckedIOException("Seed file seed/" + name + " cannot be read", e);
        }
    }
}
