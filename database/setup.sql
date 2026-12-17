-- ============================================================
-- Private Chat — Supabase setup (ekbar run korlei hobe)
-- Supabase Dashboard -> SQL Editor -> ei puro file paste -> Run
-- Shudhu 2 jon user: Auth-e 2 ta user banano hobe, ar
-- Authentication -> Sign In / Providers -> Email-e
-- "Allow new users to sign up" OFF rakhte hobe (README dekho).
-- ============================================================

create extension if not exists pgcrypto;

-- ---------- Tables ----------
create table if not exists public.messages (
    id         uuid primary key default gen_random_uuid(),
    sender_id  uuid not null references auth.users (id) on delete cascade,
    body       text not null check (char_length(body) between 1 and 4000),
    created_at timestamptz not null default now(),
    seen_at    timestamptz
);

create table if not exists public.presence (
    user_id      uuid primary key references auth.users (id) on delete cascade,
    display_name text not null default 'Partner'
                 check (char_length(display_name) between 1 and 60),
    last_seen_at timestamptz not null default now(),
    is_typing    boolean not null default false
);

create index if not exists messages_created_at_idx
    on public.messages (created_at);
create index if not exists messages_sender_idx
    on public.messages (sender_id);

-- ---------- Row Level Security ----------
alter table public.messages enable row level security;
alter table public.presence enable row level security;

-- Messages: login kora user-rai porte parbe (matro 2 jon user thakbe)
drop policy if exists "messages_select_authenticated" on public.messages;
create policy "messages_select_authenticated"
    on public.messages for select
    to authenticated
    using (true);

-- Messages: nijer naam-ei pathate parbe (sender_id = nijer id)
drop policy if exists "messages_insert_own" on public.messages;
create policy "messages_insert_own"
    on public.messages for insert
    to authenticated
    with check (sender_id = auth.uid());

-- Messages: oporjoner message seen mark kora jabe (seen_at update)
drop policy if exists "messages_update_seen" on public.messages;
create policy "messages_update_seen"
    on public.messages for update
    to authenticated
    using (sender_id <> auth.uid())
    with check (sender_id <> auth.uid());

-- Seen mark korar somoy jeno message-er lekha bodlano na jay:
-- shudhu seen_at bodlano jabe, baki shob ager motoi thakbe.
create or replace function public.messages_only_seen_at()
returns trigger
language plpgsql
as $$
begin
    new.id := old.id;
    new.sender_id := old.sender_id;
    new.body := old.body;
    new.created_at := old.created_at;
    return new;
end;
$$;

drop trigger if exists messages_only_seen_at_trg on public.messages;
create trigger messages_only_seen_at_trg
    before update on public.messages
    for each row execute function public.messages_only_seen_at();

-- Presence: login kora user-ra duijoner status dekhte parbe (nil dot)
drop policy if exists "presence_select_authenticated" on public.presence;
create policy "presence_select_authenticated"
    on public.presence for select
    to authenticated
    using (true);

-- Presence: nijer row-i toiri/update korte parbe
drop policy if exists "presence_insert_own" on public.presence;
create policy "presence_insert_own"
    on public.presence for insert
    to authenticated
    with check (user_id = auth.uid());

drop policy if exists "presence_update_own" on public.presence;
create policy "presence_update_own"
    on public.presence for update
    to authenticated
    using (user_id = auth.uid())
    with check (user_id = auth.uid());

-- ---------- (Optional) Realtime ----------
-- App ekhon 2 second por por poll kore, tai realtime na holeo cholbe.
-- Pore realtime chaile ei table gulo publication-e thakle subidha hobe.
do $$
begin
    alter publication supabase_realtime add table public.messages;
exception
    when duplicate_object then null;
    when undefined_object then null;
end $$;

do $$
begin
    alter publication supabase_realtime add table public.presence;
exception
    when duplicate_object then null;
    when undefined_object then null;
end $$;
