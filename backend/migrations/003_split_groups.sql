-- Split groups shared between phones. Join with an invite code; each person adds their own UPI ID.
-- Members with no user_id are people added by name who haven't joined yet. Safe to run twice.

create table if not exists public.split_groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(name) between 1 and 40),
  invite_code text not null unique,
  joining_open boolean not null default true,
  created_by uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);

create table if not exists public.split_members (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.split_groups(id) on delete cascade,
  user_id uuid references auth.users(id) on delete set null,
  name text not null check (char_length(name) between 1 and 40),
  upi text not null default '' check (char_length(upi) <= 60),
  phone text not null default '' check (phone = '' or phone ~ '^[0-9]{10,13}$'),
  is_admin boolean not null default false,
  created_at timestamptz not null default now(),
  unique (group_id, user_id)
);

create table if not exists public.split_expenses (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.split_groups(id) on delete cascade,
  what text not null check (char_length(what) between 1 and 60),
  amount bigint not null check (amount > 0 and amount <= 100000000000),
  paid_by uuid not null references public.split_members(id),
  category text not null default 'Other' check (char_length(category) <= 20),
  mode text not null default 'EQUAL' check (mode in ('EQUAL', 'EXACT')),
  spent_at timestamptz not null default now(),
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);

create table if not exists public.split_shares (
  expense_id uuid not null references public.split_expenses(id) on delete cascade,
  member_id uuid not null references public.split_members(id),
  amount bigint not null check (amount > 0),
  primary key (expense_id, member_id)
);

create table if not exists public.split_payments (
  id uuid primary key default gen_random_uuid(),
  group_id uuid not null references public.split_groups(id) on delete cascade,
  from_member uuid not null references public.split_members(id),
  to_member uuid not null references public.split_members(id),
  amount bigint not null check (amount > 0 and amount <= 100000000000),
  via_upi boolean not null default false,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now()
);

-- Join attempts, so invite codes can't be guessed.
create table if not exists public.split_join_tries (
  user_id uuid not null references auth.users(id) on delete cascade,
  at timestamptz not null default now()
);
create index if not exists split_join_tries_user on public.split_join_tries(user_id, at);
create index if not exists split_members_group on public.split_members(group_id);
create index if not exists split_members_user on public.split_members(user_id);
create index if not exists split_expenses_group on public.split_expenses(group_id);
create index if not exists split_payments_group on public.split_payments(group_id);

alter table public.split_groups enable row level security;
alter table public.split_members enable row level security;
alter table public.split_expenses enable row level security;
alter table public.split_shares enable row level security;
alter table public.split_payments enable row level security;
alter table public.split_join_tries enable row level security;

create or replace function public.is_split_member(g uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from split_members where group_id = g and user_id = auth.uid());
$$;

create or replace function public.is_split_admin(g uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from split_members where group_id = g and user_id = auth.uid() and is_admin);
$$;

create or replace function public.split_share_visible(e uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from split_expenses x where x.id = e and is_split_member(x.group_id));
$$;

drop policy if exists "members read" on public.split_groups;
create policy "members read" on public.split_groups for select to authenticated using (public.is_split_member(id));
drop policy if exists "members read" on public.split_members;
create policy "members read" on public.split_members for select to authenticated using (public.is_split_member(group_id));
drop policy if exists "members read" on public.split_expenses;
create policy "members read" on public.split_expenses for select to authenticated using (public.is_split_member(group_id));
drop policy if exists "members read" on public.split_shares;
create policy "members read" on public.split_shares for select to authenticated using (public.split_share_visible(expense_id));
drop policy if exists "members read" on public.split_payments;
create policy "members read" on public.split_payments for select to authenticated using (public.is_split_member(group_id));
-- No write policies: every change goes through the checked functions below.

create or replace function public.split_check_details(n text, upi text, phone text) returns void
language plpgsql as $$
begin
  if char_length(trim(coalesce(n, ''))) not between 1 and 40 then raise exception 'name must be 1 to 40 characters'; end if;
  if coalesce(upi, '') <> '' and trim(upi) !~ '^[A-Za-z0-9._-]{2,}@[A-Za-z][A-Za-z0-9.-]*$' then raise exception 'that is not a valid UPI ID'; end if;
  if coalesce(phone, '') <> '' and phone !~ '^[0-9]{10,13}$' then raise exception 'that is not a valid phone number'; end if;
