-- Consulta segura de saldos propios: no habilita recargas ni operaciones de escritura.
-- Requiere Supabase Auth y el vínculo activo accesos_conductores.
create or replace function public.consultar_mi_billetera()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := auth.uid();
  v_conductor uuid;
  v_vinculos integer;
  v_cuenta uuid;
  v_pagado bigint := 0;
  v_promocional bigint := 0;
  v_movimientos jsonb := '[]'::jsonb;
begin
  if v_uid is null then
    raise exception 'Sesión requerida' using errcode='42501';
  end if;
  select count(*), (array_agg(conductor_id))[1]
  into v_vinculos,v_conductor
  from public.accesos_conductores
  where usuario_id=v_uid and activo is true;
  if v_vinculos <> 1 then
    raise exception 'Conductor no vinculado de forma única' using errcode='42501';
  end if;
  select id,saldo_pagado_centavos,saldo_promocional_centavos
  into v_cuenta,v_pagado,v_promocional
  from billetera.cuentas
  where conductor_id=v_conductor;
  if v_cuenta is not null then
    select coalesce(jsonb_agg(jsonb_build_object(
      'tipo',m.tipo,'bolsillo',m.bolsillo,'delta_centavos',m.delta_centavos,
      'referencia',m.referencia,'creado_en',m.creado_en
    ) order by m.creado_en desc,m.id desc),'[]'::jsonb)
    into v_movimientos
    from (select id,tipo,bolsillo,delta_centavos,referencia,creado_en
          from billetera.movimientos where cuenta_id=v_cuenta
          order by creado_en desc,id desc limit 30) m;
  end if;
  return jsonb_build_object(
    'moneda','USD','conductor_id',v_conductor,
    'saldo_pagado_centavos',coalesce(v_pagado,0),
    'saldo_promocional_centavos',coalesce(v_promocional,0),
    'movimientos',v_movimientos,
    'modo','pruebas'
  );
end $$;
revoke all on function public.consultar_mi_billetera() from public,anon,authenticated;
grant execute on function public.consultar_mi_billetera() to authenticated;
