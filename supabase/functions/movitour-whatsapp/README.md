# Piloto WhatsApp de Movitour

El webhook recibe mensajes de un número autorizado de WhatsApp Business Cloud API.
Solo responde a los teléfonos de prueba configurados. El pasajero confirma la
solicitud antes de enviarla a la bandeja de despacho. Una solicitud no equivale a
una carrera guardada. La operadora debe revisar el origen, la referencia, la
fecha y el pasajero antes de asignar y guardar en el formulario habitual.
La referencia y el enlace GPS quedan visibles en la bandeja.

## Prueba local

Desde la raíz del repositorio:

```sh
node --test supabase/functions/movitour-whatsapp/conversacion.test.mjs
```

## Configuración del piloto

1. Aplicar la migración en el proyecto Supabase de prueba que utilice el despacho.
2. Crear o seleccionar la aplicación de WhatsApp en Meta. Usar el número de
   prueba y añadir los destinatarios autorizados.
3. Configurar estos secretos en la función de Supabase:

   | Variable | Valor |
   | --- | --- |
   | `MOVITOUR_BOT_TEST_APP_SECRET` | Secreto de la aplicación de Meta |
   | `MOVITOUR_BOT_TEST_VERIFY_TOKEN` | Token elegido para validar la suscripción |
   | `MOVITOUR_BOT_TEST_ACCESS_TOKEN` | Token de acceso de WhatsApp Cloud API |
   | `MOVITOUR_BOT_TEST_PHONE_NUMBER_ID` | ID del número de prueba |
   | `MOVITOUR_BOT_TEST_GRAPH_VERSION` | Versión de Graph API habilitada en Meta |
   | `MOVITOUR_BOT_TEST_RECIPIENTS` | Números autorizados con código de país, sin `+`, separados por comas |

   Dejar `MOVITOUR_BOT_TEST_ENABLE_LIVE` sin configurar hasta verificar el
   número asignado por Meta y el destinatario autorizado. Solo puede procesar
   mensajes en el proyecto Movitour Pruebas; no desplegar en producción.

4. Desplegar la función `movitour-whatsapp` y enrutar `messages` de la cuenta de prueba a esta URL, sin reemplazar
   el callback del piloto de confirmación automática. La función verifica la firma de Meta sobre los bytes
   originales de cada POST.
5. Enviar TAXI desde un número autorizado. Completar la ruta, elegir AHORA o
   una fecha y enviar CONFIRMAR. En despacho, abrir **Solicitudes de WhatsApp**,
   revisar la solicitud y cargar la ruta.

El piloto admite respuesta manual desde despacho con el enlace de contacto. La
confirmación automática al guardar una carrera y la vinculación entre carrera y
solicitud quedan para la siguiente etapa. Los reintentos de Meta no duplican la
solicitud. Un fallo entre el envío y el registro de la respuesta puede repetir el
mensaje de acuse.

## Piloto de encomiendas

En un número de prueba autorizado, escribe ENCOMIENDA y completa recogida,
referencia opcional y entrega. Solo CONFIRMAR crea una fila pendiente. La bandeja
muestra «Encomienda · Por revisar» y no ofrece el botón de cargar como taxi. No
calcula tarifa, asigna conductor, guarda carreras ni reserva el envío. Mantener
el receptor de confirmación de envíos de Viper separado de este piloto.
