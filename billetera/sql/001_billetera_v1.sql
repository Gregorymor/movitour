-- Billetera Movitour v1 | SOLO ejecutar primero en Movitour Pruebas
-- Ledger interno de puntos/saldo representativo en centavos USD; pagos reales deshabilitados.
create schema if not exists movitour_billetera;

create table if not exists public.billetera_cuentas (
  conductor_id uuid primary key references public.conductores(id) on delete restrict,
  saldo_centavos bigint not null default 0 check (saldo_centavos >= 0),
  moneda text not null default 'USD' check (moneda = 'USD'),
  creada_en timestamptz not null default now(),
  actualizada_en timestamptz not null default now()
);
create table if not exists public.billetera_movimientos (
  id uuid primary key default gen_random_uuid(),
  conductor_id uuid not null references public.billetera_cuentas(conductor_id) on delete restrict,
  operacion_id uuid references public.operaciones(id) on delete restrict,
  clave_evento text not null unique,
  tipo text not null check (tipo in ('recarga','beneficio','reverso','ajuste_credito','comision','ajuste_debito')),
  monto_centavos bigint not null check (monto_centavos <> 0),
  saldo_resultante_centavos bigint not null check (saldo_resultante_centavos >= 0),
  descripcion text not null,
  creado_por uuid,
  creado_en timestamptz not null default now(),
  constraint billetera_movimiento_signo check (
    (tipo in ('recarga','beneficio','reverso','ajuste_credito') and monto_centavos > 0)
    or (tipo in ('comision','ajuste_debito') and monto_centavos < 0)
  ),
  constraint billetera_comision_operacion check (tipo <> 'comision' or operacion_id is not null)
);
create unique index if not exists billetera_comision_unica
  on public.billetera_movimientos(operacion_id) where tipo = 'comision';
create index if not exists billetera_movimientos_conductor_fecha
  on public.billetera_movimientos(conductor_id, creado_en desc);

alter table public.billetera_cuentas enable row level security;
alter table public.billetera_movimientos enable row level security;
revoke all on public.billetera_cuentas from public, anon, authenticated;
revoke all on public.billetera_movimientos from public, anon, authenticated;
grant select on public.billetera_cuentas to authenticated;
grant select on public.billetera_movimientos to authenticated;

drop policy if exists billetera_cuenta_propia on public.billetera_cuentas;
create policy billetera_cuenta_propia on public.billetera_cuentas for select to authenticated
using (
  exists (select 1 from public.accesos_conductores ac
    where ac.conductor_id = billetera_cuentas.conductor_id
      and ac.usuario_id = (select auth.uid()) and ac.activo = true)
  or (select movitour_privado.tiene_rol(array['administrador','finanzas']::text[]))
);
drop policy if exists billetera_movimientos_propios on public.billetera_movimientos;
create policy billetera_movimientos_propios on public.billetera_movimientos for select to authenticated
using (
  exists (select 1 from public.accesos_conductores ac
    where ac.conductor_id = billetera_movimientos.conductor_id
      and ac.usuario_id = (select auth.uid()) and ac.activo = true)
  or (select movitour_privado.tiene_rol(array['administrador','finanzas']::text[]))
);

-- Escribir SOLO desde proceso de servidor autorizado; nunca exponer el service_role al navegador.
-- SECURITY DEFINER está aislada en un esquema NO expuesto, con EXECUTE restringido.
create or replace function movitour_billetera.registrar_movimiento(
  p_conductor uuid, p_clave text, p_tipo text, p_monto_centavos bigint,
  p_descripcion text, p_operacion uuid default null, p_actor uuid default null
) returns uuid language plpgsql security definer
set search_path = pg_catalog, public, movitour_billetera
as $$
declare v_id uuid; v_saldo bigint; v_op record; v_esperado bigint;
begin
  if p_conductor is null or p_clave is null or length(trim(p_clave)) < 6
    or p_descripcion is null or length(trim(p_descripcion)) < 3 then
    raise exception 'Datos de movimiento incompletos';
  end if;
  if p_tipo not in ('recarga','beneficio','reverso','ajuste_credito','comision','ajuste_debito')
    or p_monto_centavos is null or p_monto_centavos = 0
    or (p_tipo in ('recarga','beneficio','reverso','ajuste_credito') and p_monto_centavos < 0)
    or (p_tipo in ('comision','ajuste_debito') and p_monto_centavos > 0)
  then raise exception 'Monto o tipo no permitido'; end if;
  if p_tipo = 'comision' then
    if p_operacion is null then raise exception 'La comision requiere operacion'; end if;
    select id, conductor_id, estado, valor_conductor into v_op
      from public.operaciones where id = p_operacion;
    if not found or v_op.conductor_id is distinct from p_conductor
       or lower(coalesce(v_op.estado,'')) not in ('finalizada','finalizado','terminada','terminado')
       or v_op.valor_conductor is null or v_op.valor_conductor < 0 then
      raise exception 'La carrera no esta finalizada o no pertenece al conductor';
    end if;
    v_esperado := round(v_op.valor_conductor * 10)::bigint;
    if p_monto_centavos <> -v_esperado or v_esperado = 0 then
      raise exception 'La comision debe ser el 10%% del valor del conductor';
    end if;
  elsif p_operacion is not null then
    raise exception 'Solo la comision automatica acepta referencia de operacion en v1';
  end if;

  insert into public.billetera_cuentas(conductor_id) values(p_conductor)
    on conflict(conductor_id) do nothing;
  select saldo_centavos into v_saldo from public.billetera_cuentas
    where conductor_id = p_conductor for update;
  select id into v_id from public.billetera_movimientos where clave_evento = p_clave;
  if v_id is not null then
    if not exists(select 1 from public.billetera_movimientos
      where id=v_id and conductor_id=p_conductor and tipo=p_tipo
      and monto_centavos=p_monto_centavos and operacion_id is not distinct from p_operacion)
      then raise exception 'Clave de idempotencia reutilizada con otros datos'; end if;
    return v_id;
  end if;
  if v_saldo + p_monto_centavos < 0 then raise exception 'Saldo insuficiente'; end if;
  insert into public.billetera_movimientos
    (conductor_id,operacion_id,clave_evento,tipo,monto_centavos,saldo_resultante_centavos,descripcion,creado_por)
  values (p_conductor,p_operacion,p_clave,p_tipo,p_monto_centavos,
    v_saldo+p_monto_centavos,p_descripcion,p_actor)
  returning id into v_id;
  update public.billetera_cuentas set saldo_centavos=v_saldo+p_monto_centavos,
    actualizada_en=now() where conductor_id=p_conductor;
  return v_id;
end $$;
revoke all on function movitour_billetera.registrar_movimiento(uuid,text,text,bigint,text,uuid,uuid)
  from public, anon, authenticated;
grant usage on schema movitour_billetera to service_role;
grant execute on function movitour_billetera.registrar_movimiento(uuid,text,text,bigint,text,uuid,uuid)
  to service_role;

-- Integrar mediante servidor de confianza después de validar pagos, rol y flujo de finalización.
-- No se crean triggers sobre operaciones; se evita cualquier efecto en despacho actual.
