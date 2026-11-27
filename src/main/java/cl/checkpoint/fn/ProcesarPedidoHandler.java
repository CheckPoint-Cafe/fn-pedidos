package cl.checkpoint.fn;

import com.amazonaws.services.lambda.runtime.Context;
import com.amazonaws.services.lambda.runtime.RequestHandler;
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse;
import com.amazonaws.services.lambda.runtime.events.SQSEvent;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Consumidor de la cola SQS "checkpoint-pedidos".
 * Disparada por un Event Source Mapping; informa fallos parciales para que SQS
 * reintente solo los mensajes que fallaron (ReportBatchItemFailures).
 */
public class ProcesarPedidoHandler implements RequestHandler<SQSEvent, SQSBatchResponse> {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private final ProcesadorPedidos procesador;

    public ProcesarPedidoHandler() {
        String apiUrl = requerida("API_URL").replaceAll("/+$", "");
        TokenServicio tokens = new TokenServicio(requerida("JWT_SECRET"),
                System.getenv().getOrDefault("JWT_ISSUER", "checkpoint-auth"));
        this.procesador = new ProcesadorPedidos((pedidoId, estado) -> {
            HttpRequest req = HttpRequest.newBuilder(URI.create(apiUrl + "/api/pedidos/" + pedidoId + "/estado"))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + tokens.generar(Instant.now(), 300))
                    .header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"estado\":\"" + estado + "\"}"))
                    .build();
            return HTTP.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
        });
    }

    ProcesarPedidoHandler(ProcesadorPedidos procesador) {
        this.procesador = procesador;
    }

    @Override
    public SQSBatchResponse handleRequest(SQSEvent event, Context context) {
        List<SQSBatchResponse.BatchItemFailure> fallidos = new ArrayList<>();
        for (SQSEvent.SQSMessage msg : event.getRecords()) {
            System.out.println("Mensaje recibido " + msg.getMessageId() + ": " + msg.getBody());
            if (procesador.procesar(msg.getBody()) == ProcesadorPedidos.Resultado.REINTENTAR) {
                fallidos.add(new SQSBatchResponse.BatchItemFailure(msg.getMessageId()));
            }
        }
        System.out.printf("Lote procesado: %d mensajes, %d para reintento%n", event.getRecords().size(), fallidos.size());
        return new SQSBatchResponse(fallidos);
    }

    private static String requerida(String nombre) {
        String valor = System.getenv(nombre);
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Falta la variable de entorno " + nombre);
        }
        return valor;
    }
}
