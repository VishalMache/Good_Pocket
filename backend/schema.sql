-- Tuckday online features. Safe to commit: it holds no keys.
-- Every table has row level security on; people only reach data through the rules and functions below.

create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  name text not null default '' check (char_length(name) <= 60)
);

create table if not exists public.kitties (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(name) between 1 and 60),
  code text not null unique,
  created_by uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);

create table if not exists public.kitty_members (
  kitty_id uuid not null references public.kitties(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 60),
  joined_at timestamptz not null default now(),
  primary key (kitty_id, user_id)
);

create table if not exists public.kitty_expenses (
  id uuid primary key default gen_random_uuid(),
  kitty_id uuid not null references public.kitties(id) on delete cascade,
  what text not null check (char_length(what) between 1 and 80),
  amount bigint not null check (amount > 0 and amount <= 100000000000),
  paid_by uuid not null,
  split_between uuid[] not null check (cardinality(split_between) between 1 and 50),
  created_by uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
create index if not exists kitty_expenses_kitty on public.kitty_expenses(kitty_id, created_at);

-- What a student chooses to show a parent: one line of text and nothing else.
create table if not exists public.status_shares (
  owner uuid primary key references auth.users(id) on delete cascade,
  code text not null unique,
  message text not null default '' check (char_length(message) <= 600),
  updated_at timestamptz not null default now()
);

create table if not exists public.ai_usage (
  user_id uuid not null references auth.users(id) on delete cascade,
  day date not null default current_date,
  asked int not null default 0,
  primary key (user_id, day)
);

alter table public.profiles enable row level security;
alter table public.kitties enable row level security;
alter table public.kitty_members enable row level security;
alter table public.kitty_expenses enable row level security;
alter table public.status_shares enable row level security;
alter table public.ai_usage enable row level security;

create or replace function public.is_member(k uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from kitty_members where kitty_id = k and user_id = auth.uid());
$$;

drop policy if exists "own profile" on public.profiles;
create policy "own profile" on public.profiles for all to authenticated
  using (id = auth.uid()) with check (id = auth.uid());

drop policy if exists "members read kitty" on public.kitties;
create policy "members read kitty" on public.kitties for select to authenticated using (public.is_member(id));

drop policy if exists "members read members" on public.kitty_members;
create policy "members read members" on public.kitty_members for select to authenticated using (public.is_member(kitty_id));

drop policy if exists "members read expenses" on public.kitty_expenses;
create policy "members read expenses" on public.kitty_expenses for select to authenticated using (public.is_member(kitty_id));

drop policy if exists "owner manages share" on public.status_shares;
create policy "owner manages share" on public.status_shares for all to authenticated
  using (owner = auth.uid()) with check (owner = auth.uid());

-- ai_usage has no policy: only the server function (service role) touches it.

create or replace function public.new_code(len int) returns text
language plpgsql as $$
declare chars text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789'; out text := ''; i int;
begin
  for i in 1..len loop out := out || substr(chars, 1 + floor(random() * length(chars))::int, 1); end loop;
  return out;
end $$;

create or replace function public.create_kitty(kitty_name text, my_name text) returns public.kitties
language plpgsql security definer set search_path = public as $$
declare k public.kitties;
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  if (select count(*) from kitties where created_by = auth.uid()) >= 20 then raise exception 'too many splits'; end if;
  insert into kitties(name, code, created_by) values (left(trim(kitty_name), 60), new_code(8), auth.uid()) returning * into k;
  insert into kitty_members(kitty_id, user_id, name) values (k.id, auth.uid(), left(trim(my_name), 60));
  return k;
end $$;

create or replace function public.join_kitty(kitty_code text, my_name text) returns public.kitties
language plpgsql security definer set search_path = public as $$
declare k public.kitties;
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  select * into k from kitties where code = upper(trim(kitty_code));
  if not found then raise exception 'no split with that code'; end if;
  if (select count(*) from kitty_members where kitty_id = k.id) >= 50 then raise exception 'this split is full'; end if;
  insert into kitty_members(kitty_id, user_id, name) values (k.id, auth.uid(), left(trim(my_name), 60))
    on conflict (kitty_id, user_id) do update set name = excluded.name;
  return k;
end $$;

create or replace function public.add_kitty_expense(k uuid, what_for text, amt bigint, payer uuid, between_ids uuid[])
returns public.kitty_expenses
language plpgsql security definer set search_path = public as $$
declare e public.kitty_expenses;
begin
  if not is_member(k) then raise exception 'not in this split'; end if;
  if not exists (select 1 from kitty_members where kitty_id = k and user_id = payer) then raise exception 'payer is not in this split'; end if;
  if exists (select 1 from unnest(between_ids) b where b not in (select user_id from kitty_members where kitty_id = k)) then
    raise exception 'someone chosen is not in this split';
  end if;
  insert into kitty_expenses(kitty_id, what, amount, paid_by, split_between, created_by)
    values (k, left(trim(what_for), 80), amt, payer, between_ids, auth.uid()) returning * into e;
  return e;
end $$;

create or replace function public.remove_kitty_expense(expense uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  delete from kitty_expenses x where x.id = expense and is_member(x.kitty_id)
    and (x.created_by = auth.uid() or exists (select 1 from kitties k where k.id = x.kitty_id and k.created_by = auth.uid()));
end $$;

create or replace function public.leave_kitty(k uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  if exists (select 1 from kitty_expenses where kitty_id = k and (paid_by = auth.uid() or auth.uid() = any(split_between))) then
    raise exception 'you are part of costs in this split, so you cannot leave';
  end if;
  delete from kitty_members where kitty_id = k and user_id = auth.uid();
end $$;

-- A student publishes or updates their status. Returns the code a parent uses.
create or replace function public.publish_status(msg text) returns text
language plpgsql security definer set search_path = public as $$
declare c text;
begin
  if auth.uid() is null then raise exception 'sign in first'; end if;
  insert into status_shares(owner, code, message, updated_at) values (auth.uid(), new_code(10), left(msg, 600), now())
    on conflict (owner) do update set message = left(msg, 600), updated_at = now()
    returning code into c;
  return c;
end $$;

create or replace function public.stop_sharing_status() returns void
language sql security definer set search_path = public as $$
  delete from status_shares where owner = auth.uid();
$$;

-- A parent looks up a status by code. Nothing but the message and its age is returned.
create or replace function public.view_status(share_code text) returns table(message text, updated_at timestamptz)
language sql stable security definer set search_path = public as $$
  select s.message, s.updated_at from status_shares s where s.code = upper(trim(share_code));
$$;

revoke all on function public.create_kitty, public.join_kitty, public.add_kitty_expense, public.remove_kitty_expense,
  public.leave_kitty, public.publish_status, public.stop_sharing_status, public.view_status, public.new_code, public.is_member
  from public, anon;
grant execute on function public.create_kitty, public.join_kitty, public.add_kitty_expense, public.remove_kitty_expense,
  public.leave_kitty, public.publish_status, public.stop_sharing_status, public.view_status, public.is_member
  to authenticated;

-- Counts one companion question for today. Returns false once the daily limit is reached.
-- Only the server function (service role) may call it.
create or replace function public.bump_ai(uid uuid, max_per_day int) returns boolean
language plpgsql security definer set search_path = public as $$
declare n int;
begin
  insert into ai_usage(user_id, day, asked) values (uid, current_date, 1)
    on conflict (user_id, day) do update set asked = ai_usage.asked + 1 returning asked into n;
  if n > max_per_day then
    update ai_usage set asked = max_per_day where user_id = uid and day = current_date;
    return false;
  end if;
  return true;
end $$;
revoke all on function public.bump_ai from public, anon, authenticated;
grant execute on function public.bump_ai to service_role;
-- Groups: UPI ids and recorded settlements. Safe to run twice.
alter table public.kitty_members add column if not exists upi text check (upi is null or char_length(upi) <= 100);

create table if not exists public.kitty_settlements (
  id uuid primary key default gen_random_uuid(),
  kitty_id uuid not null references public.kitties(id) on delete cascade,
  from_user uuid not null,
  to_user uuid not null,
  amount bigint not null check (amount > 0 and amount <= 100000000000),
  created_by uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now()
);
create index if not exists kitty_settlements_kitty on public.kitty_settlements(kitty_id, created_at);
alter table public.kitty_settlements enable row level security;
drop policy if exists "members read settlements" on public.kitty_settlements;
create policy "members read settlements" on public.kitty_settlements for select to authenticated using (public.is_member(kitty_id));

create or replace function public.set_my_upi(k uuid, my_upi text) returns void
language plpgsql security definer set search_path = public as $$
begin
  if my_upi is not null and trim(my_upi) <> '' and trim(my_upi) !~ '^[A-Za-z0-9._-]+@[A-Za-z0-9.-]+$' then
    raise exception 'that is not a valid UPI id';
  end if;
  update kitty_members set upi = nullif(trim(my_upi), '') where kitty_id = k and user_id = auth.uid();
end $$;

-- Either person in a payment (payer or receiver) can record it.
create or replace function public.record_settlement(k uuid, from_id uuid, to_id uuid, amt bigint)
returns public.kitty_settlements
language plpgsql security definer set search_path = public as $$
declare s public.kitty_settlements;
begin
  if not is_member(k) then raise exception 'not in this split'; end if;
  if auth.uid() not in (from_id, to_id) then raise exception 'only the payer or receiver can record this'; end if;
  if from_id = to_id then raise exception 'payer and receiver are the same'; end if;
  if (select count(*) from kitty_members where kitty_id = k and user_id in (from_id, to_id)) <> 2 then
    raise exception 'both people must be in this split';
  end if;
  insert into kitty_settlements(kitty_id, from_user, to_user, amount, created_by) values (k, from_id, to_id, amt, auth.uid()) returning * into s;
  return s;
end $$;

create or replace function public.remove_settlement(sid uuid) returns void
language plpgsql security definer set search_path = public as $$
begin
  delete from kitty_settlements where id = sid and is_member(kitty_id) and created_by = auth.uid();
end $$;

revoke all on function public.set_my_upi, public.record_settlement, public.remove_settlement from public, anon;
grant execute on function public.set_my_upi, public.record_settlement, public.remove_settlement to authenticated;