end $$;

create or replace function public.split_new_code() returns text
language plpgsql as $$
declare chars text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; c text; i int;
begin
  loop
    c := '';
    for i in 1..8 loop c := c || substr(chars, 1 + floor(random() * 32)::int, 1); end loop;
    exit when not exists (select 1 from split_groups where invite_code = c);
  end loop;
  return c;
end $$;

create or replace function public.split_count_try() returns void
language plpgsql security definer set search_path = public as $$
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  if (select count(*) from split_join_tries where user_id = auth.uid() and at > now() - interval '1 hour') >= 20 then
    raise exception 'too many tries. Wait an hour and try again';
  end if;
  insert into split_join_tries(user_id) values (auth.uid());
  delete from split_join_tries where at < now() - interval '1 day';
end $$;

create or replace function public.create_split_group(group_name text, my_name text, my_upi text, my_phone text, others jsonb)
returns uuid language plpgsql security definer set search_path = public as $$
declare g uuid; o jsonb;
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  if char_length(trim(coalesce(group_name, ''))) not between 1 and 40 then raise exception 'group name must be 1 to 40 characters'; end if;
  perform split_check_details(my_name, my_upi, my_phone);
  if (select count(*) from split_groups where created_by = auth.uid()) >= 50 then raise exception 'you have made too many groups'; end if;
  if jsonb_array_length(coalesce(others, '[]'::jsonb)) > 49 then raise exception 'a group can have up to 50 people'; end if;
  insert into split_groups(name, invite_code, created_by) values (trim(group_name), split_new_code(), auth.uid()) returning id into g;
  insert into split_members(group_id, user_id, name, upi, phone, is_admin)
    values (g, auth.uid(), trim(my_name), trim(coalesce(my_upi, '')), coalesce(my_phone, ''), true);
  for o in select * from jsonb_array_elements(coalesce(others, '[]'::jsonb)) loop
    perform split_check_details(o->>'name', '', coalesce(o->>'phone', ''));
    insert into split_members(group_id, name, phone) values (g, trim(o->>'name'), coalesce(o->>'phone', ''));
  end loop;
  return g;
end $$;

-- Shows the group and who hasn't joined yet, so the person can say which one they are.
create or replace function public.preview_split_group(code text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare gr split_groups;
begin
  perform split_count_try();
  select * into gr from split_groups where invite_code = upper(regexp_replace(coalesce(code, ''), '[^A-Za-z0-9]', '', 'g'));
  if not found or not gr.joining_open then raise exception 'no open group with that code'; end if;
  return jsonb_build_object(
    'id', gr.id, 'name', gr.name,
    'member', is_split_member(gr.id),
    'people', (select count(*) from split_members where group_id = gr.id),
    'waiting', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'name', name) order by name)
                         from split_members where group_id = gr.id and user_id is null), '[]'::jsonb));
end $$;

create or replace function public.join_split_group(code text, my_name text, my_upi text, my_phone text, claim uuid)
returns uuid language plpgsql security definer set search_path = public as $$
declare gr split_groups;
begin
  perform split_count_try();
  perform split_check_details(my_name, my_upi, my_phone);
  select * into gr from split_groups where invite_code = upper(regexp_replace(coalesce(code, ''), '[^A-Za-z0-9]', '', 'g'));
  if not found or not gr.joining_open then raise exception 'no open group with that code'; end if;
  if is_split_member(gr.id) then return gr.id; end if;
  if claim is not null then
    update split_members set user_id = auth.uid(), name = trim(my_name), upi = trim(coalesce(my_upi, '')), phone = coalesce(my_phone, '')
      where id = claim and group_id = gr.id and user_id is null;
    if not found then raise exception 'that person has already joined. Join as someone new'; end if;
  else
    if (select count(*) from split_members where group_id = gr.id) >= 50 then raise exception 'this group is full'; end if;
    insert into split_members(group_id, user_id, name, upi, phone)
      values (gr.id, auth.uid(), trim(my_name), trim(coalesce(my_upi, '')), coalesce(my_phone, ''));
  end if;
  return gr.id;
end $$;

