-- A review step's own questions (UC17, #102), which a step may have since UC04 (#92), answered by
-- its reviewer. The answers are kept as the request's are (engine.request_data): by the question's
-- id in the step's fields, with typed values.
--
-- While the reviewer works they are her draft, for this request and this step: hers, not the task's,
-- so whoever takes the task after her does not see it, and it stays when she returns or rejects the
-- request and it comes back. Approving checks them and keeps them with the approval's task; undoing
-- the approval makes them her draft again. The author's name and job title are kept as they were
-- then, as for notes.
create table engine.step_answers (
    procedure        uuid         not null references engine.procedure (id),
    step             text         not null,
    author           uuid         not null,
    author_name      varchar(150) not null,
    author_job_title varchar(150),
    answers          jsonb        not null check (jsonb_typeof(answers) = 'object'),
    -- the approval they went with; empty while they are the author's draft
    task             uuid         references engine.task (id),
    updated_at       timestamptz  not null default now()
);

-- One draft for each reviewer of a step of a request, and one set of answers for each approval
create unique index step_answers_draft on engine.step_answers (procedure, step, author) where task is null;
create unique index step_answers_of_approval on engine.step_answers (task) where task is not null;

-- The files a reviewer attaches in a «Ficheiros» question of her step, as the answers above: her
-- draft while she works, then the approval's, and her draft again if the approval is undone. They
-- are not the request's files (engine.file, engine.pending_file), which the requester attaches. Their
-- bytes are in the File store, under their id, as the bytes of every file are.
create table engine.step_file (
    id          uuid         primary key,
    procedure   uuid         not null references engine.procedure (id),
    step        text         not null,
    author      uuid         not null,
    field       text         not null check (field <> ''),
    filename    varchar(255) not null check (filename <> ''),
    storage_key varchar(255) not null unique,
    sha256      char(64)     not null,
    attached_at timestamptz  not null,
    task        uuid         references engine.task (id)
);

create index step_file_by_procedure on engine.step_file (procedure);
