-- Only Viper. The Android button starts a server clock; billing reads existing espera_minutos.
begin;
create table movitour_privado.viper_espera_carrera(
    viaje uuid primary key references public.operaciones(id) on delete cascade,
    conductor uuid not null,
    iniciada_en timestamptz not null default pg_catalog.clock_timestamp()
);
alter table movitour_privado.viper_espera_carrera enable row level security;
revoke all on movitour_privado.viper_espera_carrera from public, anon, authenticated;

create function movitour_privado.registrar_espera_viper(p_viaje uuid)
returns text language plpgsql security definer set search_path='' as $fn$
declare c uuid;
begin
    select o.conductor_id into c from public.operaciones o
    where o.id=p_viaje and o.estado='aceptada'
      and movitour_privado.es_conductor_activo_asignado(o.conductor_id)
    for update;
    if not found then return 'no_disponible'; end if;
    insert into movitour_privado.viper_espera_carrera(viaje,conductor)
        values(p_viaje,c)
        on conflict(viaje) do update set conductor=excluded.conductor, iniciada_en=excluded.iniciada_en
        where viper_espera_carrera.conductor is distinct from excluded.conductor;
    return 'en_espera';
end;
$fn$;
revoke all on function movitour_privado.registrar_espera_viper(uuid) from public, anon, authenticated;
grant execute on function movitour_privado.registrar_espera_viper(uuid) to authenticated;

create function movitour_privado.etapas_espera_viper(p_ids uuid[])
returns table(id uuid,etapa text,iniciada_en timestamptz)
language sql stable security definer set search_path='' as $fn$
select o.id, 'en_espera'::text, w.iniciada_en
from public.operaciones o
join movitour_privado.viper_espera_carrera w on w.viaje=o.id and w.conductor=o.conductor_id
where cardinality(p_ids) between 1 and 70 and o.id=any(p_ids)
  and o.estado='aceptada' and movitour_privado.es_conductor_activo_asignado(o.conductor_id);
$fn$;
revoke all on function movitour_privado.etapas_espera_viper(uuid[]) from public, anon, authenticated;
grant execute on function movitour_privado.etapas_espera_viper(uuid[]) to authenticated;

create function public.viper_etapas_carreras(p_ids uuid[])
returns table(id uuid,etapa text,iniciada_en timestamptz)
language sql stable security invoker set search_path='' as $fn$
select * from movitour_privado.etapas_espera_viper(p_ids);
$fn$;
revoke all on function public.viper_etapas_carreras(uuid[]) from public, anon, authenticated;
grant execute on function public.viper_etapas_carreras(uuid[]) to authenticated;

create function public.viper_registrar_etapa_conductor(p_viaje uuid,p_etapa text)
returns text language sql security invoker set search_path='' as $fn$
select case p_etapa
  when 'en_espera' then movitour_privado.registrar_espera_viper(p_viaje)
  when 'a_bordo' then public.mv_avanzar_carrera_conductor(p_viaje,'abordar')
  else 'accion_invalida'
end;
$fn$;
revoke all on function public.viper_registrar_etapa_conductor(uuid,text) from public, anon, authenticated;
grant execute on function public.viper_registrar_etapa_conductor(uuid,text) to authenticated;

create function movitour_privado.finalizar_espera_viper()
returns trigger language plpgsql security definer set search_path='' as $fn$
declare inicio timestamptz;
begin
    -- Only a boarding of the same driver freezes and saves completed minutes.
    if old.estado='aceptada' and new.estado='en_curso' and old.conductor_id=new.conductor_id then
        select w.iniciada_en into inicio from movitour_privado.viper_espera_carrera w
        where w.viaje=old.id and w.conductor=old.conductor_id;
        if found then
            new.espera_minutos := greatest(coalesce(new.espera_minutos,0),
                greatest(0, floor(extract(epoch from (pg_catalog.clock_timestamp()-inicio))/60)::integer));
        end if;
    end if;
    if old.estado='aceptada' and (new.estado is distinct from old.estado or new.conductor_id is distinct from old.conductor_id) then
        delete from movitour_privado.viper_espera_carrera where viaje=old.id;
    end if;
    return new;
end;
$fn$;
revoke all on function movitour_privado.finalizar_espera_viper() from public, anon, authenticated;
create trigger viper_guardar_minutos_espera
before update of estado, conductor_id on public.operaciones
for each row execute function movitour_privado.finalizar_espera_viper();
commit;
