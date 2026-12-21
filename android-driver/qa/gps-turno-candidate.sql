-- Apply only in authorized test environment first.
begin;
create table movitour_privado.viper_gps_turno (
 conductor_id uuid primary key references public.conductores(id) on delete cascade,
 vehiculo_id uuid not null references public.vehiculos(id) on delete cascade,
 usuario_id uuid not null,
 turno uuid not null,
 en_pausa boolean not null,
 vence_en timestamptz not null
);
alter table movitour_privado.viper_gps_turno enable row level security;
revoke all on movitour_privado.viper_gps_turno from public, anon, authenticated;
create index viper_gps_turno_vence_idx on movitour_privado.viper_gps_turno(vence_en);

create function public.viper_gps_turno_pulso(p_turno uuid,p_en_pausa boolean)
returns boolean language plpgsql security definer set search_path to '' as $$
declare c uuid:=movitour_privado.viper_conductor_de_oferta(); v uuid; t timestamptz:=clock_timestamp();
begin
 if c is null or auth.uid() is null or p_turno is null or p_en_pausa is null then return false; end if;
 select case when count(distinct o.vehiculo_id)=1 then (array_agg(o.vehiculo_id))[1] end into v
 from public.operaciones o join public.vehiculos a on a.id=o.vehiculo_id and a.conductor_id=c
 where o.conductor_id=c and o.estado in ('aceptada','en_curso') and a.estado in ('disponible','en_servicio') and nullif(btrim(a.numero_unidad),'') is not null;
 if v is null then
  select case when count(*)=1 then (array_agg(a.id))[1] end into v from public.vehiculos a
  where a.conductor_id=c and a.estado in ('disponible','en_servicio') and nullif(btrim(a.numero_unidad),'') is not null;
 end if;
 if v is null then return false; end if;
 insert into movitour_privado.viper_gps_turno (conductor_id,vehiculo_id,usuario_id,turno,en_pausa,vence_en)
 values(c,v,auth.uid(),p_turno,p_en_pausa,t+interval '65 seconds')
 on conflict(conductor_id) do update set vehiculo_id=excluded.vehiculo_id,usuario_id=excluded.usuario_id,turno=excluded.turno,en_pausa=excluded.en_pausa,vence_en=excluded.vence_en
 where (viper_gps_turno.usuario_id=excluded.usuario_id and viper_gps_turno.turno=excluded.turno) or viper_gps_turno.vence_en<=t;
 return found;
end $$;
create function public.viper_gps_turno_finalizar(p_turno uuid)
returns boolean language plpgsql security definer set search_path to '' as $$
declare c uuid; v uuid;
begin
 if auth.uid() is null or p_turno is null then return false; end if;
 delete from movitour_privado.viper_gps_turno s where s.usuario_id=auth.uid() and s.turno=p_turno returning s.conductor_id,s.vehiculo_id into c,v;
 if c is null then return false; end if;
 delete from movitour_privado.viper_ultima_posicion_unidad p where p.conductor_id=c and p.vehiculo_id=v;
 return true;
end $$;
create function public.viper_unidades_gps_v3()
returns table(unidad text,servicio text,lat double precision,lng double precision,precision_m integer,recibido_en timestamptz,visible_hasta timestamptz)
language plpgsql stable security definer set search_path to '' as $$
begin
 if auth.uid() is null or not coalesce(movitour_privado.tiene_rol(array['administrador'])
 or (movitour_privado.tiene_rol(array['operaciones']) and movitour_privado.personal_permite(array['despacho'])),false)
 then raise exception 'Acceso reservado a Despacho' using errcode='42501'; end if;
 return query
 select v.numero_unidad,case when h.en_pausa or (h.turno is null and p.en_pausa) then 'En pausa'
 when exists(select 1 from public.operaciones o where o.conductor_id=c.id and o.vehiculo_id=v.id and o.estado in ('aceptada','en_curso')) then 'En servicio'
 else 'En línea' end,p.lat,p.lng,p.precision_m,p.recibido_en,
 coalesce(h.vence_en,p.recibido_en+interval '90 seconds')
 from public.vehiculos v join public.conductores c on c.id=v.conductor_id and c.activo and not coalesce(c.despacho_suspendido,false)
 left join movitour_privado.viper_gps_turno h on h.vehiculo_id=v.id and h.conductor_id=c.id and h.vence_en>statement_timestamp()
 and exists(select 1 from public.accesos_conductores ah where ah.usuario_id=h.usuario_id and ah.conductor_id=c.id and ah.activo)
 left join movitour_privado.viper_gps_turno historial on historial.conductor_id=c.id and historial.vehiculo_id=v.id
 left join movitour_privado.viper_ultima_posicion_unidad p on p.vehiculo_id=v.id and p.conductor_id=c.id
 and p.recibido_en>statement_timestamp()-case when h.turno is not null then interval '4 minutes' else interval '90 seconds' end
 where (h.turno is not null or (p.conductor_id is not null and (historial.turno is null or p.recibido_en>historial.vence_en)))
 and v.estado in ('disponible','en_servicio') and nullif(btrim(v.numero_unidad),'') is not null and c.categoria_movitour is distinct from 'socio'
 and exists(select 1 from public.accesos_conductores a where a.conductor_id=c.id and a.activo)
 order by p.recibido_en desc nulls last limit 150;
end $$;
revoke all on function public.viper_gps_turno_pulso(uuid,boolean), public.viper_gps_turno_finalizar(uuid), public.viper_unidades_gps_v3() from public, anon;
grant execute on function public.viper_gps_turno_pulso(uuid,boolean), public.viper_gps_turno_finalizar(uuid), public.viper_unidades_gps_v3() to authenticated;
commit;
