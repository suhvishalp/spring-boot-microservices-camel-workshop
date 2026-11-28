package com.shopcentral.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;

/**
 * The tests' configuration repository: a new Git repository under {@code target/}, made of the files of the
 * folder {@code config-repo/} of this project. It is what {@code config-repo.sh} makes for the classroom, made
 * with JGit so that the tests need no shell and no installed Git.
 */
final class ConfigRepository {

    /** The files, as they are in this project. */
    static final Path SOURCE = Path.of("../config-repo");

    /** The classroom's key; run.sh passes the same one. Tests of "without the key" start a server without it. */
    static final String KEY = "shopcentral-classroom-key-not-a-secret";

    private final Path folder;
    private final Git git;

    private ConfigRepository(Path folder, Git git) {
        this.folder = folder;
        this.git = git;
    }

    static ConfigRepository fresh() {
        try {
            Files.createDirectories(Path.of("target/config-repos"));
            Path folder = Files.createTempDirectory(Path.of("target/config-repos").toAbsolutePath(), "repo");
            for (Path file : files()) {
                Files.copy(file, folder.resolve(file.getFileName()));
            }
            Git git = Git.init().setDirectory(folder.toFile()).setInitialBranch("main").call();
            ConfigRepository repository = new ConfigRepository(folder, git);
            repository.commit("The configuration of ShopCentral");
            return repository;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GitAPIException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The files of {@code config-repo/}. */
    static List<Path> files() {
        try (Stream<Path> files = Files.list(SOURCE)) {
            return files.filter(file -> file.toString().endsWith(".yml")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The address a config server is given: {@code file:///.../target/config-repos/repo123/}. */
    String uri() {
        return folder.toUri().toString();
    }

    /** Edits a file and commits: what a person does to change a setting. Answers the commit's id. */
    String change(String file, String from, String to) {
        try {
            Path path = folder.resolve(file);
            String text = Files.readString(path);
            if (!text.contains(from)) {
                throw new IllegalArgumentException(file + " does not contain: " + from);
            }
            Files.writeString(path, text.replace(from, to));
            return commit("Change " + file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private String commit(String message) {
        try {
            git.add().addFilepattern(".").call();
            return git.commit().setMessage(message).setAuthor("Test", "test@shopcentral.example")
                    .setCommitter("Test", "test@shopcentral.example").setSign(false).call().getName();
        } catch (GitAPIException e) {
            throw new IllegalStateException(e);
        }
    }
}
