# Chat por carrera — candidato, no publicado
1. Probar `android-driver/sql/chat-carrera.sql` en una base aislada, nunca contra producción con los fixtures.
2. El cliente Viper necesita una cuenta particular vinculada a su propio pasajero VIP; no se usan coincidencias de correo/teléfono. Las cuentas corporativas compartidas no reciben conversaciones personales.
3. Central requiere administración u operaciones y permiso de Despacho. El conductor solo ve una carrera asignada mientras su acceso esté activo.
4. Canales: conductor/Central, cliente/Central, compartido de carrera con tres participantes. Si se reasigna la carrera, el nuevo conductor nunca hereda el historial del anterior. Terminadas recientes quedan de solo lectura. Textos hasta mil caracteres, rate limit y reintentos con identificador.
5. El cliente Android muestra Chat arriba sin cambiar de aplicación. No añade avisos del sistema. El candidato Viper separado añade el panel de Central y la página `chat-cliente.html`; desplegar solo después de verificar la RPC en una cuenta de pruebas.
6. Validaciones de servidor aisladas: ejecutar los SQL en el orden `chat-test-fixture.sql`, `chat-carrera.sql`, `chat-test-assertions.sql` en una base vacía. No ejecutar los fixtures sobre Supabase activo.