-- Your own details, or those of someone who hasn't joined yet.
create or replace function public.edit_split_member(member uuid, new_name text, new_upi text, new_phone text)
returns void language plpgsql security definer set search_path = public as $$
declare m split_members;
begin
  select * into m from split_members where id = member;
  if not found or not is_split_member(m.group_id) then raise exception 'not in this group'; end if;
  if m.user_id is not null and m.user_id <> auth.uid() then raise exception 'only they can change their own details'; end if;
  perform split_check_details(new_name, new_upi, new_phone);
  update split_members set name = trim(new_name), upi = trim(coalesce(new_upi, '')), phone = coalesce(new_phone, '') where id = member;
end $$;

create or replace function public.add_split_member(g uuid, member_name text, member_phone text)
returns uuid language plpgsql security definer set search_path = public as $$
declare id uuid;
begin
  if not is_split_member(g) then raise exception 'not in this group'; end if;
  perform split_check_details(member_name, '', member_phone);
  if (select count(*) from split_members where group_id = g) >= 50 then raise exception 'this group is full'; end if;
  insert into split_members(group_id, name, phone) values (g, trim(member_name), coalesce(member_phone, '')) returning split_members.id into id;
  return id;
end $$;

create or replace function public.remove_split_member(member uuid)
returns void language plpgsql security definer set search_path = public as $$
declare m split_members;
begin
  select * into m from split_members where id = member;
  if not found or not is_split_member(m.group_id) then raise exception 'not in this group'; end if;
  if m.user_id is not null then raise exception 'people who joined can leave the group themselves'; end if;
  if exists (select 1 from split_expenses where paid_by = member) or exists (select 1 from split_shares where member_id = member)
     or exists (select 1 from split_payments where from_member = member or to_member = member) then
    raise exception 'they are part of bills or payments, so they cannot be removed';
  end if;
  delete from split_members where id = member;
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
      mode = coalesce(split_mode, 'EQUAL') where id = e and group_id = g;
    if not found then raise exception 'that bill no longer exists'; end if;
    delete from split_shares where expense_id = e;
  end if;
  insert into split_shares(expense_id, member_id, amount)
    select e, (x->>'member')::uuid, (x->>'amount')::bigint from jsonb_array_elements(parts) x;
  return e;
end $$;

