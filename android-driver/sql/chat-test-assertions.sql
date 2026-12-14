\set ON_ERROR_STOP on
set role authenticated;
set request.jwt.claim.sub='11111111-1111-1111-1111-111111111111';
do $$
declare
 d text:='d:dddddddd-0000-0000-0000-000000000001:cccccccc-0000-0000-0000-000000000001';
 c text:='c:dddddddd-0000-0000-0000-000000000001:aaaaaaaa-0000-0000-0000-000000000001:bbbbbbbb-0000-0000-0000-000000000001';
 s text:='s:dddddddd-0000-0000-0000-000000000001:aaaaaaaa-0000-0000-0000-000000000001:bbbbbbbb-0000-0000-0000-000000000001:cccccccc-0000-0000-0000-000000000001';
begin
 if jsonb_array_length(public.mv_chat('central'))<>3 then raise exception 'Central no ve los tres canales'; end if;
 perform public.mv_chat('central',d,'Mensaje ficticio Central→Conductor','99999999-0000-0000-0000-000000000001');
 perform public.mv_chat('central',d,'Mensaje ficticio Central→Conductor','99999999-0000-0000-0000-000000000001');
 if jsonb_array_length(public.mv_chat('central',d))<>1 then raise exception 'Reintento duplicó el mensaje'; end if;
 perform public.mv_chat('central',c,'Mensaje ficticio Central→Cliente','99999999-0000-0000-0000-000000000002');
 perform set_config('request.jwt.claim.sub','22222222-2222-2222-2222-222222222222',true);
 if jsonb_array_length(public.mv_chat('conductor'))<>2 or jsonb_array_length(public.mv_chat('conductor',d))<>1 then raise exception 'Conductor no ve el canal propio'; end if;
 begin perform public.mv_chat('conductor',c); raise exception 'Fuga del canal cliente'; exception when insufficient_privilege then null; end;
 perform public.mv_chat('conductor',s,'Mensaje ficticio Conductor→Cliente','99999999-0000-0000-0000-000000000003');
 perform set_config('request.jwt.claim.sub','33333333-3333-3333-3333-333333333333',true);
 if jsonb_array_length(public.mv_chat('pasajero'))<>2 or jsonb_array_length(public.mv_chat('pasajero',s))<>1 or jsonb_array_length(public.mv_chat('pasajero',c))<>1 then raise exception 'Cliente no ve su carrera'; end if;
 begin perform public.mv_chat('pasajero',d); raise exception 'Fuga del canal conductor'; exception when insufficient_privilege then null; end;
 perform public.mv_chat('pasajero',s,'Respuesta ficticia del cliente','99999999-0000-0000-0000-000000000004');
 perform set_config('request.jwt.claim.sub','44444444-4444-4444-4444-444444444444',true);
 begin perform public.mv_chat('conductor',s); raise exception 'Fuga a otro conductor'; exception when insufficient_privilege then null; end;
 perform set_config('request.jwt.claim.sub','55555555-5555-5555-5555-555555555555',true);
 if jsonb_array_length(public.mv_chat('central'))<>0 then raise exception 'Fuga a operador sin permiso de despacho'; end if;
 begin perform public.mv_chat('central',s); raise exception 'Fuga a operador sin permiso de despacho'; exception when insufficient_privilege then null; end;
end $$;
reset role;
update public.operaciones set estado='finalizada';
set role authenticated;
set request.jwt.claim.sub='22222222-2222-2222-2222-222222222222';
do $$
declare d text:='d:dddddddd-0000-0000-0000-000000000001:cccccccc-0000-0000-0000-000000000001';
begin
 if jsonb_array_length(public.mv_chat('conductor',d))<>1 then raise exception 'Cierre eliminó el historial reciente'; end if;
 begin perform public.mv_chat('conductor',d,'Intento después de cierre','99999999-0000-0000-0000-000000000009');
 raise exception 'Cierre permitió enviar';
 exception when raise_exception then if SQLERRM not like '%solo lectura%' then raise; end if; end;
end $$;
reset role;
update public.operaciones set conductor_id='cccccccc-0000-0000-0000-000000000002',estado='aceptada';
set role authenticated;
set request.jwt.claim.sub='44444444-4444-4444-4444-444444444444';
do $$ begin
 if jsonb_array_length(public.mv_chat('conductor','d:dddddddd-0000-0000-0000-000000000001:cccccccc-0000-0000-0000-000000000002'))<>0 then raise exception 'Se heredaron mensajes al reasignar'; end if;
 begin perform public.mv_chat('conductor','d:dddddddd-0000-0000-0000-000000000001:cccccccc-0000-0000-0000-000000000001'); raise exception 'Se puede leer el canal de asignación anterior'; exception when insufficient_privilege then null; end;
end $$;
reset role;
select 'OK chat: permisos, privacidad por canal, exclusión, reintento, cierre y reasignación' as resultado;
