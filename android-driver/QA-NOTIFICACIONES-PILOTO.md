# Piloto aislado: aviso de carrera en Android

Base: feature/android-movitour-02, a0fdaf9ec85165b018d6e21f68c7636eb07b10fc. La consulta existente pasa al servicio del turno como respaldo, no equivale a push. No publicar esta rama ni reutilizar el número de versión de una APK distribuida. No usar clientes, unidades, notificaciones ni carreras reales.

## Compilar
Con JDK 17, Gradle 8.11.1 o la versión que use CI, Android SDK 36 y adb instalados: desde la raíz ejecutar `gradle -p android-driver :app:assembleDebug :app:assembleDebugAndroidTest`. Instalar la compilación de depuración únicamente en emulador o Android de laboratorio dedicado, no sobre el APK operativo. Para la prueba de red debe generarse con configuración de conexiones apuntando exclusivamente al entorno de pruebas; el BuildConfig actual contiene acceso publicable preconfigurado y no debe usarse con cuentas o datos reales. El APK firmado de distribución requiere un flujo separado después de pasar el piloto.

## Prueba desde Despacho de laboratorio
1. Con usuarios independientes de Despacho y conductor piloto, conceder notificaciones a la app. Verificar canal de carreras activo y sonido. Registrar hora/estado del lanzamiento y hora del primer aviso en el teléfono, sin datos personales.
2. Lanzar ofertas sintéticas con app abierta, minimizada con Inicio, usando otra app y con pantalla bloqueada; verificar aviso sin abrir manualmente, una vez por oferta. Probar llamada/control de interrupciones con una simulación local. Abrir el aviso no acepta; solo pulsar Aceptar o Rechazar cambia estado.
3. Probar asignación exclusiva al piloto, asignación a otra unidad (no debe avisar al piloto) y oferta para todos. Probar pausa/cierre de sesión (sin avisos), retirar oferta (aviso desaparece) y recreación de actividad. Repetir con permiso denegado: el SO debe respetarlo, sin notificación intrusiva.
4. Repetir con pantalla apagada, Android 13 y Android 14+, y Doze real o de laboratorio (`adb shell dumpsys deviceidle force-idle`; revertir con `adb shell dumpsys deviceidle unforce`). Sin acceso especial de pantalla completa, esperar alerta del sistema al tocar, no apertura automática garantizada.
5. No declarar resuelto si en Doze no llega hasta abrir la app. La solución requiere push FCM de alta prioridad desde Despacho, tokens vinculados a la sesión/unidad, selección de receptores en el servidor, vencimiento y deduplicación por oferta. No poner teléfono ni nombre de pasajero en carga push o pantalla bloqueada. Validar envío, recepción y mostrada de forma separada con un piloto físico antes de distribuir.
