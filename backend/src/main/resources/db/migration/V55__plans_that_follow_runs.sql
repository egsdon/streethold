-- What a run outdoors shows about how fast someone is, read from its samples once and again only when the rules change.
create table run_level (
    activity_id uuid             primary key references activity (id) on delete cascade,
    rules       smallint         not null,
    -- Null for a run too short to say anything.
    vo2max      double precision,
    -- The stretch that shows it, as it was run.
    meters      integer,
    seconds     integer,
    -- How warm it felt there and then; null when that wasn't known.
    feels_c     real
);

-- Runs that came after this moment are still to be looked at for the plan. Null: all since the plan was made.
alter table training_plan add column runs_seen_at timestamptz;

-- A plan's paces made faster by a run, on their own. The runner can have the old ones back.
create table plan_pace_change (
    id           uuid        primary key,
    user_id      uuid        not null references user_account (id) on delete cascade,
    plan_id      uuid        not null references training_plan (id) on delete cascade,
    activity_id  uuid        not null references activity (id) on delete cascade,
    meters       integer     not null,
    seconds      integer     not null,
    changed_on   date        not null,
    paces_before jsonb       not null,
    paces_after  jsonb       not null,
    created_at   timestamptz not null,
    -- Once seen, or taken back.
    answered_at  timestamptz
);
create index plan_pace_change_user on plan_pace_change (user_id);
create index plan_pace_change_plan on plan_pace_change (plan_id);
create index plan_pace_change_activity on plan_pace_change (activity_id);

-- What was planned before today was different, and what was different: {"today", "definition", "estimate", "role"}.
alter table scheduled_workout add column before_today jsonb;
