package com.projectforecast.web;

import java.net.URI;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Set;

// RFC 8292. Send an empty wake-up only. No account or market data goes to the push service.
final class WebPush {
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private final PrivateKey signingKey;
    final String publicKey;

    WebPush(Path file) throws Exception {
        var permissions = PosixFilePermissions.fromString("rw-------");
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) {
            var generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            var pair = generator.generateKeyPair();
            byte[] encoded = pair.getPublic().getEncoded();
            var point = Arrays.copyOfRange(encoded, encoded.length - 65, encoded.length);
            try (var channel = Files.newByteChannel(file, Set.of(StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE),
                    PosixFilePermissions.asFileAttribute(permissions))) {
                var bytes = StandardCharsets.US_ASCII.encode(BASE64.encodeToString(point) + "\n"
                        + BASE64.encodeToString(pair.getPrivate().getEncoded()));
                while (bytes.hasRemaining()) channel.write(bytes);
            }
        }
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || !Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS).equals(permissions))
            throw new IllegalArgumentException("Private push key requires mode 0600");
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            String[] lines = new String(input.readNBytes(1024), StandardCharsets.US_ASCII).split("\n");
            if (lines.length != 2 || !lines[0].matches("[A-Za-z0-9_-]{87}")) throw new IllegalArgumentException();
            publicKey = lines[0];
            signingKey = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(
                    Base64.getUrlDecoder().decode(lines[1])));
        }
    }

    static boolean allowed(String endpoint) {
        return endpoint.length() <= 2048 && endpoint.matches(
                "https://(fcm[.]googleapis[.]com/(fcm/send|wp)|updates[.]push[.]services[.]mozilla[.]com/wpush/v[12]|web[.]push[.]apple[.]com)/[A-Za-z0-9_:.=-]+");
    }

    HttpRequest request(String endpoint) throws Exception {
        if (!allowed(endpoint)) throw new IllegalArgumentException();
        URI uri = URI.create(endpoint);
        String header = "{\"typ\":\"JWT\",\"alg\":\"ES256\"}";
        String body = "{\"aud\":\"https://" + uri.getHost() + "\",\"exp\":" + (Instant.now().getEpochSecond() + 3600)
                + ",\"sub\":\"mailto:notifications@forecast.invalid\"}";
        String data = BASE64.encodeToString(header.getBytes(StandardCharsets.US_ASCII)) + "."
                + BASE64.encodeToString(body.getBytes(StandardCharsets.US_ASCII));
        var signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(signingKey);
        signature.update(data.getBytes(StandardCharsets.US_ASCII));
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).header("TTL", "300")
                .header("Authorization", "vapid t=" + data + "." + BASE64.encodeToString(signature.sign()) + ", k=" + publicKey)
                .POST(HttpRequest.BodyPublishers.noBody()).build();
    }
}
