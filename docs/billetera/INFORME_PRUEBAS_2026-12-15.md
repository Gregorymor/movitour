# Billetera Movitour — Verificación de integración (15-12-2026)

## Entorno
- Supabase `Movitour Pruebas` (proyecto splnhwgnogbzcvwnkecb).
- Código: rama `feature/billetera-movitour`.
- No se modificó producción ni se habilitaron cobros.

## Pruebas realizadas y verificadas
1. **Recarga simulada:** ingreso ficticio de 2.000 centavos sobre conductor existente, dentro de subtransacción revertida.
2. **Idempotencia:** dos ejecuciones con misma clave y monto devolvieron saldo de 2.000 centavos; un único movimiento.
3. **Clave reutilizada con importe diferente:** error `Clave de idempotencia reutilizada`.
4. **Reversión automática del ensayo:** cuentas y movimientos quedaron en 0.
5. **Comisión sobre carrera inexistente:** rechazada con `Solo carreras ficticias finalizadas con conductor`.
6. **Recarga con conductor nulo:** rechazada.
7. **Consulta sin sesión:** rechazada (`Sesión requerida`).
8. **Permisos de consulta:** `anon` sin ejecución; `authenticated` con ejecución; sin privilegios directos al esquema privado.
9. **RLS:** las cuatro tablas privadas tienen RLS activo.

## Resultado del analizador de seguridad
- Linter informa `authenticated_security_definer_function_executable` para `public.consultar_mi_billetera`, además de una función anterior de despacho. La función nueva es una excepción **intencional** para lectura, con control explícito de `auth.uid()` y vínculo único en `accesos_conductores`. **Requiere revisión independiente y prueba con usuarios de cuentas distintas antes de publicar.**
- `rls_enabled_no_policy` en tablas del esquema `billetera` es intencional: no se concede acceso a clientes y las funciones de escritura internas no son públicas.
- El linter también notificó asuntos preexistentes fuera del módulo, que no se modificaron.

## Pendientes que impiden declararlo terminado
- Pruebas con dos usuarios reales de prueba y comprobación de aislamiento.
- Definir con Gerencia base exacta del 10 % (`valor_conductor` o `valor_cliente`) y política de saldo insuficiente.
- Ciclo de ajustes/anulaciones y reversos, sin duplicaciones.
- Aprobación/validación antifraude de pagos antes de confirmar recargas.
- Integración completa en portal conductor existente y panel Gerencia.
- Pruebas de concurrencia, regresión, control de acceso y publicación autorizada.

**Conclusión:** el backend privado de demostración, la consulta autenticada y las pruebas básicas han avanzado; NO hay billetera con dinero real lista para producción.
