-- AdvGuard: trajeto partilhado em caso de queda.
-- Corre isto UMA vez no SQL Editor do Supabase (depois do schema.sql).
-- A app guarda aqui o trajeto e a última posição com um código secreto (token).
-- Quem recebe o SMS abre o link e a página lê-o pela função get_emergency, sem conta.
-- Ninguém consegue listar a tabela: só quem sabe o token vê aquele registo, e só durante 7 dias.

create table if not exists public.emergency_shares (
  token text primary key check (length(token) >= 16),
  user_id uuid not null default auth.uid() references auth.users on delete cascade,
  rider_name text,
  reason text,
  lat double precision,
  lon double precision,
  accuracy_m real,
  points jsonb not null default '[]'::jsonb,
  created_at timestamptz not null default now()
);

alter table public.emergency_shares enable row level security;

drop policy if exists "emergency insert own" on public.emergency_shares;
create policy "emergency insert own" on public.emergency_shares
  for insert to authenticated with check (user_id = auth.uid());

drop policy if exists "emergency read own" on public.emergency_shares;
create policy "emergency read own" on public.emergency_shares
  for select to authenticated using (user_id = auth.uid());

grant select, insert on public.emergency_shares to authenticated;

create or replace function public.get_emergency(p_token text)
returns table (rider_name text, reason text, lat double precision, lon double precision,
               accuracy_m real, points jsonb, created_at timestamptz)
language sql stable security definer set search_path = public as $$
  select e.rider_name, e.reason, e.lat, e.lon, e.accuracy_m, e.points, e.created_at
  from public.emergency_shares e
  where e.token = p_token and e.created_at > now() - interval '7 days';
$$;

revoke all on function public.get_emergency(text) from public;
grant execute on function public.get_emergency(text) to anon, authenticated;
