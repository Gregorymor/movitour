# Billetera Movitour — pruebas de comisión controlada y reversos

Entorno probado: Supabase **Movitour Pruebas**, esquema `billetera`. Sin cambios en producción.

## Alcance implementado
- `billetera.simular_comision_calculada(p_operacion uuid)`: valida que la carrera exista, sea ficticia y esté finalizada. Obtiene la base de `public.operaciones.valor_conductor` en la propia base de datos, redondeada a centavos, y calcula **10 % provisional, sin IVA adicional**. No acepta importes ni porcentajes entregados por el navegador. Bloquea la fila de carrera y la cuenta para proteger frente a solicitudes simultáneas. Rechaza saldos insuficientes. Conserva idempotencia.
- `billetera.simular_reverso_comision(p_operacion uuid,p_motivo text)`: valida carrera ficticia y comisión simulada previa, exige motivo, reintegra el importe íntegro y registra movimiento y auditoría, una sola vez.
- Ambas funciones son `SECURITY INVOKER` en esquema privado y tienen `EXECUTE=false` para `anon` y `authenticated`. **Solo operadores privilegiados de pruebas** pueden utilizarlas; ningún botón del conductor realiza estos descuentos.

## Ensayos SQL ejecutados (transacciones reversibles)
1. Carrera ficticia finalizada con valor conductor USD 12,50 y saldo ficticio de USD 20,00: deducción USD 1,25 → USD 18,75.
2. Repetir el cálculo sobre la misma carrera: sin doble descuento.
3. Revertir comisión con motivo explícito: saldo USD 20,00.
4. Repetir reverso: sin doble devolución; un movimiento comisión y uno reverso.
5. Carrera aún solicitada: comisión rechazada.
6. Carrera finalizada con saldo insuficiente: comisión rechazada, sin movimiento de cargo.
7. Intento de reverso sin comisión previa: rechazado.
8. Las subtransacciones se revirtieron; cuentas, movimientos y auditoría finalizaron en cero.
9. Permisos de ambos procedimientos: `anon=false`, `authenticated=false`.

## Importante para producción
- La base **`valor_conductor` es una hipótesis provisional**, no aprobación gerencial definitiva del origen de la tarifa. No efectuar cobros reales ni publicar cálculo automático hasta aprobarla.
- Quedan pendientes pruebas de concurrencia simultánea a nivel de clientes, escenarios de tarifas modificadas después del cierre, reglas comerciales de saldo insuficiente, reversos asociados con anulaciones según flujo real de despacho, soporte y operaciones.
- La consulta de saldo de conductor sí existe como RPC autenticada, pero debe probarse con sesiones reales y app publicada en pruebas.
- El analizador de seguridad de Supabase mantiene avisos de funciones `SECURITY DEFINER` expuestas a usuarios autenticados en las RPC de consulta/solicitud: auditoría y validación E2E obligatoria. Más información: https://supabase.com/docs/guides/database/database-linter?lint=0029_authenticated_security_definer_function_executable
- No fusionar la solicitud de cambios a producción hasta completar validación operativa.

**Resultado:** simulaciones con cálculo determinado por servidor y reversos idempotentes probadas; billetera de dinero real **NO terminada**.
