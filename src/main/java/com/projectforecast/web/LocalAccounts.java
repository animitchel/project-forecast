package com.projectforecast.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.HashSet;
import java.util.Set;

import org.apache.commons.codec.binary.Base32;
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
    private static final List<Fixture> FIXTURES = List.of(new Fixture("alice", "TRADER"),
            new Fixture("bob", "TRADER"), new Fixture("market-author", "MARKET_AUTHOR"),
            new Fixture("market-reviewer", "MARKET_REVIEWER"), new Fixture("resolver", "RESOLVER"),
            new Fixture("resolution-reviewer", "RESOLUTION_REVIEWER"), new Fixture("pilot-operator", "PILOT_OPERATOR"),
            new Fixture("pilot-resume-reviewer", "PILOT_RESUME_REVIEWER"));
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
        // Serialize fixture initialization within this schema, without granting
        // table-wide UPDATE/DELETE just to acquire an exclusive table lock.
        db.sql("select pg_advisory_xact_lock(hashtextextended(current_schema()::text, 0))")
                .query().singleRow();
        var existing = new HashSet<>(db.sql("select username from web_account").query(String.class).list());
        Properties credentials = load();
        boolean changed = false;
        for (Fixture fixture : FIXTURES) {
            if (!existing.contains(fixture.name())) {
                if (!credentials.containsKey(fixture.name())) {
                    credentials.setProperty(fixture.name(),
                            Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(24)));
                    changed = true;
                }
                if (fixture.staff() && !credentials.containsKey(fixture.secretKey())) {
                    credentials.setProperty(fixture.secretKey(), new Base32().encodeToString(randomBytes(20)));
                    changed = true;
                }
            }
            if (!credentials.getProperty(fixture.name(), "").matches("[A-Za-z0-9_-]{32}")
                    || (fixture.staff() && !credentials.getProperty(fixture.secretKey(), "").matches("[A-Z2-7]{32}"))) {
                throw new IOException("Local account file is incomplete; use the private file for this database");
            }
        }
        if (changed) {
            store(credentials);
        }
        for (Fixture fixture : FIXTURES) {
            if (existing.contains(fixture.name())) {
                continue;
            }
            byte[] secret = fixture.staff() ? new Base32().decode(credentials.getProperty(fixture.secretKey())) : null;
            db.sql("""
                    insert into web_account(username, password_hash, role, trader_id, totp_secret)
                    values (:username, :password, :role, :trader, :secret)
                    """).param("username", fixture.name()).param("role", fixture.role())
                    .param("password", passwords.encode(credentials.getProperty(fixture.name())))
                    .param("trader", fixture.staff() ? null : fixture.name())
                    .param("secret", secret, java.sql.Types.BINARY).update();
        }
    }

    private Properties load() throws IOException {
        var credentials = new Properties();
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    || !Files.getPosixFilePermissions(file).equals(PRIVATE_FILE)) {
                throw new IOException("Local account file must be a regular file with permissions 0600");
            }
            try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                credentials.load(input);
            }
        }
        return credentials;
    }

    private void store(Properties credentials) throws IOException {
        Path destination = file.toAbsolutePath();
        Path parent = destination.getParent();
        Files.createDirectories(parent, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Path temporary = Files.createTempFile(parent, ".accounts-", ".tmp", PosixFilePermissions.asFileAttribute(PRIVATE_FILE));
        try {
            try (var output = Files.newOutputStream(temporary)) {
                credentials.store(output, "Disposable Project Forecast local accounts");
            }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        random.nextBytes(bytes);
        return bytes;
    }

    private record Fixture(String name, String role) {
        boolean staff() { return !role.equals("TRADER"); }
        String secretKey() { return name + ".otp"; }
    }
}
