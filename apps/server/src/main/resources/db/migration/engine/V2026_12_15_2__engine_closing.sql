-- What closing a procedure (UC22, Pedro) adds to the tables. Its document is generated outside any
-- transaction, so its bytes reach the File store before engine.generated_document says they exist.

-- A key reserved in the File store for a document being generated, until the closing records it in
-- engine.generated_document. A key still here an hour later belongs to a closing that failed after
-- storing the bytes: the sweep deletes them, and the row. Attachments (engine.file) are never here.
create table engine.pending_document (
    storage_key varchar(255) primary key,
    created_at  timestamptz  not null default now()
);

-- The history also records the final document being generated («Documento gerado»). Every action is
-- listed, UC25's «viewed» and «viewed-file» too (V2026_12_14_1), so this is right whichever runs first.
alter table engine.audit_entry drop constraint audit_entry_action_check;
alter table engine.audit_entry add constraint audit_entry_action_check
    check (action in ('submitted', 'approved', 'returned', 'rejected', 'resubmitted', 'closed', 'failed',
                      'undone', 'taken', 'released', 'generated', 'viewed', 'viewed-file'));
