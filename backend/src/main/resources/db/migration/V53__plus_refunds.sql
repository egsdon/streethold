-- Purchases Apple gave the money back for. A phone may still hold the copy signed before that, which counts no more.
create table plus_refund (
    transaction_id text        primary key,
    at             timestamptz not null
);
