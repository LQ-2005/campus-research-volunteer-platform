-- 保留现有列名 application_mode；收紧约束时不静默改写历史业务数据。
-- 不符合新约束的历史数据会使本次事务回滚，须核对后再重试迁移。
ALTER TABLE opportunity
    ALTER COLUMN title TYPE varchar(120),
    ALTER COLUMN status SET DEFAULT 'DRAFT',
    ALTER COLUMN capacity DROP NOT NULL,
    ALTER COLUMN application_mode DROP NOT NULL,
    ALTER COLUMN application_mode DROP DEFAULT,
    ADD CONSTRAINT opportunity_kind_valid
        CHECK (kind IN ('RESEARCH', 'VOLUNTEER', 'SURVEY')),
    ADD CONSTRAINT opportunity_capacity_by_kind CHECK (
        (kind = 'SURVEY' AND capacity IS NULL AND application_mode IS NULL AND occupied = 0)
        OR
        (kind IN ('RESEARCH', 'VOLUNTEER')
            AND capacity IS NOT NULL AND capacity > 0
            AND application_mode IS NOT NULL AND application_mode IN ('DIRECT', 'REVIEW')
            AND occupied >= 0 AND occupied <= capacity)
    );

ALTER TABLE schedule
    ALTER COLUMN location DROP NOT NULL,
    ADD CONSTRAINT schedule_opportunity_time_unique
        UNIQUE (opportunity_id, starts_at, ends_at);
