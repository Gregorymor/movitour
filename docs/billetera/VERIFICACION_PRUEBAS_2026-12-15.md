# Billetera Movitour — verificación de pruebas (15-12-2026)

Entorno: Supabase **Movitour Pruebas** (no producción). Rama: `feature/billetera-movitour`.

## Inspección confirmada
- Existen las tablas `billetera.cuentas`, `billetera.movimientos`, `billetera.solicitudes_recarga` y `billetera.auditoria`.
- Las cuatro tienen RLS activada.
- `billetera.simular_recarga` y `billetera.simular_comision` no otorgan EXECUTE a `anon` ni a `authenticated`.
- `public.operaciones` dispone de `conductor_id`, `estado`, `es_prueba`, `valor_cliente` y `comision_conductor_pct`.
- No existen carreras con `es_prueba=true` a la fecha de la consulta.

## Prueba de recarga aislada
Se ejecutó un bloque PL/pgSQL con un conductor existente en el entorno de pruebas, usando un subbloque protegido por excepción para revertir todas sus escrituras.

Casos:
1. Recarga simulada de 2000 centavos.
2. Repetición de la misma clave y monto, sin segundo abono.
3. Reutilización de la clave con monto distinto, que debe ser rechazada.
4. Reversión de todas las escrituras del bloque.

El bloque terminó sin errores. Consulta posterior de verificación: **0 cuentas, 0 movimientos, 0 recargas**. No se realizaron pagos ni cargos reales.

## Limitaciones y siguientes pruebas
- **No está verificado** el descuento exitoso de comisiones: falta una operación ficticia finalizada con un conductor y un saldo ficticio, vinculados adecuadamente. Crear solamente datos ficticios en un entorno aislado y revertirlos.
- Faltan pruebas de concurrencia, reversos, permisos de lectura y conciliación del libro mayor.
- Las funciones actuales son exclusivas de simulación y no constituyen un flujo seguro de cobro real.
- Falta diseñar una API de servidor con autorización por usuario y roles, integrar el portal del conductor, y conciliar pagos.
- No desplegar ni habilitar cobros en `viper.movitour.com` ni publicar `billetera.moviturs.com` antes de completar pruebas, revisión normativa y aprobación del propietario.
