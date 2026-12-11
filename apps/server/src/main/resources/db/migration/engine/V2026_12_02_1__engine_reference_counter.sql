-- The last number given to a request of each workflow in each year (UC13): AC-2026-0147 is the
-- 147th request of the workflow coded AC started in 2026. A number is taken when the request is
-- started and never given again, even if the request is never submitted, so the numbering can have
-- gaps. A new year has no row yet, so its first request is number 1 again.
create table engine.reference_counter (
    code        text    not null check (code <> ''),
    year        integer not null,
    last_number integer not null check (last_number > 0),
    primary key (code, year)
);
