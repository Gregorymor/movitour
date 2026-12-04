# Integración de carreras — Movitour Conductores

## Fuente única de datos
Las carreras se crean y administran en `public.operaciones` desde el despacho web. La aplicación Android **no debe crear copias** de las carreras: debe leer las asignadas al conductor autenticado y reflejar sus cambios en la misma tabla, con autorización del servidor.

## Reglas obligatorias
1. Relacionar `auth.users.id` con `public.accesos_conductores.usuario_id` y `conductor_id`; no permitir que el usuario cambie esa relación.
2. Solo mostrar operaciones cuyo `conductor_id` coincida con el conductor autenticado y cuyo acceso esté activo, `conductores.activo = true` y `conductores.despacho_suspendido = false`.
3. Evitar exponer `valor_cliente`, `codigo_validacion` y datos administrativos al cliente Android. Preferir una API/RPC de lectura con campos mínimos.
4. La aceptación debe hacerse mediante una operación atómica en servidor que vuelva a verificar autorización, suspensión, asignación y estado; no mediante actualización libre desde el móvil.
5. El esquema actual de estados de `operaciones` permite `solicitada`, `asignada`, `en_curso`, `finalizada`, `cancelada`. El evento «aceptada» necesita definirse sin romper el flujo existente (por ejemplo, un campo de aceptación separado), antes de implementarse.
6. Actualizar en tiempo real por eventos de Supabase Realtime cuando esté habilitado; al reconectar, volver a consultar para evitar carreras perdidas.
7. Registrar auditoría de aceptación y cambios de estado, y probar concurrencia, revocación de acceso y desconexión.

## Estado
Diseño documentado. Sin cambios de base de datos ni permisos de producción. Pendientes: implementar políticas/RPC, conectar autenticación y realizar pruebas integradas.
