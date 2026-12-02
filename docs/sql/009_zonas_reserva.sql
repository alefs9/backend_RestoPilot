BEGIN;

ALTER TABLE restopilot.mesas ADD COLUMN IF NOT EXISTS zona varchar(80);
ALTER TABLE restopilot.bloqueos_reserva ADD COLUMN IF NOT EXISTS zona varchar(80);
DO $$ BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'ck_bloqueos_reserva_ambito'
        AND conrelid = 'restopilot.bloqueos_reserva'::regclass) THEN
        ALTER TABLE restopilot.bloqueos_reserva ADD CONSTRAINT ck_bloqueos_reserva_ambito
            CHECK (mesa_id IS NULL OR zona IS NULL);
    END IF;
END $$;

COMMIT;
