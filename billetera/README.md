# Billetera Movitour — integración controlada v1

## Estado real
En **Supabase Movitour Pruebas** ya existen el esquema privado `billetera` (cuentas, movimientos, auditoría y solicitudes_recarga) y las funciones públicas autenticadas `consultar_mi_billetera()`, `solicitar_recarga_billetera(p_importe_centavos,p_clave_solicitud)` y `listar_recargas_billetera_gerencia(p_limite)`. No duplicar tablas ni aplicar otro esquema wallet.

Esta rama agrega una interfaz de conductor separada del despacho: `ui/billetera-conductor.js` y `ui/billetera-conductor.css`. **Sin conexión directa a producción.**

## Integración tras revisión en entorno de pruebas
1. Cargar el CSS desde la aplicación de conductores.
2. Importar `mountBilletera` desde `/billetera/ui/billetera-conductor.js`.
3. Con la sesión Supabase del conductor ya establecida, invocar `mountBilletera(document.getElementById('billetera-root'), supabase)`.
4. Conservar el objeto devuelto y ejecutar `destroy()` al abandonar la pantalla o cerrar sesión.
5. La interfaz consulta saldo y movimientos con `consultar_mi_billetera` y crea solo **solicitudes de prueba**, no cobros.
6. No publicar sin probar en Android/iPhone/Windows y sin verificar roles, RLS, estados de carreras y comisiones.

### Condiciones y seguridad
- La comisión de carrera es **10 % sin IVA añadido**, según especificación interna, y se calcula en el backend. La interfaz nunca decide ni escribe comisiones.
- No permitir pagos reales, acreditaciones automáticas, ni dar al cliente una clave `service_role`.
- `consultar_mi_billetera` exige exactamente una vinculación activa conductor/usuario.
- Las solicitudes de demostración admiten USD 1–1000, máximo tres pendientes (restricción del backend de pruebas).
- Los movimientos y ajustes deben quedar auditados y ser idempotentes; la validación fiscal es previa a dinero real.
- Esta rama no modifica `index.html`, no contiene secretos y no se fusionó con `main`.

### Pruebas manuales obligatorias
- Conductor autorizado ve únicamente su saldo; conductor no vinculado obtiene error.
- Dos conductores no pueden ver movimientos ajenos.
- Solicitud entre 1 y 1000 USD se registra como simulación, no aumenta saldo.
- Solicitudes duplicadas no crean cobros; el saldo nunca cambia por solo solicitar.
- El flujo de despacho sigue funcionando sin la billetera.
- No iniciar comisiones en producción hasta validación por el propietario.
