# Billetera Movitour — Cierre de entrega técnica en entorno de pruebas (15-12-2026)

## Alcance implementado
**Código:**
- `Gregorymor/movitour`, rama `feature/billetera-movitour`: estructura SQL privada, funciones internas de simulación, consulta autenticada, solicitudes pendientes sin pago, consulta/rechazo administrativo, test integral reversible y documentación.
- `Gregorymor/movitour-pruebas`, rama `feature/billetera-conductor`, PR borrador #1: portal conductor con panel Mi billetera, dos saldos separados, historial, solicitudes ficticias y botón de actualización; vista Gerencia con consulta y rechazo de solicitudes.
- La interfaz de esa rama utiliza el URL y una **clave publicable** activa de Supabase **Movitour Pruebas**; se actualizó su política `connect-src` a ese destino. No contiene clave de servicio ni acceso secreto.

**Base de datos:**
- Solo proyecto Supabase `Movitour Pruebas` (`splnhwgnogbzcvwnkecb`).
- Esquema privado `billetera`: cuentas, movimientos, solicitudes de recarga y auditoría; RLS activado en las cuatro tablas, esquema inaccesible directamente al cliente.
- RPC públicas para usuarios autenticados con autorización interna:
  - `consultar_mi_billetera()`: conductor activo, vinculación única y `auth.uid()`.
  - `solicitar_recarga_billetera(importe,clave)`: petición de demostración con límites, máximo tres pendientes por cuenta e idempotencia; nunca acredita saldo.
  - `listar_recargas_billetera_gerencia(limite)`: exige perfil administrador activo.
  - `rechazar_recarga_billetera_gerencia(solicitud)`: exige perfil administrador activo, aplica transición pendiente → rechazada, genera auditoría y no acredita dinero.
- Funciones internas `billetera.simular_recarga` y `billetera.simular_comision` no son ejecutables por `anon` ni por `authenticated`.

## Pruebas ejecutadas y resultado
1. **UUID:** se detectó y corrigió el fallo `min(uuid)` en dos funciones; las pruebas posteriores pasaron.
2. **Solicitud idempotente:** misma clave/monto produce una solicitud, no dos.
3. **Aislamiento:** usando dos identidades simuladas mediante claims de prueba, el conductor B no ve solicitudes del A.
4. **Identificador reutilizado:** usar la clave del conductor A desde B es rechazado.
5. **Sin vinculación:** usuario sin conductor activo recibe rechazo.
6. **Cupo máximo:** una cuarta solicitud pendiente es rechazada.
7. **Sin acreditación:** solicitar no aumenta el saldo y no genera movimiento.
8. **Gerencia:** acceso sin perfil administrador activo rechazado; al simular temporalmente perfil administrador, listar y rechazar funcionan.
9. **Rechazo idempotente:** rechazar de nuevo no genera segundo efecto.
10. **Transacciones de ensayo revertidas:** tablas de billetera quedaron con cero cuentas, cero solicitudes y cero movimientos al finalizar las pruebas.
11. **Frontend:** validación sintáctica de su único bloque JavaScript `type=module`, tras retirar temporalmente la declaración import para el compilador de comprobación, sin ejecutarlo: PASS.
12. **ACL:** las cuatro RPC requieren `authenticated`, `anon` tiene `EXECUTE=false`; RLS y revocación directa del esquema se mantienen.

Las identidades de PostgreSQL fueron *simuladas* para las pruebas SQL, NO reemplazan una prueba E2E con el navegador y sesiones reales.

## Hallazgos de seguridad
- El analizador Supabase avisa `authenticated_security_definer_function_executable` sobre las cuatro RPC: el uso de privilegios se limita con controles explícitos de `auth.uid()` y perfil/vinculación, pero se requiere auditoría independiente y pruebas de autorización con sesiones reales antes de producción. Referencia: https://supabase.com/docs/guides/database/database-linter?lint=0029_authenticated_security_definer_function_executable
- `rls_enabled_no_policy` en esquema privado es intencional por falta de permisos directos.
- La política `perfiles_editar` de la aplicación existe con restricción administrativa; esta entrega NO la modificó.
- En la base de pruebas no hay perfiles de Gerencia activos disponibles para pruebas de interfaz, por lo que la prueba de privilegios administrativos se realizó dentro de transacción revertida.

## Alcance no entregado / bloqueos de producción
1. PR #1 permanece **draft**, sin fusionar ni desplegar; no hay confirmación de pantalla visible en web o APK real.
2. No se conectaron procesadores de pagos ni se validó una transferencia bancaria. Solicitudes ficticias NO cobran ni acreditan.
3. Descuento automático real por carrera, definición de base exacta del 10 %, saldos insuficientes, reversos por anulaciones y ajustes y comprobantes **pendientes**.
4. Requiere pruebas E2E con conductor A, conductor B, usuario gerente y sesión expirada sobre URL de pruebas publicada; regresión PC/iPhone/Android, seguridad, respaldo y autorización de publicación.
5. Revisión de obligaciones tributarias y tratamiento de fondos antes de dinero real.

## Seguridad de operación
- Sin operaciones con dinero real.
- No se modificó Supabase Movitour de producción ni VIPER.
- No se añadieron servicios de pago con costo.
- La rama de pruebas y el PR constituyen una **entrega de desarrollo verificable**, no un producto financiero operativo.
