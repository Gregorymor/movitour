# Billetera Movitour — especificación inicial (15-12-2026)

Estado: diseño en rama aislada, NO desplegado. Dominio propuesto: billetera.moviturs.com.

## Alcance
- Acceso del conductor mediante identidad existente de VIPER, sin copiar contraseñas ni usuarios.
- Saldo disponible, recargas pendientes y confirmadas, movimientos, comprobantes.
- Comisión interna configurable inicialmente al 10% del importe elegible de carrera, sin IVA añadido en el cálculo de la billetera, conforme a la decisión del propietario. Validar tratamiento tributario antes de operar.
- Panel de administración: conciliación de recargas, reversos autorizados, auditoría y reportes.
- Integración con carreras existentes mediante eventos identificados de forma única.

## Invariantes de seguridad
1. No modificar el saldo directamente desde la interfaz. Cada cambio corresponde a un asiento inmutable en un libro mayor.
2. Registrar montos en centavos enteros de USD; calcular comisión con regla de redondeo explícita y probada.
3. Una carrera solo puede generar un cargo de comisión (clave única por carrera y tipo de movimiento).
4. Recarga solo se acredita después de confirmación verificable del pago; nunca por una captura de pantalla.
5. Reversos mediante contrapartidas y autorización; nunca borrar movimientos.
6. Operaciones atómicas, bloqueo transaccional o control de concurrencia, idempotencia y trazabilidad.
7. Separación de roles conductor, operador financiero y auditor; autorización comprobada en servidor.
8. No habilitar dinero real sin revisión tributaria, conciliación, pruebas y aprobación explícita.

## Modelo propuesto
wallets(id, driver_id UNIQUE, currency, status, created_at)
wallet_entries(id, wallet_id, type, amount_cents SIGNED, reference_type, reference_id, idempotency_key UNIQUE, actor_id, created_at)
topups(id, wallet_id, amount_cents, status, payment_reference, confirmed_by, created_at, confirmed_at)
wallet_audit(id, actor_id, action, target_id, metadata_redacted, created_at)

El saldo se deriva del libro mayor; si se almacena una proyección, debe reconciliarse en cada operación crítica.

## Flujo
Carrera finalizada y elegible -> evento único -> validar conductor, importe y estado -> comisión 10% -> asiento negativo atómico -> actualizar proyección -> comprobante.
Recarga solicitada -> pendiente -> pago conciliado -> asiento positivo idempotente -> comprobante.

## Pruebas requeridas
- Carrera de USD 10,00 -> comisión USD 1,00.
- Evento duplicado -> un único descuento.
- Dos cargos simultáneos -> consistencia de saldo.
- Pago pendiente o rechazado -> no acreditar.
- Reverso autorizado -> asiento compensatorio.
- Conductor A no puede leer billetera B.
- Saldo insuficiente -> regla operativa por definir, sin saldos negativos accidentales.

## Pendientes antes de programar la integración
Identificar tablas reales de carreras, conductores, autenticación y pagos; comprobar dependencias, reglas para cancelaciones y momento exacto de cobro. No tocar producción VIPER ni DNS.
