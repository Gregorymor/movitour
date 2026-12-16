-- Funciones internas de simulación: SOLO Movitour Pruebas.
-- No conceder EXECUTE a anon/authenticated. No pagos reales.
create or replace function billetera.simular_recarga(p_conductor uuid,p_centavos bigint,p_clave text)
returns bigint language plpgsql security invoker set search_path = '' as $$
declare v_id uuid; v_saldo bigint;
begin
 if p_conductor is null or p_centavos is null or p_centavos<=0 or p_clave is null or length(trim(p_clave))<8 then raise exception 'Datos inválidos'; end if;
 insert into billetera.cuentas(conductor_id) values(p_conductor) on conflict(conductor_id) do nothing;
 select id into v_id from billetera.cuentas where conductor_id=p_conductor for update;
 if exists(select 1 from billetera.movimientos where clave_idempotencia=p_clave) then
   if not exists(select 1 from billetera.movimientos where clave_idempotencia=p_clave and cuenta_id=v_id and tipo='recarga_confirmada' and delta_centavos=p_centavos) then raise exception 'Clave de idempotencia reutilizada'; end if;
 else
   insert into billetera.movimientos(cuenta_id,tipo,bolsillo,delta_centavos,referencia,clave_idempotencia,descripcion)
   values(v_id,'recarga_confirmada','pagado',p_centavos,p_clave,p_clave,'Recarga SIMULADA sin fondos reales');
   update billetera.cuentas set saldo_pagado_centavos=saldo_pagado_centavos+p_centavos where id=v_id;
 end if;
 select saldo_pagado_centavos into v_saldo from billetera.cuentas where id=v_id;
 return v_saldo;
end $$;
create or replace function billetera.simular_comision(p_operacion uuid,p_base_centavos bigint,p_porcentaje numeric default 10)
returns bigint language plpgsql security invoker set search_path = '' as $$
declare v_op record; v_id uuid; v_cargo bigint; v_clave text; v_saldo bigint;
begin
 if p_operacion is null or p_base_centavos is null or p_base_centavos<0 or p_porcentaje is null or p_porcentaje<0 or p_porcentaje>100 then raise exception 'Datos inválidos'; end if;
 select id,conductor_id,estado,es_prueba into v_op from public.operaciones where id=p_operacion;
 if not found or v_op.conductor_id is null or v_op.es_prueba is distinct from true or lower(v_op.estado) not in ('finalizada','finalizado','terminada','terminado','completada','completado') then
   raise exception 'Solo carreras ficticias finalizadas con conductor';
 end if;
 -- Importes de simulación: la base se proporciona explícitamente y NO se factura.
 v_cargo:=round(p_base_centavos*p_porcentaje/100)::bigint;
 v_clave:='sim-comision:'||p_operacion::text;
 insert into billetera.cuentas(conductor_id) values(v_op.conductor_id) on conflict(conductor_id) do nothing;
 select id into v_id from billetera.cuentas where conductor_id=v_op.conductor_id for update;
 if exists(select 1 from billetera.movimientos where clave_idempotencia=v_clave) then
   if not exists(select 1 from billetera.movimientos where clave_idempotencia=v_clave and cuenta_id=v_id and tipo='comision_carrera' and delta_centavos=-v_cargo) then raise exception 'Comisión previamente registrada con otro importe'; end if;
 elsif v_cargo>0 then
   update billetera.cuentas set saldo_pagado_centavos=saldo_pagado_centavos-v_cargo where id=v_id and saldo_pagado_centavos>=v_cargo;
   if not found then raise exception 'Saldo insuficiente'; end if;
   insert into billetera.movimientos(cuenta_id,tipo,bolsillo,delta_centavos,referencia,clave_idempotencia,descripcion)
   values(v_id,'comision_carrera','pagado',-v_cargo,p_operacion::text,v_clave,'Comisión SIMULADA sin cargo real');
 end if;
 select saldo_pagado_centavos into v_saldo from billetera.cuentas where id=v_id;
 return v_saldo;
end $$;
revoke all on function billetera.simular_recarga(uuid,bigint,text) from public,anon,authenticated;
revoke all on function billetera.simular_comision(uuid,bigint,numeric) from public,anon,authenticated;
