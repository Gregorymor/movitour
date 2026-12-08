# Movitour — aplicación Android para conductores

Este directorio contiene el desarrollo específico de Android; no modifica la aplicación web.

## Flujo inicial
1. Iniciar sesión con una cuenta de conductor autorizada.
2. Consultar carreras asignadas al conductor autenticado.
3. Ver origen, destino, hora y tarifa del conductor.
4. Aceptar o rechazar una carrera pendiente.
5. Actualizar el estado de una carrera aceptada: abordada y terminada.

## Reglas obligatorias
- Un conductor suspendido o inactivo no puede iniciar nuevas carreras ni aceptar asignaciones.
- Un pasajero inactivo no puede recibir una nueva carrera.
- Las operaciones deben validarse en el servidor, no solo en la interfaz Android.
- Un conductor solo puede consultar y modificar carreras que le corresponden.
- El precio facturado a la empresa no se muestra al conductor.

## Pendiente de implementar y verificar
- Identificar el proyecto Android existente y su estructura real.
- Integrar autenticación y autorización con Supabase.
- Conectar asignaciones reales y transiciones de estado.
- Compilar APK de prueba y validar en un dispositivo Android.

**Estado:** especificación inicial registrada; esto no representa una APK funcional ni acredita un nuevo porcentaje de desarrollo.

## Compilación de diagnóstico GPS
Proyecto Gradle para JDK 17, Gradle 8.11.1 y Android SDK 35. Desde android-driver: gradle :app:assembleDebug. Identificador separado com.movitour.driver.preview para no reemplazar la aplicación instalada. La pantalla de diagnóstico no autentica conductores, no recibe carreras reales y no envía ubicaciones. Compilación y pruebas físicas aún no verificadas. No distribuir como APK de producción.
