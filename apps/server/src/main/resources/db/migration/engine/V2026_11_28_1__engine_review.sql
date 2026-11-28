-- What the review stories (UC17, UC18, UC19, Pedro) add to UC13's tables (V2026_11_23_1, Dinis),
-- which stay as they are. Their owners review these additions: UC13 and UC15 (Dinis) for files and
-- notes, UC27 (Daniel) for taking a task, UC25 (Bernardo) for the history's new actions.

-- Taking a task (UC17): «Rever» gives it to one of its candidates, so the others see who is
-- reviewing it and cannot decide it meanwhile; «Libertar a tarefa» gives it back. Empty while
-- nobody has it.
alter table engine.task add column taken_by uuid;

-- The history also records a task being taken and given back.
alter table engine.audit_entry drop constraint audit_entry_action_check;
alter table engine.audit_entry add constraint audit_entry_action_check
    check (action in ('submitted', 'approved', 'returned', 'rejected', 'resubmitted', 'closed', 'failed',
                      'undone', 'taken', 'released'));

-- The files attached to a procedure, with the version of its data they came with: version 2 for a
-- file added when the request was corrected (UC17 «Novo na versão 2»). The bytes are not here: the
-- architecture keeps them in the File store, found by storage_key, and sha256 tells if they changed.
create table engine.file (
    id          uuid         primary key,
    procedure   uuid         not null,
    version     integer      not null,
    filename    varchar(255) not null,
    storage_key varchar(255) not null unique,
    sha256      char(64)     not null,
    foreign key (procedure, version) references engine.request_data (procedure, version)
);

create index file_by_procedure on engine.file (procedure);

-- TEMPORARY, for UC15 (Dinis): the File store is not built yet, so the review stories keep the
-- bytes here, behind the FileStore interface. When the File store exists, its FileStore replaces
-- TemporaryFileStore and a later migration drops this table.
create table engine.file_content (
    storage_key varchar(255) primary key,
    content     bytea        not null
);

-- A reviewer's note on one field of a request (UC19), on the task they are reviewing it in, about
-- the version of the data they saw. The field is an answer's id in the specification, or «file:»
-- and a file's id. It is the reviewer's draft until they decide, and goes with their decision once
-- sent. The author's name and job title are kept as they were then, for the history.
create table engine.field_note (
    procedure        uuid         not null,
    version          integer      not null,
    task             uuid         not null references engine.task (id),
    field            text         not null,
    text             text         not null check (char_length(text) between 1 and 1000),
    author           uuid         not null,
    author_name      varchar(150) not null,
    author_job_title varchar(150),
    sent             boolean      not null default false,
    updated_at       timestamptz  not null default now(),
    primary key (task, field),
    foreign key (procedure, version) references engine.request_data (procedure, version)
);
