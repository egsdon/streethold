-- An answer stands under the comment that began it all (one level) and goes with it; to_user_id is whose words it answers.
alter table run_comment add column thread_id uuid references run_comment (id) on delete cascade;
alter table run_comment add column to_user_id uuid references user_account (id) on delete set null;
create index run_comment_thread_idx on run_comment (thread_id);
create index run_comment_to_user_idx on run_comment (to_user_id);

create table comment_cheer (
    comment_id uuid        not null references run_comment (id) on delete cascade,
    user_id    uuid        not null references user_account (id) on delete cascade,
    at         timestamptz not null,
    primary key (comment_id, user_id)
);
create index comment_cheer_user_idx on comment_cheer (user_id);
