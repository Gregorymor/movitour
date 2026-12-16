# Auditoría inicial de integración — Billetera Movitour
Fecha: 2026-12-15. Fuente inspeccionada: `index.html` de la rama `main` en `Gregorymor/movitour`. Estado: revisión parcial de código, NO auditoría de base de datos.

## Hallazgos verificados
- La aplicación web usa Supabase JS 2; se identificó el proyecto Supabase por la configuración pública del cliente.
- La tabla `operaciones` se consulta con los campos `id`, `empresa_id`, `conductor_id`, `vehiculo_id`, `estado`, `valor_cliente`, `valor_conductor`, `es_prueba`, `fecha_servicio`.
- En una consulta de indicadores, la interfaz excluye registros `es_prueba` y considera terminados los estados que coinciden con `terminada`, `completada` o `finalizada` (incluidas variantes de género).
- En el formulario de finalización se indica: «Al guardar se calculará la comisión. Esto no registra un pago».
- Existe una operación de corrección de `operaciones` para carreras `finalizada` y `es_prueba=false`. Por tanto, el importe de una carrera podría cambiar después de finalizar; la billetera deberá definir un ajuste compensatorio en lugar de generar cargos duplicados.

## Riesgos y controles
1. **Doble descuento**: no ejecutar el débito desde el navegador ni cada vez que se abra la pantalla. Crear una función transaccional del servidor con idempotencia por `operacion_id` y tipo.
2. **Importe ambiguo**: verificar en el backend si el 10 % corresponde a `valor_cliente`, `valor_conductor` u otro importe. No asumir la base.
3. **Estados variables**: unificar el evento de cierre de carrera desde el backend, no mediante comparación textual dispersa en el frontend.
4. **Correcciones y anulaciones**: usar asientos compensatorios auditados; no editar ni borrar movimientos.
5. **Pruebas**: excluir `es_prueba=true` de cargos reales.
6. **Identidad y permisos**: comprobar la relación exacta entre usuario autenticado, `conductor_id` y roles, y revisar políticas RLS.
7. **Concurrencia y saldo insuficiente**: transacciones atómicas, saldo no negativo salvo regla de crédito expresamente aprobada.
8. **Operaciones reales**: no habilitar recargas ni cobros hasta validar normativa tributaria, conciliación y autorización.

## Siguiente implementación propuesta
1. Inspeccionar esquema real de `operaciones`, tabla de conductores, disparadores, funciones SQL, RLS y cálculo actual de comisiones.
2. Fijar base de comisión y regla de redondeo en centavos.
3. Crear migración reversible con billeteras, libro mayor y recargas; sin datos de producción.
4. Crear función segura `aplicar_comision_carrera` idempotente y pruebas de duplicados, reversos y concurrencia.
5. Exponer API autorizada y construir pantalla «Mi billetera».
6. Pruebas en entorno separado y despliegue únicamente con aprobación.

## Límites de la revisión
No se inspeccionaron el esquema real de Supabase, las funciones de base de datos, los logs, el backend de conductores ni el entorno productivo. No se ha aplicado ninguna migración ni cambio de saldo.