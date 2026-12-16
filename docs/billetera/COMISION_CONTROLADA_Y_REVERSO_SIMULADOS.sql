-- Exclusivamente Supabase Movitour Pruebas.
-- Regla provisional de cálculo: 10% de valor_conductor, sin IVA adicional.
-- NO se usa para cargos reales hasta validar base con Gerencia.
-- Sin acceso anon/authenticated; invocación interna por rol privilegiado.
create or replace function billetera.simular_comision_calculada(p_operacion uuid)
returns jsonb language plpgsql volatile security invoker set search_path=''
as $$
declare
  v_op record;v_cargo bigint;v_base bigint;v_cuenta uuid;v_clave text;v_existente billetera.movimientos%rowtype;v_saldo bigint;
begin
 if p_operacion is null then raise exception 'Carrera requerida'; end if;
 select id,conductor_id,estado,es_prueba,valor_conductor
   into v_op from public.operaciones where id=p_operacion for update;
 if not found or v_op.es_prueba is distinct from true
   or v_op.conductor_id is null
   or lower(v_op.estado) not in ('finalizada','finalizado','terminada','terminado','completada','completado')
 then raise exception 'Solo carreras ficticias finalizadas con conductor'; end if;
 if v_op.valor_conductor is null or v_op.valor_conductor<0 or v_op.valor_conductor>1000000
   or round(v_op.valor_conductor,2)<>v_op.valor_conductor
 then raise exception 'Base de tarifa de conductor inválida'; end if;
 v_base:=round(v_op.valor_conductor*100)::bigint;
 v_cargo:=round(v_base*10.0/100)::bigint;
 v_clave:='sim-comision:'||p_operacion::text;
 insert into billetera.cuentas(conductor_id) values(v_op.conductor_id)
 on conflict(conductor_id) do nothing;
 select id into v_cuenta from billetera.cuentas where conductor_id=v_op.conductor_id for update;
 select * into v_existente from billetera.movimientos where clave_idempotencia=v_clave;
 if found then
   if v_existente.cuenta_id<>v_cuenta
    or v_existente.tipo<>'comision_carrera'
    or v_existente.delta_centavos<>-v_cargo
   then raise exception 'Comisión previa incompatible con la carrera'; end if;
 elsif v_cargo>0 then
   update billetera.cuentas
      set saldo_pagado_centavos=saldo_pagado_centavos-v_cargo
    where id=v_cuenta and saldo_pagado_centavos>=v_cargo;
   if not found then raise exception 'Saldo insuficiente para simulación'; end if;
   insert into billetera.movimientos
    (cuenta_id,tipo,bolsillo,delta_centavos,referencia,clave_idempotencia,descripcion)
   values(v_cuenta,'comision_carrera','pagado',-v_cargo,p_operacion::text,v_clave,
          'SIMULACIÓN provisional: 10% de valor_conductor; no IVA añadido');
 end if;
 select saldo_pagado_centavos into v_saldo from billetera.cuentas where id=v_cuenta;
 return jsonb_build_object('operacion_id',p_operacion,'base_centavos',v_base,
   'comision_centavos',v_cargo,'saldo_pagado_centavos',v_saldo,
   'base_provisional','valor_conductor','modo','pruebas');
end $$;
revoke all on function billetera.simular_comision_calculada(uuid) from public,anon,authenticated;

create or replace function billetera.simular_reverso_comision(
  p_operacion uuid,p_motivo text
) returns jsonb language plpgsql volatile security invoker set search_path=''
as $$
declare
  v_mov billetera.movimientos%rowtype;v_cuenta uuid;v_saldo bigint;v_rev billetera.movimientos%rowtype;v_clave text;
begin
 if p_operacion is null or p_motivo is null or length(btrim(p_motivo))<10
   or length(p_motivo)>240 then raise exception 'Motivo de reverso requerido (10 a 240 caracteres)'; end if;
 -- Bloquear la operación previene simultaneidad con la comisión calculada.
 perform 1 from public.operaciones where id=p_operacion and es_prueba=true for update;
 if not found then raise exception 'Solo carreras de prueba';end if;
 v_clave:='sim-reverso:'||p_operacion::text;
 select * into v_mov from billetera.movimientos
  where clave_idempotencia='sim-comision:'||p_operacion::text;
 if not found or v_mov.tipo<>'comision_carrera' or v_mov.delta_centavos>=0
 then raise exception 'La comisión simulada no existe';end if;
 v_cuenta:=v_mov.cuenta_id;
 perform 1 from billetera.cuentas where id=v_cuenta for update;
 select * into v_rev from billetera.movimientos where clave_idempotencia=v_clave;
 if found then
   if v_rev.cuenta_id<>v_cuenta or v_rev.delta_centavos<>-v_mov.delta_centavos
      or v_rev.tipo<>'reverso_comision' then raise exception 'Reverso incompatible'; end if;
 else
   update billetera.cuentas set saldo_pagado_centavos=saldo_pagado_centavos-v_mov.delta_centavos
    where id=v_cuenta;
   insert into billetera.movimientos
    (cuenta_id,tipo,bolsillo,delta_centavos,referencia,clave_idempotencia,descripcion)
   values(v_cuenta,'reverso_comision','pagado',-v_mov.delta_centavos,
     p_operacion::text,v_clave,'Reverso SIMULADO: '||btrim(p_motivo));
   insert into billetera.auditoria(accion,objeto_id,datos)
   values('reverso_comision_simulada',p_operacion,
       jsonb_build_object('motivo',btrim(p_motivo),'centavos',-v_mov.delta_centavos));
 end if;
 select saldo_pagado_centavos into v_saldo from billetera.cuentas where id=v_cuenta;
 return jsonb_build_object('operacion_id',p_operacion,'reintegrado_centavos',-v_mov.delta_centavos,
      'saldo_pagado_centavos',v_saldo,'modo','pruebas');
end $$;
revoke all on function billetera.simular_reverso_comision(uuid,text) from public,anon,authenticated;