create or replace function public.delete_split_expense(expense uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from split_expenses x where x.id = expense and is_split_member(x.group_id);
end $$;

create or replace function public.record_split_payment(g uuid, from_m uuid, to_m uuid, amt bigint, upi boolean)
returns uuid language plpgsql security definer set search_path = public as $$
declare id uuid;
begin
  if not is_split_member(g) then raise exception 'not in this group'; end if;
  if from_m = to_m then raise exception 'payer and receiver are the same'; end if;
  if (select count(*) from split_members where group_id = g and split_members.id in (from_m, to_m)) <> 2 then
    raise exception 'both people must be in this group';
  end if;
  if amt is null or amt <= 0 then raise exception 'enter an amount'; end if;
  insert into split_payments(group_id, from_member, to_member, amount, via_upi, created_by)
    values (g, from_m, to_m, amt, coalesce(upi, false), auth.uid()) returning split_payments.id into id;
  return id;
end $$;

create or replace function public.delete_split_payment(payment uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  delete from split_payments p where p.id = payment and is_split_member(p.group_id)
    and (p.created_by = auth.uid() or is_split_admin(p.group_id));
end $$;

create or replace function public.rename_split_group(g uuid, new_name text)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_split_admin(g) then raise exception 'only the group admin can rename it'; end if;
  if char_length(trim(coalesce(new_name, ''))) not between 1 and 40 then raise exception 'group name must be 1 to 40 characters'; end if;
  update split_groups set name = trim(new_name) where id = g;
end $$;

create or replace function public.reset_split_code(g uuid)
returns text language plpgsql security definer set search_path = public as $$
declare c text := split_new_code();
begin
  if not is_split_admin(g) then raise exception 'only the group admin can change the code'; end if;
  update split_groups set invite_code = c where id = g;
  return c;
end $$;

create or replace function public.set_split_joining(g uuid, open boolean)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_split_admin(g) then raise exception 'only the group admin can change this'; end if;
  update split_groups set joining_open = open where id = g;
end $$;

-- Leaving keeps your name on past bills; you become someone who hasn't joined.
create or replace function public.leave_split_group(g uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_split_member(g) then return; end if;
  update split_members set user_id = null, is_admin = false where group_id = g and user_id = auth.uid();
  if not exists (select 1 from split_members where group_id = g and user_id is not null) then
    delete from split_groups where id = g;
  elsif not exists (select 1 from split_members where group_id = g and is_admin) then
    update split_members set is_admin = true
      where id = (select id from split_members where group_id = g and user_id is not null order by created_at limit 1);
  end if;
end $$;

create or replace function public.delete_split_group(g uuid)
returns void language plpgsql security definer set search_path = public as $$
begin
  if not is_split_admin(g) then raise exception 'only the group admin can delete it'; end if;
  delete from split_groups where id = g;
end $$;

revoke all on function public.is_split_member, public.is_split_admin, public.split_share_visible, public.split_check_details,
  public.split_new_code, public.split_count_try, public.create_split_group, public.preview_split_group, public.join_split_group,
  public.edit_split_member, public.add_split_member, public.remove_split_member, public.save_split_expense,
  public.delete_split_expense, public.record_split_payment, public.delete_split_payment, public.rename_split_group,
  public.reset_split_code, public.set_split_joining, public.leave_split_group, public.delete_split_group
  from public, anon;
grant execute on function public.is_split_member, public.is_split_admin, public.split_share_visible,
  public.create_split_group, public.preview_split_group, public.join_split_group,
  public.edit_split_member, public.add_split_member, public.remove_split_member, public.save_split_expense,
  public.delete_split_expense, public.record_split_payment, public.delete_split_payment, public.rename_split_group,
  public.reset_split_code, public.set_split_joining, public.leave_split_group, public.delete_split_group
  to authenticated;

-- Fix 1: a group's bills and payments go with it when it is deleted.
alter table public.split_shares drop constraint if exists split_shares_member_id_fkey,
  add constraint split_shares_member_id_fkey foreign key (member_id) references public.split_members(id) on delete cascade;
alter table public.split_expenses drop constraint if exists split_expenses_paid_by_fkey,
  add constraint split_expenses_paid_by_fkey foreign key (paid_by) references public.split_members(id) on delete cascade;
alter table public.split_payments drop constraint if exists split_payments_from_member_fkey,
  add constraint split_payments_from_member_fkey foreign key (from_member) references public.split_members(id) on delete cascade;
alter table public.split_payments drop constraint if exists split_payments_to_member_fkey,
  add constraint split_payments_to_member_fkey foreign key (to_member) references public.split_members(id) on delete cascade;

-- Fix 2: a wrong code answers without an error, so the attempt is still counted.
create or replace function public.preview_split_group(code text)
returns jsonb language plpgsql security definer set search_path = public as $$
declare gr split_groups;
begin
  perform split_count_try();
  select * into gr from split_groups where invite_code = upper(regexp_replace(coalesce(code, ''), '[^A-Za-z0-9]', '', 'g'));
  if not found or not gr.joining_open then return jsonb_build_object('error', 'No open group with that code.'); end if;
  return jsonb_build_object(
    'id', gr.id, 'name', gr.name,
    'member', is_split_member(gr.id),
    'people', (select count(*) from split_members where group_id = gr.id),
    'waiting', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'name', name) order by name)
                         from split_members where group_id = gr.id and user_id is null), '[]'::jsonb));
end $$;

create or replace function public.join_split_group(code text, my_name text, my_upi text, my_phone text, claim uuid)
returns uuid language plpgsql security definer set search_path = public as $$
declare gr split_groups;
begin
  perform split_count_try();
  perform split_check_details(my_name, my_upi, my_phone);
  select * into gr from split_groups where invite_code = upper(regexp_replace(coalesce(code, ''), '[^A-Za-z0-9]', '', 'g'));
  -- No group: null, so the counted attempt stays.
  if not found or not gr.joining_open then return null; end if;
  if is_split_member(gr.id) then return gr.id; end if;
  if claim is not null then
    update split_members set user_id = auth.uid(), name = trim(my_name), upi = trim(coalesce(my_upi, '')), phone = coalesce(my_phone, '')
      where id = claim and group_id = gr.id and user_id is null;
    if not found then raise exception 'that person has already joined. Join as someone new'; end if;
  else
    if (select count(*) from split_members where group_id = gr.id) >= 50 then raise exception 'this group is full'; end if;
    insert into split_members(group_id, user_id, name, upi, phone)
      values (gr.id, auth.uid(), trim(my_name), trim(coalesce(my_upi, '')), coalesce(my_phone, ''));
  end if;
  return gr.id;
end $$;
