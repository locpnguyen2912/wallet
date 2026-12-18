// nexxo-fp: daa794ae
package com.nexxo.wallet.wallet;

import static java.nio.charset.StandardCharsets.US_ASCII;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class FeedCursor {
    record Position(Instant createdAt, UUID transactionId) {}

    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private final SecretKey key;

    FeedCursor(SecretKey key) {
        this.key = key;
    }

    String encode(UUID wallet, WalletController.Activity last) {
        String payload = last.createdAt() + "/" + last.id();
        String body = BASE64.encodeToString(payload.getBytes(US_ASCII));
        return body + "." + signature(wallet, body);
    }

    Position decode(UUID wallet, String cursor) {
        try {
            int split = cursor.indexOf('.');
            if (split <= 0 || cursor.length() > 160) throw new IllegalArgumentException();
            String body = cursor.substring(0, split);
            if (!MessageDigest.isEqual(signature(wallet, body).getBytes(US_ASCII),
                    cursor.substring(split + 1).getBytes(US_ASCII))) {
                throw new IllegalArgumentException();
            }
            String payload = new String(Base64.getUrlDecoder().decode(body), US_ASCII);
            String[] fields = payload.split("/", -1);
            if (fields.length != 2) throw new IllegalArgumentException();
            return new Position(Instant.parse(fields[0]), UUID.fromString(fields[1]));
        } catch (IllegalArgumentException | DateTimeParseException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid history cursor");
        }
    }

    private String signature(UUID wallet, String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return BASE64.encodeToString(mac.doFinal(("wallet-feed:v1:" + wallet + ":" + body).getBytes(US_ASCII)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
