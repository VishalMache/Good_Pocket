-- Only the person who added a bill can change or delete it. A bill with no recorded author stays open to the group.
-- Safe to run twice.
create or replace function public.delete_split_expense(expense uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from split_expenses x where x.id = expense and is_split_member(x.group_id)
    and (x.created_by = auth.uid() or x.created_by is null);
  if not found then raise exception 'only the person who added this bill can delete it'; end if;
end $$;

create or replace function public.save_split_expense(g uuid, expense uuid, what_for text, amt bigint, payer uuid,
  cat text, split_mode text, parts jsonb)
returns uuid language plpgsql security definer set search_path = public as $$
declare e uuid := expense; p jsonb; total bigint := 0;
begin
  if not is_split_member(g) then raise exception 'not in this group'; end if;
  if char_length(trim(coalesce(what_for, ''))) not between 1 and 60 then raise exception 'say what it was for'; end if;
  if amt is null or amt <= 0 then raise exception 'enter an amount'; end if;
  if not exists (select 1 from split_members where id = payer and group_id = g) then raise exception 'the payer is not in this group'; end if;
  if jsonb_array_length(coalesce(parts, '[]'::jsonb)) = 0 then raise exception 'pick who it is split between'; end if;
  for p in select * from jsonb_array_elements(parts) loop
    if not exists (select 1 from split_members where id = (p->>'member')::uuid and group_id = g) then
      raise exception 'someone in the split is not in this group';
    end if;
    if (p->>'amount')::bigint <= 0 then raise exception 'each share must be more than zero'; end if;
    total := total + (p->>'amount')::bigint;
  end loop;
  if total <> amt then raise exception 'the shares must add up to the total'; end if;
  if e is null then
    insert into split_expenses(group_id, what, amount, paid_by, category, mode, created_by)
      values (g, trim(what_for), amt, payer, left(coalesce(cat, 'Other'), 20), coalesce(split_mode, 'EQUAL'), auth.uid()) returning id into e;
  else
    update split_expenses set what = trim(what_for), amount = amt, paid_by = payer, category = left(coalesce(cat, 'Other'), 20),
      mode = coalesce(split_mode, 'EQUAL') where id = e and group_id = g
      and (created_by = auth.uid() or created_by is null);
    if not found then raise exception 'only the person who added this bill can edit it'; end if;
    delete from split_shares where expense_id = e;
  end if;
  insert into split_shares(expense_id, member_id, amount)
    select e, (x->>'member')::uuid, (x->>'amount')::bigint from jsonb_array_elements(parts) x;
  return e;
end $$;

