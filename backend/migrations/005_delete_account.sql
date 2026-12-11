-- Lets a person delete their own account from the app. Safe to run twice.
-- Groups they were in carry on for everyone else: they become a name-only placeholder, an admin is kept,
-- and a group nobody is left in is removed. Bills they added stay, so the group's sums still add up.
create or replace function public.delete_my_account()
returns void language plpgsql security definer set search_path = public as $$
declare uid uuid := auth.uid(); g uuid;
begin
  if uid is null then raise exception 'sign in first'; end if;
  for g in select distinct group_id from split_members where user_id = uid loop
    perform leave_split_group(g);
  end loop;
  -- A group created by this person that lives on must not be deleted with them: hand it to someone still in it.
  update split_groups sg set created_by = (
    select m.user_id from split_members m
    where m.group_id = sg.id and m.user_id is not null
    order by m.is_admin desc, m.created_at limit 1
  ) where sg.created_by = uid;
  delete from split_groups where created_by = uid;
  -- Everything else they own (profile, live status, question counts, join tries) goes with the account.
  delete from auth.users where id = uid;
end $$;

revoke all on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated;
