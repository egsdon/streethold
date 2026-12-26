-- A closed account (status DISABLED) is a ban: until banned_until, or for good without one. The reason is shown to them.
alter table user_account add column banned_until timestamptz;
alter table user_account add column ban_reason text check (length(ban_reason) between 1 and 200);

-- What an admin tells one person, on their Home until they close it.
create table admin_word (
    id      uuid        primary key,
    user_id uuid        not null references user_account (id) on delete cascade,
    text    text        not null check (length(text) between 1 and 300),
    at      timestamptz not null,
    read_at timestamptz
);
create index admin_word_user_idx on admin_word (user_id, at);

-- The newest comments of everyone, for the admins.
create index run_comment_at_idx on run_comment (at desc, id);
