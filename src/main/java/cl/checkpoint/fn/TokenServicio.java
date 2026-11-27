package cl.checkpoint.fn;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Base64;

/**
 * Genera un JWT HS256 de corta duracion con rol SERVICE, firmado con el mismo secreto
 * que usa ms-auth. Asi la funcion se autentica ante ms-pedidos como un cliente mas.
 */
public class TokenServicio {
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();

    private final byte[] secreto;
    private final String issuer;

    public TokenServicio(String secreto, String issuer) {
        if (secreto == null || secreto.trim().length() < 32) {
            throw new IllegalArgumentException("JWT_SECRET debe tener al menos 32 caracteres");
        }
        this.secreto = secreto.trim().getBytes(StandardCharsets.UTF_8);
        this.issuer = issuer;
    }

    public String generar(Instant ahora, long duracionSegundos) {
        String header = "{\"alg\":\"HS256\",\"typ\":\"JWT\"}";
        String payload = "{\"iss\":\"" + issuer + "\",\"sub\":\"fn-pedidos\",\"roles\":[\"SERVICE\"],"
                + "\"iat\":" + ahora.getEpochSecond() + ",\"exp\":" + (ahora.getEpochSecond() + duracionSegundos) + "}";
        String contenido = b64(header) + "." + b64(payload);
        return contenido + "." + B64.encodeToString(firmar(contenido));
    }

    byte[] firmar(String contenido) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secreto, "HmacSHA256"));
            return mac.doFinal(contenido.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("No se pudo firmar el token", e);
        }
    }

    private static String b64(String s) {
        return B64.encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }
}
