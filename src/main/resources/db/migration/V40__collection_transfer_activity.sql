alter table risk_bulk_activity
    drop constraint risk_bulk_activity_operation_check,
    drop constraint risk_bulk_activity_versions_check,
    add constraint risk_bulk_activity_operation_check check (operation in
        ('ADD_TAGS','REMOVE_TAGS','ADD_MEMBERS','REMOVE_MEMBERS','MERGE_MEMBERS','SYNC_MEMBERS')),
    add constraint risk_bulk_activity_versions_check check (jsonb_typeof(versions) = 'array'
        and jsonb_array_length(versions) between 1 and
            case when operation in ('MERGE_MEMBERS','SYNC_MEMBERS') then 1000 else 50 end);
