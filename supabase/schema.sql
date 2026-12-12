-- AdvGuard: tabelas e regras de acesso no Supabase.
-- Como usar: no painel do Supabase, SQL Editor > New query, cola tudo e carrega em Run.
-- Pode ser corrido mais do que uma vez sem estragar nada.

-- Perfil de cada utilizador (o nome que os amigos veem no mapa).
create table if not exists public.profiles (
  id uuid primary key references auth.users on delete cascade,
  name text not null default '',
  created_at timestamptz not null default now()
);

-- Grupos de amigos: quem tem o código entra no grupo.
create table if not exists public.groups (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  code text not null unique,
  owner uuid not null references auth.users on delete cascade,
  created_at timestamptz not null default now()
);

create table if not exists public.group_members (
  group_id uuid not null references public.groups on delete cascade,
  user_id uuid not null references auth.users on delete cascade,
  joined_at timestamptz not null default now(),
  primary key (group_id, user_id)
);

-- Voltas gravadas. Os pontos vão em JSON: [[lat, lon, alt, epoch_ms], ...]
create table if not exists public.tracks (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null default auth.uid() references auth.users on delete cascade,
  local_id text not null,
  name text not null,
  started_at timestamptz not null,
  duration_ms bigint not null default 0,
  distance_m double precision not null default 0,
  points jsonb not null,
  created_at timestamptz not null default now(),
  unique (user_id, local_id)
);

-- Última posição de cada utilizador enquanto partilha ao vivo.
create table if not exists public.live_positions (
  user_id uuid primary key default auth.uid() references auth.users on delete cascade,
  group_id uuid references public.groups on delete set null,
  lat double precision not null,
  lon double precision not null,
  speed_kmh real,
  heading real,
  updated_at timestamptz not null default now()
);

-- Função auxiliar: os grupos a que eu pertenço (evita recursão nas regras).
create or replace function public.my_group_ids()
returns setof uuid language sql security definer stable set search_path = public as $$
  select group_id from public.group_members where user_id = auth.uid()
$$;

-- Entrar num grupo pelo código (devolve o id do grupo, ou null se o código não existir).
create or replace function public.join_group(p_code text)
returns uuid language plpgsql security definer set search_path = public as $$
declare g uuid;
begin
  select id into g from public.groups where code = upper(trim(p_code));
  if g is null then return null; end if;
  insert into public.group_members (group_id, user_id) values (g, auth.uid())
  on conflict do nothing;
  return g;
end $$;

-- Criar perfil automaticamente quando alguém se regista.
create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = public as $$
begin
  insert into public.profiles (id, name)
  values (new.id, coalesce(new.raw_user_meta_data->>'name', split_part(new.email, '@', 1)))
  on conflict (id) do nothing;
  return new;
end $$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created after insert on auth.users
  for each row execute function public.handle_new_user();

-- ---------- Regras de acesso (Row Level Security) ----------
alter table public.profiles enable row level security;
alter table public.groups enable row level security;
alter table public.group_members enable row level security;
alter table public.tracks enable row level security;
alter table public.live_positions enable row level security;

drop policy if exists "perfil: ver o meu e dos colegas de grupo" on public.profiles;
create policy "perfil: ver o meu e dos colegas de grupo" on public.profiles for select using (
  id = auth.uid() or id in (select user_id from public.group_members where group_id in (select public.my_group_ids()))
);
drop policy if exists "perfil: editar o meu" on public.profiles;
create policy "perfil: editar o meu" on public.profiles for update using (id = auth.uid());

drop policy if exists "grupos: ver os meus" on public.groups;
create policy "grupos: ver os meus" on public.groups for select using (id in (select public.my_group_ids()) or owner = auth.uid());
drop policy if exists "grupos: criar" on public.groups;
create policy "grupos: criar" on public.groups for insert with check (owner = auth.uid());
drop policy if exists "grupos: apagar os que criei" on public.groups;
create policy "grupos: apagar os que criei" on public.groups for delete using (owner = auth.uid());

drop policy if exists "membros: ver os dos meus grupos" on public.group_members;
create policy "membros: ver os dos meus grupos" on public.group_members for select using (group_id in (select public.my_group_ids()));
drop policy if exists "membros: entrar eu" on public.group_members;
create policy "membros: entrar eu" on public.group_members for insert with check (user_id = auth.uid());
drop policy if exists "membros: sair eu" on public.group_members;
create policy "membros: sair eu" on public.group_members for delete using (user_id = auth.uid());

drop policy if exists "voltas: só as minhas" on public.tracks;
create policy "voltas: só as minhas" on public.tracks for all using (user_id = auth.uid()) with check (user_id = auth.uid());

drop policy if exists "posição: ver a minha e do meu grupo" on public.live_positions;
create policy "posição: ver a minha e do meu grupo" on public.live_positions for select using (
  user_id = auth.uid() or group_id in (select public.my_group_ids())
);
drop policy if exists "posição: escrever a minha" on public.live_positions;
create policy "posição: escrever a minha" on public.live_positions for all using (user_id = auth.uid()) with check (user_id = auth.uid());

-- ---------- Permissões da API (caso "Grant API access" esteja desligado) ----------
grant usage on schema public to anon, authenticated;
grant select, insert, update, delete on public.profiles, public.groups, public.group_members,
  public.tracks, public.live_positions to authenticated;
grant execute on function public.join_group(text) to authenticated;
grant execute on function public.my_group_ids() to authenticated;
