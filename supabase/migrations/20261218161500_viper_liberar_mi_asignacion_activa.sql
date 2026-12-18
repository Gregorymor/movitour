-- Requires the preceding Central one-time release alert migration.
begin;
create table if not exists movitour_privado.viper_liberaciones_activas (
    id bigint generated always as identity primary key,
    viaje uuid not null,
    conductor uuid not null,
    vehiculo uuid not null,
    actor uuid not null,
    motivo text not null,
    espera_iniciada_en timestamptz,
    liberada_en timestamptz not null default pg_catalog.clock_timestamp()
);
alter table movitour_privado.viper_liberaciones_activas enable row level security;
revoke all on table movitour_privado.viper_liberaciones_activas from public, anon, authenticated;

create or replace function public.viper_liberar_mi_asignacion_activa(p_viaje uuid, p_motivo text)
returns boolean
language plpgsql
security definer
set search_path to ''
as $function$
declare
    d public.operaciones;
    c uuid := movitour_privado.viper_conductor_de_oferta();
    actor uuid := auth.uid();
    inicio_espera timestamptz;
begin
    if c is null or actor is null or p_viaje is null then return false; end if;
    if p_motivo is null or p_motivo not in (
        'Pasajero no se presentó', 'Problema con el vehículo', 'Emergencia personal',
        'El pasajero pidió cancelar', 'Carrera equivocada', 'Otro motivo'
    ) then
        raise exception using errcode='22023', message='Selecciona un motivo válido.';
    end if;

    -- Share the driver lock with the offer/acceptance transactions, and the row
    -- lock with boarding and assignment changes. Do not transfer active trips.
    perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended('viper-oferta:' || c::text, 0));
    select o.* into d from public.operaciones o
     where o.id=p_viaje and o.conductor_id=c and o.vehiculo_id is not null and o.estado='aceptada'
       and not coalesce(o.es_prueba,false)
     for update;
    if not found then return false; end if;
    if exists(select 1 from movitour_privado.viper_cierre_conductor f where f.operacion=p_viaje)
       or exists(select 1 from movitour_privado.eventos_app_conductor e
                 where e.operacion=p_viaje and e.conductor=c and e.estado in ('en_curso','finalizada'))
    then return false; end if;
    select w.iniciada_en into inicio_espera from movitour_privado.viper_espera_carrera w
     where w.viaje=p_viaje and w.conductor=c;

    -- Returning to 'solicitada' is not the same as re-offering. Preserve fare,
    -- customer, route and timestamps; existing triggers reset dynamic markers.
    update public.operaciones o set conductor_id=null, vehiculo_id=null, estado='solicitada'
     where o.id=p_viaje and o.conductor_id=c and o.vehiculo_id=d.vehiculo_id and o.estado='aceptada';
    if not found then return false; end if;
    delete from movitour_privado.viper_oferta_despacho o where o.operacion=p_viaje;
    insert into movitour_privado.viper_liberaciones_activas(viaje,conductor,vehiculo,actor,motivo,espera_iniciada_en)
        values(p_viaje,c,d.vehiculo_id,actor,p_motivo,inicio_espera);
    perform movitour_privado.viper_emitir_alerta_liberacion(p_viaje, d.vehiculo_id, p_motivo);
    return true;
end;
$function$;
revoke all on function public.viper_liberar_mi_asignacion_activa(uuid,text) from public, anon, authenticated;
grant execute on function public.viper_liberar_mi_asignacion_activa(uuid,text) to authenticated;
commit;
