-- Candidate for staging only. Keep the scheduled date, voucher and tariff intact.
begin;
create table if not exists movitour_privado.viper_inicio_anticipado (
    id bigint generated always as identity primary key,
    viaje uuid not null,
    conductor uuid not null,
    actor uuid not null,
    fecha_programada timestamptz not null,
    iniciado_en timestamptz not null default clock_timestamp(),
    cerrado_en timestamptz
);
alter table movitour_privado.viper_inicio_anticipado enable row level security;
revoke all on movitour_privado.viper_inicio_anticipado from public, anon, authenticated;
create unique index if not exists viper_un_inicio_anticipado
    on movitour_privado.viper_inicio_anticipado(viaje) where cerrado_en is null;

create or replace function movitour_privado.viper_cerrar_inicio_anticipado()
returns trigger language plpgsql security definer set search_path = '' as $$
begin
    if tg_op = 'DELETE' then
        update movitour_privado.viper_inicio_anticipado set cerrado_en=clock_timestamp()
        where viaje=old.id and cerrado_en is null;
        return old;
    end if;
    if new.estado is distinct from 'aceptada'
       or new.conductor_id is distinct from old.conductor_id
       or new.fecha_servicio is distinct from old.fecha_servicio then
        update movitour_privado.viper_inicio_anticipado set cerrado_en=clock_timestamp()
        where viaje=old.id and cerrado_en is null;
    end if;
    return new;
end $$;
revoke all on function movitour_privado.viper_cerrar_inicio_anticipado() from public, anon, authenticated;
drop trigger if exists viper_cerrar_inicio_anticipado on public.operaciones;
create trigger viper_cerrar_inicio_anticipado
after update of estado, conductor_id, fecha_servicio or delete on public.operaciones
for each row execute function movitour_privado.viper_cerrar_inicio_anticipado();

create or replace function public.viper_aceptar_mi_programada_antes(p_viaje uuid)
returns boolean language plpgsql security definer set search_path = '' as $$
declare
    c uuid:=movitour_privado.viper_conductor_de_oferta();
    actor_actual uuid:=auth.uid();
    d public.operaciones;
    ahora timestamptz;
    local_fecha timestamp;
    creado_local timestamp;
begin
    if c is null or actor_actual is null or p_viaje is null then return false; end if;
    perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('viper-oferta:'||c::text,0));
    select o.* into d from public.operaciones o where o.id=p_viaje
      and o.conductor_id=c and o.estado in ('asignada','aceptada')
      and not coalesce(o.es_prueba,false) for update;
    if not found or d.fecha_servicio is null or d.creado_en is null then return false; end if;
    if exists(select 1 from public.operaciones o where o.id<>d.id and o.conductor_id=c
      and o.estado in ('aceptada','en_curso')) then return false; end if;
    if exists(select 1 from movitour_privado.viper_inicio_anticipado a
      where a.viaje=d.id and a.conductor=c and a.cerrado_en is null) then return true; end if;
    ahora:=clock_timestamp();
    local_fecha:=d.fecha_servicio at time zone 'America/Guayaquil';
    creado_local:=d.creado_en at time zone 'America/Guayaquil';
    if local_fecha::date <> (ahora at time zone 'America/Guayaquil')::date
       or local_fecha::time=time '12:00:59.917' or d.fecha_servicio <= ahora
       or not (local_fecha::date>creado_local::date or d.fecha_servicio>=d.creado_en+interval '50 minutes')
       or not exists(select 1 from public.empleados e where e.id=d.empleado_id and e.activo is true)
    then return false; end if;
    if public.aceptar_carrera_conductor(d.id) is not true then return false; end if;
    insert into movitour_privado.viper_inicio_anticipado(viaje,conductor,actor,fecha_programada)
    values(d.id,c,actor_actual,d.fecha_servicio);
    return true;
end $$;
revoke all on function public.viper_aceptar_mi_programada_antes(uuid) from public, anon, authenticated;
grant execute on function public.viper_aceptar_mi_programada_antes(uuid) to authenticated;

create or replace function public.viper_mis_inicios_anticipados()
returns jsonb language sql stable security definer set search_path = '' as $$
select coalesce(jsonb_agg(a.viaje),'[]'::jsonb)
from movitour_privado.viper_inicio_anticipado a
join public.operaciones o on o.id=a.viaje and o.conductor_id=a.conductor
where a.cerrado_en is null and a.conductor=movitour_privado.viper_conductor_de_oferta()
and o.estado='aceptada' and o.fecha_servicio=a.fecha_programada;
$$;
revoke all on function public.viper_mis_inicios_anticipados() from public, anon, authenticated;
grant execute on function public.viper_mis_inicios_anticipados() to authenticated;
commit;
