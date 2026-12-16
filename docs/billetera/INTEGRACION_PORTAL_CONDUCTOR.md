# Integración de Billetera Movitour en portal conductor — revisión técnica

## Repositorios verificados
- Núcleo de despacho: `Gregorymor/movitour` (rama de billetera: `feature/billetera-movitour`).
- Despliegue conductor: `Gregorymor/movitour-conductor-deploy`, repositorio PRIVADO, rama principal `main`.
- Este segundo repositorio debe inspeccionarse antes de integrar un botón al menú del conductor. **No editar directamente main** ni asumir que el frontend conductor está en el `index.html` del núcleo.

## API disponible solo en Supabase Movitour Pruebas
- `public.consultar_mi_billetera()`: lectura por `auth.uid()`, verificación de vínculo único activo con conductor, saldo pagado, saldo promocional y hasta 30 movimientos.
- En el cliente conectado, usar `supabase.rpc('consultar_mi_billetera')` sin aceptar `conductor_id` de la pantalla.
- Módulo reutilizable de lectura: `prototipos/billetera/consulta-autenticada.mjs` (rama de desarrollo). Usa contenido de texto, sin insertar HTML remoto.
- Funciones `billetera.simular_recarga` y `billetera.simular_comision`: funciones internas **sin ejecución pública**, NO se deben llamar desde navegador ni exponer directamente.
- Sin habilitación para cobros reales.

## Regla de cierre de carrera detectada
La base de pruebas tiene un disparador existente `movitour_privado.controlar_avisos_cierre` que impide insertar una operación ya finalizada y exige confirmar los avisos a conductor y cliente antes de cambiar a finalizada. Una prueba ingenua de insertar la carrera directamente finalizada fue correctamente rechazada por el disparador. **No eliminar ni desactivar este control** para probar la billetera; respetar el flujo normal de despacho.

## Plan de integración seguro
1. Ubicar código fuente real del portal conductor y confirmar autenticación existente, sin duplicar login.
2. Agregar botón `Mi billetera` en `Mi cuenta`; mantener versión existente de la app sin cambios hasta prueba de regresión.
3. Importar módulo de lectura; reutilizar cliente Supabase autenticado con configuración correspondiente a pruebas. No publicar llaves secretas.
4. Mostrar saldo pagado y promocional por separado, movimientos y aviso `Entorno de pruebas`.
5. Mantener botones de recarga deshabilitados hasta que exista flujo de aprobación/conciliación de pago validado por backend.
6. Probar conductor A, conductor B, sesión caducada y sin vínculo. Nadie debe poder consultar otra cuenta.
7. Probar comisiones de carreras de prueba siguiendo flujo completo de aviso conductor + cliente, dentro de transacciones revertidas.
8. No liberar a producción hasta aprobar base de comisión (p. ej. `valor_conductor` vs `valor_cliente`), reversos, saldo insuficiente, legalidad y controles de riesgo.

## Evidencia
En Supabase Pruebas se verificaron previamente pruebas de idempotencia de recargas, denegación sin sesión, rechazo de carrera inexistente y permisos para `anon`. El intento de crear directamente una carrera finalizada se rechazó por el disparador preexistente; no se omitió el error ni se cambió la regla.

## Estado
Documento de integración listo; aplicación del conductor todavía NO actualizada ni publicada. Base productiva intacta.
