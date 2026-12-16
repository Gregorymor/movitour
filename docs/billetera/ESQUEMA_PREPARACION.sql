-- Billetera Movitour: esquema aislado de preparación.
-- NO ejecutar en producción sin respaldo, revisión legal y aprobación.
-- Requiere PostgreSQL 17 / Supabase; no mueve dinero ni afecta operaciones.
begin;
create schema if not exists billetera;
create table if not exists billetera.cuentas (
 id uuid primary key default gen_random_uuid(),
 conductor_id uuid not null unique references public.conductores(id) on delete restrict,
 saldo_pagado_centavos bigint not null default 0 check(saldo_pagado_centavos>=0),
 saldo_promocional_centavos bigint not null default 0 check(saldo_promocional_centavos>=0),
 moneda text not null default 'USD' check(moneda='USD'),
 creada_en timestamptz not null default now()
);
create table if not exists billetera.movimientos (
 id uuid primary key default gen_random_uuid(),
 cuenta_id uuid not null references billetera.cuentas(id) on delete restrict,
 tipo text not null check(tipo in ('recarga_confirmada','promocion_aprobada','comision_carrera','reverso_comision','ajuste_autorizado')),
 bolsillo text not null check(bolsillo in ('pagado','promocional')),
 delta_centavos bigint not null check(delta_centavos<>0),
 referencia text not null,
 clave_idempotencia text not null unique,
 descripcion text,
 creado_en timestamptz not null default now(),
 constraint movimiento_referencia_no_vacia check(length(trim(referencia))>0)
);
create index if not exists movimientos_cuenta_fecha on billetera.movimientos(cuenta_id,creado_en desc);
create table if not exists billetera.solicitudes_recarga (
 id uuid primary key default gen_random_uuid(),
 cuenta_id uuid not null references billetera.cuentas(id) on delete restrict,
 importe_centavos bigint not null check(importe_centavos>0),
 estado text not null default 'pendiente' check(estado in ('pendiente','rechazada','confirmada')),
 referencia_externa text unique,
 solicitada_en timestamptz not null default now(),
 confirmada_en timestamptz,
 constraint recarga_confirmacion_consistente check(estado <> 'confirmada' or confirmada_en is not null)
);
create table if not exists billetera.auditoria (
 id bigint generated always as identity primary key,
 accion text not null,
 actor_id uuid,
 objeto_id uuid,
 datos jsonb not null default '{}'::jsonb,
 creada_en timestamptz not null default now()
);
-- No se habilita acceso directo al cliente: acceso exclusivamente mediante
-- backend validado con identidad, permisos y transacciones atómicas.
revoke all on schema billetera from public, anon, authenticated;
revoke all on all tables in schema billetera from public, anon, authenticated;
alter table billetera.cuentas enable row level security;
alter table billetera.movimientos enable row level security;
alter table billetera.solicitudes_recarga enable row level security;
alter table billetera.auditoria enable row level security;
commit;

-- PENDIENTE: funciones de aplicación de cargos con idempotencia y validación
-- de origen (carrera finalizada no ficticia), sin permisos de ejecución pública.
-- PENDIENTE: decidir si la base del 10 % es valor_conductor u otro campo.
-- PENDIENTE: validar el comportamiento de ajustes y anulaciones.
