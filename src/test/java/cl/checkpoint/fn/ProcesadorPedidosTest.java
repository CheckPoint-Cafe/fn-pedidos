package cl.checkpoint.fn;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ProcesadorPedidosTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void pedidoValidoPasaAEnPreparacion() throws Exception {
        assertEquals("EN_PREPARACION", ProcesadorPedidos.decidirEstado(
                mapper.readTree("{\"pedidoId\":1,\"producto\":\"Cafe\",\"cantidad\":2}")));
    }

    @Test
    void cantidadExcesivaSeRechaza() throws Exception {
        assertEquals("RECHAZADO", ProcesadorPedidos.decidirEstado(
                mapper.readTree("{\"pedidoId\":1,\"producto\":\"Cafe\",\"cantidad\":50}")));
    }

    @Test
    void informaEstadoAlMicroservicio() {
        AtomicReference<String> enviado = new AtomicReference<>();
        ProcesadorPedidos p = new ProcesadorPedidos((id, estado) -> {
            enviado.set(id + ":" + estado);
            return 200;
        });
        assertEquals(ProcesadorPedidos.Resultado.OK,
                p.procesar("{\"pedidoId\":7,\"producto\":\"Te\",\"cantidad\":1}"));
        assertEquals("7:EN_PREPARACION", enviado.get());
    }

    @Test
    void errorDelServidorSeReintenta() {
        ProcesadorPedidos p = new ProcesadorPedidos((id, estado) -> 503);
        assertEquals(ProcesadorPedidos.Resultado.REINTENTAR,
                p.procesar("{\"pedidoId\":7,\"producto\":\"Te\",\"cantidad\":1}"));
    }

    @Test
    void errorDeRedSeReintenta() {
        ProcesadorPedidos p = new ProcesadorPedidos((id, estado) -> {
            throw new IOException("timeout");
        });
        assertEquals(ProcesadorPedidos.Resultado.REINTENTAR,
                p.procesar("{\"pedidoId\":7,\"producto\":\"Te\",\"cantidad\":1}"));
    }

    @Test
    void mensajeInvalidoSeDescarta() {
        ProcesadorPedidos p = new ProcesadorPedidos((id, estado) -> fail("no debe llamar al API"));
        assertEquals(ProcesadorPedidos.Resultado.DESCARTADO, p.procesar("no-es-json"));
    }

    @Test
    void tokenTieneRolServiceYFirmaValida() throws Exception {
        TokenServicio ts = new TokenServicio("secreto-de-prueba-con-mas-de-32-caracteres", "checkpoint-auth");
        String jwt = ts.generar(Instant.ofEpochSecond(1000), 300);
        String[] partes = jwt.split("\\.");
        assertEquals(3, partes.length);
        String payload = new String(Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8);
        assertTrue(payload.contains("\"roles\":[\"SERVICE\"]"));
        assertTrue(payload.contains("\"exp\":1300"));
        String firma = Base64.getUrlEncoder().withoutPadding().encodeToString(ts.firmar(partes[0] + "." + partes[1]));
        assertEquals(firma, partes[2]);
    }
}
