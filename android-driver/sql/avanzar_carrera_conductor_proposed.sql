-- Driver-only progress. Uses existing operation states and leaves all dispatch, accounting and WhatsApp triggers enabled.
create or replace function public.mv_avanzar_carrera_conductor(p_operacion_id uuid, p_accion text)
returns text language plpgsql security definer set search_path = ''
as $$
declare
  etapa_actual text;
  siguiente text;
  requerido text;
  conductor_avisado timestamptz;
  cliente_avisado timestamptz;
begin
  case p_accion
    when 'abordar' then requerido := 'aceptada'; siguiente := 'en_curso';
    when 'terminar' then requerido := 'en_curso'; siguiente := 'finalizada';
    else return 'accion_invalida';
  end case;
  select o.estado,o.aviso_conductor_confirmado_at,o.aviso_cliente_confirmado_at
    into etapa_actual,conductor_avisado,cliente_avisado
    from public.operaciones o
   where o.id=p_operacion_id
     and movitour_privado.es_conductor_activo_asignado(o.conductor_id)
   for update;
  if not found then return 'no_disponible'; end if;
  if etapa_actual=siguiente then return siguiente; end if;
  if etapa_actual is distinct from requerido then return 'estado_cambio'; end if;
  if siguiente='finalizada' and (conductor_avisado is null or cliente_avisado is null) then
    return 'avisos_pendientes';
  end if;
  update public.operaciones o set estado=siguiente
   where o.id=p_operacion_id and o.estado=requerido
     and movitour_privado.es_conductor_activo_asignado(o.conductor_id)
   returning o.estado into etapa_actual;
  if not found then return 'estado_cambio'; end if;
  return etapa_actual;
end;
$$;
revoke all on function public.mv_avanzar_carrera_conductor(uuid,text) from public,anon,authenticated;
grant execute on function public.mv_avanzar_carrera_conductor(uuid,text) to authenticated;
