-- Prueba integral aislada de billetera (Movitour Pruebas)
-- Ejecutar con rol de mantenimiento, nunca en producción.
-- La subtransacción EXCEPTION revierte TODOS los inserts/updates de la prueba.
DO $test$
DECLARE
  v_plantilla record;
  v_operacion uuid;
  v_saldo bigint;
  v_movimientos integer;
BEGIN
  SELECT empresa_id, empleado_id, conductor_id, vehiculo_id
    INTO v_plantilla
    FROM public.operaciones
    WHERE conductor_id IS NOT NULL
      AND empleado_id IS NOT NULL
      AND vehiculo_id IS NOT NULL
    LIMIT 1;
  IF v_plantilla.empresa_id IS NULL THEN
    RAISE EXCEPTION 'No hay relaciones existentes para prueba';
  END IF;
  BEGIN
    INSERT INTO public.operaciones
      (empresa_id, empleado_id, conductor_id, vehiculo_id,
       origen, destino, fecha_servicio, estado, es_prueba,
       valor_conductor, valor_cliente)
    VALUES
      (v_plantilla.empresa_id, v_plantilla.empleado_id,
       v_plantilla.conductor_id, v_plantilla.vehiculo_id,
       'TEST billetera origen', 'TEST billetera destino', now(),
       'solicitada', true, 10, 10)
    RETURNING id INTO v_operacion;

    -- Respetar controles preexistentes de confirmación de avisos.
    UPDATE public.operaciones
       SET aviso_conductor_confirmado_at = now(),
           aviso_cliente_confirmado_at = now()
     WHERE id = v_operacion;
    UPDATE public.operaciones
       SET estado = 'finalizada'
     WHERE id = v_operacion;

    PERFORM billetera.simular_recarga(
      v_plantilla.conductor_id, 2000, 'ensayo-billetera-fin-001'
    );

    v_saldo := billetera.simular_comision(v_operacion, 1000, 10);
    IF v_saldo <> 1900 THEN
      RAISE EXCEPTION 'Saldo incorrecto: %', v_saldo;
    END IF;

    v_saldo := billetera.simular_comision(v_operacion, 1000, 10);
    IF v_saldo <> 1900 THEN
      RAISE EXCEPTION 'Comisión duplicada: %', v_saldo;
    END IF;

    SELECT count(*) INTO v_movimientos
      FROM billetera.movimientos
     WHERE tipo = 'comision_carrera'
       AND referencia = v_operacion::text;
    IF v_movimientos <> 1 THEN
      RAISE EXCEPTION 'Se esperaban 1 comisión; encontradas %', v_movimientos;
    END IF;

    -- Provoca rollback de los cambios del bloque anidado.
    RAISE EXCEPTION 'ROLLBACK_TEST_OK';
  EXCEPTION WHEN OTHERS THEN
    IF SQLERRM <> 'ROLLBACK_TEST_OK' THEN
      RAISE;
    END IF;
  END;
END $test$;

-- Deben mantenerse las cantidades anteriores a la prueba.
SELECT
  (SELECT count(*) FROM billetera.cuentas) AS cuentas,
  (SELECT count(*) FROM billetera.movimientos) AS movimientos;
