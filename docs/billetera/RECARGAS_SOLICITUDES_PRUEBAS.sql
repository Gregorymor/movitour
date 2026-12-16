-- Billetera Movitour: solicitudes SIN dinero real en entorno Movitour Pruebas.
-- No se habilita acreditación automática de saldo ni pasarelas de pago.
alter table billetera.solicitudes_recarga add column if not exists clave_solicitud text;
create unique index if not exists solicitudes_recarga_clave_unica on billetera.solicitudes_recarga(clave_solicitud) where clave_solicitud is not null;

create or replace function public.solicitar_recarga_billetera(p_importe_centavos bigint,p_clave_solicitud text)
returns jsonb language plpgsql volatile security definer set search_path = ''
as $$
declare v_uid uuid := auth.uid(); v_conductor uuid; v_count int; v_cuenta uuid; v_solicitud billetera.solicitudes_recarga%rowtype;
begin
 if v_uid is null then raise exception 'Sesión requerida' using errcode='42501'; end if;
 if p_importe_centavos is null or p_importe_centavos<100 or p_importe_centavos>100000 then
   raise exception 'Importe fuera de rango (1 a 1000 USD)' using errcode='22023';
 end if;
 if p_clave_solicitud is null or p_clave_solicitud !~ '^[A-Za-z0-9_-]{12,80}$' then
   raise exception 'Identificador de solicitud inválido' using errcode='22023';
 end if;
 select count(*),(array_agg(conductor_id))[1] into v_count,v_conductor
 from public.accesos_conductores
 where usuario_id=v_uid and activo is true;
 if v_count<>1 then raise exception 'Conductor sin acceso activo único' using errcode='42501'; end if;
 if not exists(select 1 from public.conductores where id=v_conductor and activo is true)
 then raise exception 'Conductor inactivo' using errcode='42501'; end if;
 insert into billetera.cuentas(conductor_id) values(v_conductor) on conflict(conductor_id) do nothing;
 select id into v_cuenta from billetera.cuentas where conductor_id=v_conductor for update;
 select * into v_solicitud from billetera.solicitudes_recarga where clave_solicitud=p_clave_solicitud;
 if found then
   if v_solicitud.cuenta_id<>v_cuenta or v_solicitud.importe_centavos<>p_importe_centavos then
      raise exception 'Identificador de solicitud reutilizado' using errcode='23505';
   end if;
 else
   if (select count(*) from billetera.solicitudes_recarga where cuenta_id=v_cuenta and estado='pendiente')>=3 then
      raise exception 'Máximo de solicitudes pendientes alcanzado' using errcode='22023';
   end if;
   insert into billetera.solicitudes_recarga(cuenta_id,importe_centavos,clave_solicitud)
   values(v_cuenta,p_importe_centavos,p_clave_solicitud) returning * into v_solicitud;
   insert into billetera.auditoria(accion,actor_id,objeto_id,datos)
   values('solicitud_recarga_pruebas',v_uid,v_solicitud.id,jsonb_build_object('importe_centavos',p_importe_centavos));
 end if;
 return jsonb_build_object('id',v_solicitud.id,'estado',v_solicitud.estado,
 'importe_centavos',v_solicitud.importe_centavos,'modo','pruebas',
 'mensaje','Solicitud de demostración: no genera pago ni acredita saldo.');
end $$;
revoke all on function public.solicitar_recarga_billetera(bigint,text) from public,anon,authenticated;
grant execute on function public.solicitar_recarga_billetera(bigint,text) to authenticated;

create or replace function public.consultar_mi_billetera()
returns jsonb language plpgsql stable security definer set search_path = ''
as $$
declare v_uid uuid := auth.uid();v_conductor uuid;v_vinculos int;v_cuenta uuid;
v_pagado bigint:=0;v_promocional bigint:=0;v_movimientos jsonb:='[]'::jsonb;v_recargas jsonb:='[]'::jsonb;
begin
 if v_uid is null then raise exception 'Sesión requerida' using errcode='42501'; end if;
 select count(*),(array_agg(conductor_id))[1] into v_vinculos,v_conductor
 from public.accesos_conductores where usuario_id=v_uid and activo is true;
 if v_vinculos<>1 then raise exception 'Conductor no vinculado de forma única' using errcode='42501'; end if;
 if not exists(select 1 from public.conductores where id=v_conductor and activo is true)
 then raise exception 'Conductor inactivo' using errcode='42501'; end if;
 select id,saldo_pagado_centavos,saldo_promocional_centavos
 into v_cuenta,v_pagado,v_promocional
 from billetera.cuentas where conductor_id=v_conductor;
 if v_cuenta is not null then
   select coalesce(jsonb_agg(jsonb_build_object('tipo',m.tipo,'bolsillo',m.bolsillo,
        'delta_centavos',m.delta_centavos,'referencia',m.referencia,'creado_en',m.creado_en)
        order by m.creado_en desc,m.id desc),'[]'::jsonb) into v_movimientos
   from (select id,tipo,bolsillo,delta_centavos,referencia,creado_en
         from billetera.movimientos where cuenta_id=v_cuenta order by creado_en desc,id desc limit 30) m;
   select coalesce(jsonb_agg(jsonb_build_object('id',r.id,'importe_centavos',r.importe_centavos,
      'estado',r.estado,'solicitada_en',r.solicitada_en) order by r.solicitada_en desc,r.id desc),'[]'::jsonb)
   into v_recargas
   from (select id,importe_centavos,estado,solicitada_en from billetera.solicitudes_recarga
         where cuenta_id=v_cuenta order by solicitada_en desc,id desc limit 10) r;
 end if;
 return jsonb_build_object('moneda','USD','conductor_id',v_conductor,'saldo_pagado_centavos',
 coalesce(v_pagado,0),'saldo_promocional_centavos',coalesce(v_promocional,0),
 'movimientos',v_movimientos,'solicitudes_recarga',v_recargas,'modo','pruebas');
end $$;
revoke all on function public.consultar_mi_billetera() from public,anon,authenticated;
grant execute on function public.consultar_mi_billetera() to authenticated;