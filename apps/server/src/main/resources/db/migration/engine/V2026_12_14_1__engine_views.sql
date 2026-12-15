-- UC25 (Bernardo): the first time a reviewer opens each version of a request, or each of its files,
-- is kept in the audit log, for whoever audits it. These entries are not part of the history.
-- The list keeps every action before it (V2026_11_23_1, V2026_11_28_1): a later migration that
-- redefines this constraint must keep these two as well.
alter table engine.audit_entry drop constraint audit_entry_action_check;
alter table engine.audit_entry add constraint audit_entry_action_check
    check (action in ('submitted', 'approved', 'returned', 'rejected', 'resubmitted', 'closed', 'failed',
                      'undone', 'taken', 'released', 'viewed', 'viewed-file'));
