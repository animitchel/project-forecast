package com.projectforecast.web;

import java.io.IOException;
import java.nio.channels.Channels;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("local-web")
class LocalAccounts implements ApplicationRunner {
    private static final Set<java.nio.file.attribute.PosixFilePermission> PRIVATE_FILE =
            PosixFilePermissions.fromString("rw-------");
    private static final List<String> TRADERS = List.of("alice", "bob");
    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final Path file;
    private final SecureRandom random = new SecureRandom();

    LocalAccounts(JdbcClient db, PasswordEncoder passwords, @Value("${forecast.accounts-file}") Path file) {
        this.db = db;
        this.passwords = passwords;
        this.file = file;
    }

    @Override
    @Transactional(rollbackFor = IOException.class)
    public void run(ApplicationArguments args) throws IOException {
        db.sql("lock table web_account in exclusive mode").update();
        if (db.sql("select count(*) from web_account").query(Long.class).single() != 0) {
            return;
        }
        Properties credentials = loadOrGenerate();
        for (String trader : TRADERS) {
            db.sql("""
                    insert into web_account(username, password_hash, role, trader_id)
                    values (:username, :password, 'TRADER', :username)
                    """).param("username", trader).param("password", passwords.encode(credentials.getProperty(trader)))
                    .update();
        }
    }

    private Properties loadOrGenerate() throws IOException {
        var credentials = new Properties();
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    || !Files.getPosixFilePermissions(file).equals(PRIVATE_FILE)) {
                throw new IOException("Local account file must be a regular file with permissions 0600");
            }
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                credentials.load(input);
            }
        } else {
            for (String trader : TRADERS) {
                byte[] password = new byte[24];
                random.nextBytes(password);
                credentials.setProperty(trader, Base64.getUrlEncoder().withoutPadding().encodeToString(password));
            }
            Path parent = file.toAbsolutePath().getParent();
            Files.createDirectories(parent, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
            try (var output = Channels.newOutputStream(Files.newByteChannel(file,
                    Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                    PosixFilePermissions.asFileAttribute(PRIVATE_FILE)))) {
                credentials.store(output, "Disposable Project Forecast local accounts");
            }
        }
        if (TRADERS.stream().anyMatch(trader -> !credentials.getProperty(trader, "").matches("[A-Za-z0-9_-]{32}"))) {
            throw new IOException("Local account file is incomplete");
        }
        return credentials;
    }
}
