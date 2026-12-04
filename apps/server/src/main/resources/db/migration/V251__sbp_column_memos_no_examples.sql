set lock_timeout = '2s';
set statement_timeout = '60s';

-- Module sbp: the memory of columns outlives the load it came from, so it keeps what a person set in the columns
-- and none of the values of the file. The examples kept before (three values of every column) are taken out.
update sbp_column_memos memo
set columns = (
  select coalesce(jsonb_agg(col.value || jsonb_build_object('examples', jsonb_build_array()) order by col.ordinality), '[]'::jsonb)
  from jsonb_array_elements(memo.columns) with ordinality as col(value, ordinality)
)
where exists (
  select 1 from jsonb_array_elements(memo.columns) as col(value)
  where jsonb_array_length(coalesce(col.value -> 'examples', '[]'::jsonb)) > 0
);
