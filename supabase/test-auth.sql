-- Only in an empty, disposable local PostgreSQL database. Never run this on Supabase.
create schema auth;
create table auth.users(id uuid primary key);
create table auth.sessions(id uuid primary key,user_id uuid,not_after timestamptz);
create function auth.uid() returns uuid language sql as 'select null::uuid';
