package com.shopcentral.catalog.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.UUID;

/**
 * The tests' feed folders, {@code target/feeds/inbox}, {@code done} and {@code error}
 * ({@code without-a-config-server.yml} points the routes at them). A test drops a file and waits for the route.
 */
public final class FeedFolders {

    public static final Path INBOX = Path.of("target/feeds/inbox");
    public static final Path DONE = Path.of("target/feeds/done");
    public static final Path ERROR = Path.of("target/feeds/error");
    public static final Path REVIEW = Path.of("target/feeds/review");

    private FeedFolders() {
    }

    /** A few letters no other test has: for product keys, SKUs and file names in the shared catalogue. */
    public static String unique() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Puts a file into the inbox the way a careful sender does: written under a name the routes ignore, then
     * renamed, so that the route never sees half a file.
     */
    public static Path drop(String name, String content) {
        try {
            Files.createDirectories(INBOX);
            Path writing = INBOX.resolve(name + ".part");
            Files.writeString(writing, content);
            return Files.move(writing, INBOX.resolve(name), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static void awaitDone(String name) {
        awaitIn(DONE, name);
    }

    public static void awaitError(String name) {
        awaitIn(ERROR, name);
    }

    private static void awaitIn(Path folder, String name) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> assertThat(folder.resolve(name)).exists());
        assertThat(INBOX.resolve(name)).doesNotExist();
    }

    /** A feed in the first supplier's JSON format with one item. */
    public static String jsonFeed(String supplier, String productKey, String categoryKey, String sku) {
        return """
                {"supplier": "%s", "items": [
                  {"productKey": "%s", "name": "Feed Test Product", "brand": "Testers", "categoryKey": "%s",
                   "sku": "%s", "variantName": "One size"}]}""".formatted(supplier, productKey, categoryKey, sku);
    }
}
