-- Close the dedicated cashbook entry path and retain its immutable accounting evidence.
update gl_transactions set active=false,version=version+1
 where active and source_event in ('CLOUD_IN','CLOUD_OUT','CLOUD_OPENING_REVERSAL');
update gl_activities a set active=false,version=version+1
 where a.active and a.code='CLOUD' and not exists (
  select 1 from gl_transactions t where t.activity_id=a.id and t.active
 );
