# fn-pedidos: función serverless (AWS Lambda), Checkpoint Café

Consumidor de la cola SQS `checkpoint-pedidos`. Cuando `ms-pedidos` crea un pedido, publica el evento `PEDIDO_CREADO`. Esta función:

1. Recibe lotes de hasta 5 mensajes (Event Source Mapping SQS → Lambda).
2. Valida el pedido: producto informado y cantidad entre 1 y 20.
3. Genera un JWT de corta duración con rol `SERVICE`, firmado con el mismo secreto que `ms-auth`.
4. Llama a `PATCH {API_URL}/api/pedidos/{id}/estado` a través del API Gateway, con `EN_PREPARACION` o `RECHAZADO`.
5. Reporta fallos parciales (`ReportBatchItemFailures`). Los errores 5xx o de red se reintentan y, después de 3 intentos, el mensaje pasa a la DLQ `checkpoint-pedidos-dlq`. Los mensajes inválidos o de pedidos inexistentes se descartan.

| Archivo | Descripción |
| --- | --- |
| `src/main/java/.../ProcesarPedidoHandler.java` | Handler de Lambda (`RequestHandler<SQSEvent, SQSBatchResponse>`) |
| `ProcesadorPedidos.java` | Regla de negocio, probada con JUnit sin red |
| `TokenServicio.java` | JWT HS256 de servicio (sin dependencias externas) |
| `template.yml` | CloudFormation: función, log group, disparador SQS |
| `events/sqs-pedido.json` | Evento de ejemplo para probar |

## Desplegar (requiere el stack `checkpoint-base` de checkpoint-infra)
```bash
mvn -B verify
BUCKET=$(aws cloudformation describe-stacks --stack-name checkpoint-base --query "Stacks[0].Outputs[?OutputKey=='ArtifactsBucket'].OutputValue" --output text)
aws cloudformation package --template-file template.yml --s3-bucket $BUCKET --s3-prefix fn-pedidos --output-template-file packaged.yml
aws cloudformation deploy --template-file packaged.yml --stack-name checkpoint-fn-pedidos \
  --parameter-overrides JwtSecret=<mismo JWT_SECRET del cluster>
```
El pipeline `.github/workflows/ci-cd.yml` ejecuta estos pasos en cada push a `main`. Usa `LabRole`, porque el Learner Lab no permite crear roles.

## Probar
```bash
# Invocación directa con el evento de ejemplo
aws lambda invoke --function-name checkpoint-procesar-pedido --cli-binary-format raw-in-base64-out \
  --payload file://events/sqs-pedido.json --log-type Tail out.json --query LogResult --output text | base64 -d

# Flujo real: crear un pedido por el API Gateway y ver el log
aws logs tail /aws/lambda/checkpoint-procesar-pedido --follow
```
