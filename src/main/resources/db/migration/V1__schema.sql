create table category (
    id    bigint generated always as identity primary key,
    name  text not null unique,
    color text not null
);

insert into category (name, color) values
    ('Health', 'teal'),
    ('Growth', 'indigo'),
    ('Challenge', 'orange');

create table goal (
    id            bigint generated always as identity primary key,
    title         text        not null,
    description   text        not null default '',
    category_id   bigint      not null references category,
    year          int         not null,
    starts_on     date        not null,
    due_date      date,
    progress_type text        not null check (progress_type in ('NUMBER', 'SUBGOALS', 'PERCENT')),
    unit          text        not null default '',
    start_value   numeric(14, 2),
    target_value  numeric(14, 2),
    source        text        not null check (source in ('MANUAL', 'WEIGHT_APP')),
    status        text        not null default 'ACTIVE' check (status in ('ACTIVE', 'DONE', 'DROPPED')),
    created_at    timestamptz not null default now(),
    check (progress_type = 'SUBGOALS'
        or (start_value is not null and target_value is not null and start_value <> target_value))
);
create index goal_year_idx on goal (year);

-- One value per goal per day; entering a second one corrects the first.
create table measurement (
    id          bigint generated always as identity primary key,
    goal_id     bigint         not null references goal on delete cascade,
    measured_on date           not null,
    value       numeric(14, 2) not null,
    unique (goal_id, measured_on)
);

create table comment (
    id         bigint generated always as identity primary key,
    goal_id    bigint      not null references goal on delete cascade,
    entry_date date        not null,
    scope      text        not null check (scope in ('DAY', 'WEEK')),
    body       text        not null,
    created_at timestamptz not null default now()
);
create index comment_goal_idx on comment (goal_id, entry_date);

create table recurrence (
    id        bigint generated always as identity primary key,
    goal_id   bigint not null references goal on delete cascade,
    title     text   not null,
    period    text   not null check (period in ('DAY', 'WEEK', 'MONTH')),
    times     int    not null check (times between 1 and 100),
    starts_on date   not null,
    ends_on   date
);
create index recurrence_goal_idx on recurrence (goal_id);

create table subgoal (
    id            bigint generated always as identity primary key,
    goal_id       bigint not null references goal on delete cascade,
    recurrence_id bigint references recurrence on delete cascade,
    title         text   not null,
    period        text   not null check (period in ('DAY', 'WEEK', 'MONTH')),
    period_start  date   not null,
    moved_from    date,
    times         int    not null default 1 check (times between 1 and 100),
    done_count    int    not null default 0 check (done_count between 0 and times),
    unique (recurrence_id, period_start)
);
create index subgoal_goal_idx on subgoal (goal_id);
create index subgoal_period_idx on subgoal (period, period_start);
