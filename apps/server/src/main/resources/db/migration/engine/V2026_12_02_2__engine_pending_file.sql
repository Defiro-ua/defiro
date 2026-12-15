-- UC15: a file the requester attached to a request they have not submitted yet, in one of the
-- files fields of its form. engine.file only has the files of a submitted version, so a file waits
-- here until the request is submitted, then moves there with the version it was submitted with,
-- keeping its id. One removed before that is deleted, bytes included. Its bytes are in the File
-- store, under its id, as the bytes of every file are.
create table engine.pending_file (
    id          uuid         primary key,
    procedure   uuid         not null references engine.procedure (id),
    field       text         not null check (field <> ''),
    filename    varchar(255) not null check (filename <> ''),
    storage_key varchar(255) not null unique,
    sha256      char(64)     not null,
    size        bigint       not null check (size > 0),
    attached_at timestamptz  not null
);

create index pending_file_by_procedure on engine.pending_file (procedure);
