package com.shopcentral.catalog.feed.infrastructure;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import com.shopcentral.catalog.FeedProperties;
import org.springframework.stereotype.Component;

/**
 * The three folders of the supplier feed: the inbox that is watched, and beside it {@code done} and
 * {@code error}. An ordinary Spring bean that knows nothing of Camel; the route {@code feed-inbox-status} calls
 * {@link #status()} and gets its answer as the new body of the message (D7-S1 Lab 2).
 */
@Component
public class FeedInbox {

    /** What is in the folders right now. */
    public record Status(String inbox, int waiting, int done, int failed) {

        @Override
        public String toString() {
            return inbox + ": " + waiting + " waiting, " + done + " done, " + failed + " failed";
        }
    }

    private final Path inbox;

    public FeedInbox(FeedProperties properties) {
        this.inbox = Path.of(properties.inbox());
    }

    public Path inbox() {
        return inbox;
    }

    public Path done() {
        return inbox.resolveSibling("done");
    }

    public Path error() {
        return inbox.resolveSibling("error");
    }

    public Status status() {
        return new Status(inbox.toString().replace('\\', '/'), feedFilesIn(inbox), feedFilesIn(done()),
                feedFilesIn(error()));
    }

    private static int feedFilesIn(Path folder) {
        if (!Files.isDirectory(folder)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(folder)) {
            return (int) files.filter(Files::isRegularFile)
                    .map(file -> file.getFileName().toString().toLowerCase())
                    .filter(name -> name.endsWith(".json") || name.endsWith(".xml")).count();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
