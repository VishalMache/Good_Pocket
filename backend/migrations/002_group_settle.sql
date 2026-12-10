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
