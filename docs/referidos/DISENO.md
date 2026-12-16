# Diseño funcional y técnico — Referidos y Premios Movitour
Fecha: 2026-12-15. Estado: propuesta documentada, no implementada ni desplegada.
Subdominio previsto: referidos.moviturs.com. Integración con VIPER existente sin duplicar usuarios.

## Regla de atribución
- Cada usuario puede invitar ilimitadas personas.
- Relación directa única: invitado -> referidor directo, validada al registrarse.
- El árbol puede continuar creciendo, pero las recompensas se atribuyen EXCLUSIVAMENTE al referidor directo; ninguna comisión o premio indirecto se transmite a antecesores.
- Visualización opcional de hasta dos niveles (directos y sus invitados), sin derecho a recompensas sobre el segundo nivel.
- Prohibir auto-referidos, referencias circulares, duplicación de registros y cambio retroactivo de patrocinador sin revisión.
- No hay obligación de compra o cuota de ingreso para participar.

## Pantallas
1. Portal público: cómo funciona, condiciones, privacidad, registro por código.
2. Mis referidos: código SCM/CON/DIR/EMP según perfil existente, enlace compartible, invitaciones WhatsApp/correo, enviados, abiertos cuando sea medible con consentimiento, registrados, confirmados.
3. Beneficios: catálogo de premios disponibles, requisitos, vigencia, solicitudes, estado y entregas.
4. Gerencia: campañas, segmentos elegibles, cupos, aprobaciones, inventario de artículos, métricas, bitácora.
5. Auditoría: historial de atribución y entregas, reversos, alertas por abuso.

## Tipos de premios configurables (todos desactivados inicialmente)
- Pasajeros: descuento de carrera, viaje promocional.
- Conductores: saldo promocional de billetera separado de saldo pagado; reconocimiento por desempeño independiente de referidos.
- Artículos: camiseta, vaso, llavero, pluma.
- Empresas/socios: beneficio comercial aprobado.
- Cada campaña define audiencia, actividad verificable, valor/cupo, presupuesto, fechas, límite por usuario, validación, aprobación y condiciones.
- Nunca acreditar automáticamente dinero o recargas reales antes de aprobación contable/legal y pruebas.

## Modelo propuesto (adaptar al esquema existente)
referral_codes(id, user_id, code UNIQUE, segment, active)
referral_invites(id, inviter_id, invitee_contact_hash, channel, token UNIQUE, status, created_at)
referral_relations(id, invitee_user_id UNIQUE, direct_referrer_user_id, invite_id, verified_at)
reward_campaigns(id, title, reward_type, audience, eligibility_rules, budget_cents, starts_at, ends_at, status)
reward_grants(id, campaign_id, beneficiary_user_id, referral_relation_id NULL, reason, status, approved_by, idempotency_key UNIQUE)
reward_redemptions(id, reward_grant_id UNIQUE, delivery_reference, redeemed_at)
referral_audit(id, actor_id, action, subject_id, created_at)

## Servicios y permisos
- Reutilizar autenticación y roles de VIPER mediante integración validada; no compartir secretos ni crear una segunda base de contraseñas.
- API de invitaciones, atribución, campañas, premios y reportes con controles de permisos en backend.
- Usuarios consultan solo sus datos; Gerencia administra campañas; operador tramita entregas sin modificar reglas; auditor solo lectura.
- Contactos cifrados o minimizados, consentimiento para comunicaciones, límite de envíos, protección contra spam y fraude.

## Reglas de integridad
- Atribución directa inmutable tras confirmación, salvo procedimiento auditado.
- Beneficio solo tras evento verificable y reglas de campaña, con idempotencia.
- No contabilizar invitados no confirmados como altas efectivas.
- No permitir gasto superior al presupuesto autorizado; transacciones atómicas.
- Registro de entrega y cancelación mediante eventos, sin borrar historial.
- Separar promociones de referidos de incentivos por desempeño.

## Pruebas de aceptación
- A invita B, B invita C: A obtiene elegibilidad por B; B por C; A no por C.
- A invita 100 personas: sin límite artificial de invitados.
- C invita D: B no obtiene recompensa por D.
- Repetir invitación o evento: no duplica relaciones ni premios.
- Un usuario no puede referirse a sí mismo ni consultar datos ajenos.
- Campaña inactiva o sin presupuesto: no entrega recompensas.
- Reversos y entregas auditables; no afectar carreras ni saldo de producción.

## Implementación por fases
0. Inventario y auditoría del módulo de referidos existente, endpoints, esquema y permisos.
1. Adaptar relaciones directas y códigos; migración reversible y respaldo.
2. Portal responsive y enlaces compartibles.
3. Catálogo y panel de Gerencia, campañas inactivas.
4. Pruebas funcionales, seguridad, rendimiento y regresión en entorno de pruebas.
5. Revisión jurídica, privacidad y aprobación de incentivos.
6. DNS y despliegue solo con autorización expresa y plan de reversión.

## Pendientes
Confirmar condiciones de cada premio, reglas de caducidad y entrega, identidad legal del programa y canales de contacto. No se han modificado DNS, VIPER ni datos de producción.
