package cl.checkpoint.fn;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;

/**
 * Regla de negocio del consumidor: valida el pedido recibido desde la cola y decide su nuevo estado.
 * Luego lo informa a ms-pedidos a traves del API Gateway.
 */
public class ProcesadorPedidos {
    public static final int CANTIDAD_MAXIMA = 20;

    /** Abstraccion del cliente HTTP para poder probar sin red. */
    public interface ClienteEstado {
        /** @return codigo HTTP de la respuesta */
        int actualizarEstado(long pedidoId, String estado) throws IOException, InterruptedException;
    }

    public enum Resultado { OK, DESCARTADO, REINTENTAR }

    private final ObjectMapper mapper = new ObjectMapper();
    private final ClienteEstado cliente;

    public ProcesadorPedidos(ClienteEstado cliente) {
        this.cliente = cliente;
    }

    public static String decidirEstado(JsonNode evento) {
        int cantidad = evento.path("cantidad").asInt(0);
        String producto = evento.path("producto").asText("");
        if (producto.isBlank() || cantidad < 1 || cantidad > CANTIDAD_MAXIMA) {
            return "RECHAZADO";
        }
        return "EN_PREPARACION";
    }

    public Resultado procesar(String cuerpoMensaje) {
        JsonNode evento;
        try {
            evento = mapper.readTree(cuerpoMensaje);
        } catch (IOException e) {
            System.out.println("Mensaje con JSON invalido, se descarta: " + cuerpoMensaje);
            return Resultado.DESCARTADO;
        }
        if (!evento.hasNonNull("pedidoId")) {
            System.out.println("Mensaje sin pedidoId, se descarta: " + cuerpoMensaje);
            return Resultado.DESCARTADO;
        }
        long pedidoId = evento.get("pedidoId").asLong();
        String estado = decidirEstado(evento);
        try {
            int status = cliente.actualizarEstado(pedidoId, estado);
            System.out.printf("Pedido %d -> %s (HTTP %d)%n", pedidoId, estado, status);
            if (status >= 200 && status < 300) {
                return Resultado.OK;
            }
            if (status == 404 || status == 400) {
                return Resultado.DESCARTADO; // reintentar no lo arreglaria
            }
            return Resultado.REINTENTAR; // 401/403/5xx: se reintenta y, tras varios fallos, va a la DLQ
        } catch (IOException e) {
            System.out.println("Error de red al actualizar pedido " + pedidoId + ": " + e.getMessage());
            return Resultado.REINTENTAR;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Resultado.REINTENTAR;
        }
    }
}
